"""Single-use authorizations and the native audio relay for Vertex AI."""
import asyncio
import base64
import binascii
from datetime import datetime, timedelta, timezone
from hashlib import sha256
import hmac
import json
import logging
import os
import re
import secrets

from fastapi import HTTPException, WebSocketDisconnect
from google.api_core.exceptions import FailedPrecondition, NotFound
from google.genai import types

from coach_media import CALL_START, VoiceRequest, live_setup, provider_failure, vertex_client
from firebase_utils import initialize_firebase, require_active_account, set_user_data

logger = logging.getLogger(__name__)
MODEL = "gemini-3.8-live"
TOKEN_PATTERN = re.compile(r"[A-Za-z0-9_-]{43}")
MAX_CALL_SECONDS = 15 * 60


def grant_ref(db, uid):
    return db.collection("users").document(uid).collection("voiceGrants").document("current")


def fingerprint(token, state):
    return sha256((token + "\n" + state).encode()).hexdigest()


def issue_grant(req):
    token = secrets.token_urlsafe(32)
    state = req.model_dump_json()
    expires = datetime.now(timezone.utc) + timedelta(minutes=2)
    db = initialize_firebase()
    # A newer connection replaces any unused grant. No conversation, raw token or audio is stored.
    set_user_data(db, req.userId, grant_ref(db, req.userId),
                  {"digest": fingerprint(token, state), "expiresAt": expires})
    return {"transport": "vertex", "model": MODEL, "token": token, "state": state, "expiresIn": 120}


def consume_grant(token, state):
    if not isinstance(token, str) or not TOKEN_PATTERN.fullmatch(token) or not isinstance(state, str):
        raise ValueError("Invalid voice grant")
    req = VoiceRequest.model_validate_json(state)
    db = initialize_firebase()
    ref = grant_ref(db, req.userId)
    expected = fingerprint(token, state)

    snapshot = ref.get()
    data = snapshot.to_dict() or {}
    if (not data or data["expiresAt"] <= datetime.now(timezone.utc)
            or not hmac.compare_digest(data["digest"], expected)):
        raise ValueError("Invalid or expired voice grant")
    try:
        # Only the reader of this exact document version can consume it.
        ref.delete(option=db.write_option(last_update_time=snapshot.update_time))
    except (FailedPrecondition, NotFound):
        raise ValueError("Invalid or expired voice grant") from None
    require_active_account(db, req.userId)
    return req


class AudioInputError(ValueError):
    """The phone sent a frame that cannot be used as 16 kHz mono audio."""


async def phone_audio(ws, session):
    loop = asyncio.get_running_loop()
    allowance = 64000.0
    last_frame = loop.time()
    can_greet = True
    while True:
        text = await ws.receive_text()
        if len(text) > 22000:
            raise AudioInputError("Oversize audio message")
        try:
            data = json.loads(text)
        except ValueError:
            raise AudioInputError("Invalid audio message") from None
        if data == {"callStart": True}:
            if can_greet:
                can_greet = False
                await session.send_client_content(turns=types.Content(role="user", parts=[types.Part(text=CALL_START)]), turn_complete=True)
            continue
        message = data.get("realtimeInput") if isinstance(data, dict) else None
        if not isinstance(message, dict):
            raise AudioInputError("Expected audio input")
        if message == {"audioStreamEnd": True}:
            await session.send_realtime_input(audio_stream_end=True)
            continue
        audio = message.get("audio")
        if not isinstance(audio, dict) or audio.get("mimeType") != "audio/pcm;rate=16000":
            raise AudioInputError("Unsupported audio input")
        try:
            frame = base64.b64decode(audio["data"], validate=True)
        except (TypeError, KeyError, binascii.Error):
            raise AudioInputError("Invalid audio frame") from None
        now = loop.time()
        allowance = min(64000.0, allowance + (now - last_frame) * 36000) - len(frame)
        last_frame = now
        if allowance < 0 or not 0 < len(frame) <= 16000 or len(frame) % 2:
            raise AudioInputError("Invalid audio rate or frame")
        can_greet = False
        await session.send_realtime_input(audio=types.Blob(data=frame, mime_type="audio/pcm;rate=16000"))


def client_event(message):
    content = message.server_content
    if not content:
        return {"goAway": {}} if message.go_away else None
    event = {}
    for name, transcription in (("inputTranscription", content.input_transcription),
                                ("outputTranscription", content.output_transcription)):
        if transcription and transcription.text:
            event[name] = {"text": transcription.text}
    if content.interrupted:
        event["interrupted"] = True
    if content.turn_complete:
        event["turnComplete"] = True
    parts = []
    for part in (content.model_turn.parts or []) if content.model_turn else []:
        audio = part.inline_data
        if audio and audio.data and (audio.mime_type or "").startswith("audio/pcm"):
            parts.append({"inlineData": {"data": base64.b64encode(audio.data).decode(),
                                         "mimeType": audio.mime_type}})
    if parts:
        event["modelTurn"] = {"parts": parts}
    return {"serverContent": event} if event else None


async def provider_audio(ws, session):
    while True:
        async for message in session.receive():
            event = client_event(message)
            if event:
                await ws.send_json(event)


async def relay(ws, req):
    location = os.getenv("WELLNESS_VERTEX_LIVE_LOCATION") or "asia-south1"
    setup = live_setup(req, MODEL)
    client = await asyncio.to_thread(vertex_client, location)
    with client:
        async with client.aio as api, api.live.connect(model=MODEL, config={
            "system_instruction": setup["systemInstruction"]["parts"][0]["text"],
            "response_modalities": ["AUDIO"], "input_audio_transcription": {}, "output_audio_transcription": {}
        }) as session:
            if session.setup_complete is None:
                raise RuntimeError("Live setup was not confirmed")
            await ws.send_json({"setupComplete": {}})
            duplex = [asyncio.create_task(phone_audio(ws, session)), asyncio.create_task(provider_audio(ws, session))]
            try:
                done, _ = await asyncio.wait(duplex, return_when=asyncio.FIRST_COMPLETED)
                for task in done:
                    task.result()
            finally:
                for task in duplex:
                    task.cancel()
                await asyncio.gather(*duplex, return_exceptions=True)


async def serve_voice(ws):
    await ws.accept()
    try:
        hello = await asyncio.wait_for(ws.receive_text(), timeout=8)
        if len(hello) > 160000:
            raise ValueError("Oversize voice setup")
        grant = json.loads(hello)
        if not isinstance(grant, dict):
            raise ValueError("Invalid voice setup")
        req = await asyncio.to_thread(consume_grant, grant.get("ticket"), grant.get("state"))
    except (ValueError, TimeoutError, HTTPException):
        await ws.close(code=1008, reason="invalid_or_expired_grant")
        return
    except WebSocketDisconnect:
        return
    except Exception as error:
        logger.warning("Voice grant lookup failed (%s)", type(error).__name__)
        await ws.close(code=1011, reason="provider_unavailable")
        return
    try:
        await asyncio.wait_for(relay(ws, req), timeout=MAX_CALL_SECONDS)
    except WebSocketDisconnect:
        return
    except AudioInputError:
        await ws.close(code=1008, reason="invalid_audio")
    except TimeoutError:
        await ws.close(code=1000, reason="session_ended")
    except Exception as error:
        reason, status = provider_failure(error)
        logger.warning("Media unavailable feature=vertex_live reason=%s provider_http=%s", reason, status)
        await ws.close(code=1011, reason=reason)

"""WellnessCoach API. Demo mode is explicit and never calls cloud services."""
import asyncio
from contextlib import asynccontextmanager
import json
import logging
from pathlib import Path
import re
from fastapi.responses import FileResponse
from coach_media import VoiceRequest, MealRequest, clean_photo, describe_meal, provider_failure, uses_vertex, voice_ticket
import os
from typing import Any, Literal
from appointments import Appointments
from disclosure import disclosure
from reflections import Reflection, respond
from survey import survey_day, survey_request
from datetime import date

from fastapi import Depends, FastAPI, Header, HTTPException, Request, WebSocket
from pydantic import BaseModel, Field, field_validator
from util import get_health_questionnaire

logger = logging.getLogger(__name__)
STATUSES = {"NEEDS_ANALYSIS", "AWAITING_SURVEY_RESPONSE", "ROUTINE_IN_PROGRESS", "GOAL_ACHIEVED"}


class ChatRequest(BaseModel):
    userId: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")
    sessionId: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")
    message: str = Field(min_length=1, max_length=4000)
    healthData: dict[str, Any] | None = None
    observationDate: date | None = None
    coachContext: dict = Field(default_factory=dict)

    @field_validator("coachContext")
    @classmethod
    def bounded_context(cls, value):
        return VoiceRequest.bounded_context(value)

    @field_validator("message")
    @classmethod
    def nonblank(cls, value):
        if not value.strip():
            raise ValueError("메시지를 입력해주세요.")
        return value.strip()


class Account(BaseModel):
    userId: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")


class Booking(Account):
    action: Literal["list", "book", "cancel", "join"] = "list"
    slot: str = Field(default="", max_length=200)
    note: str = Field(default="", max_length=1000)


class ChatResponse(BaseModel):
    chatResponse: str
    notification: dict[str, str] | None = None


def parse_response(raw: str) -> tuple[str, str | None]:
    """Accept plain text and fenced JSON; never expose internal model metadata."""
    text = raw.strip()
    if text.startswith("```"):
        lines = text.splitlines()
        if lines[-1].strip() == "```":
            text = "\n".join(lines[1:-1]).strip()
    if not text:
        raise ValueError("Empty model response")
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        if text.startswith(("{", "[")):
            raise ValueError("Invalid structured response")
        return text, None
    if not isinstance(data, dict) or not isinstance(data.get("response_for_user"), str):
        raise ValueError("Missing user response")
    answer = data["response_for_user"].strip()
    if not answer:
        raise ValueError("Empty user response")
    status = data.get("status_update")
    return answer, status if isinstance(status, str) and status in STATUSES else None


def create_app(service=None, mode: str | None = None, token_verifier=None) -> FastAPI:
    selected_mode = mode or os.getenv("WELLNESS_MODE", "live")
    if selected_mode not in {"demo", "live"}:
        raise ValueError("WELLNESS_MODE must be demo or live")

    @asynccontextmanager
    async def lifespan(app):
        app.state.manager = service
        app.state.mode = selected_mode
        if service is None:
            try:
                if selected_mode == "demo":
                    from demo import DemoConversationManager
                    app.state.manager = DemoConversationManager()
                else:
                    from main import ConversationManager
                    from multi_tool_agent.agent import root_agent
                    app.state.manager = ConversationManager(root_agent)
                await app.state.manager.initialize()
            except Exception as exc:
                logger.error("Coach initialization failed (%s)", type(exc).__name__)
                app.state.manager = None
        app.state.appointments = Appointments(demo=selected_mode == "demo")
        try:
            yield
        finally:
            if app.state.appointments.temp:
                app.state.appointments.temp.cleanup()
            app.state.manager = None

    application = FastAPI(title="WellnessCoach", lifespan=lifespan)

    @application.get("/")
    @application.get("/health")
    async def health():
        if application.state.manager is None:
            raise HTTPException(503, "코치 서버 설정을 확인해주세요.")
        return {"status": "ready", "mode": selected_mode}

    @application.get("/privacy")
    async def privacy():
        return disclosure(selected_mode == "demo")

    def check_disclosure(x_wellness_consent: str | None = Header(default=None)):
        # Earlier clients have an in-app consent switch. New clients also bind it to the processor.
        if x_wellness_consent is not None and x_wellness_consent != disclosure(selected_mode == "demo")["version"]:
            raise HTTPException(428, "AI 제공자 안내가 바뀌었어요. 서버 전송에 다시 동의해주세요.")

    async def authenticate(user_id, authorization, *, deletion=False):
        if selected_mode == "live":
            if not authorization or not authorization.startswith("Bearer "):
                raise HTTPException(401, "로그인이 필요합니다.")
            try:
                verifier = token_verifier
                if verifier is None:
                    from firebase_utils import verify_deletion_token, verify_user_token
                    verifier = verify_deletion_token if deletion else verify_user_token
                identity = await asyncio.to_thread(verifier, authorization[7:])
            except Exception:
                raise HTTPException(401, "인증을 확인해주세요.") from None
            if identity.get("uid") != user_id:
                raise HTTPException(403, "다른 사용자의 데이터에 접근할 수 없습니다.")

            if not deletion and token_verifier is None:
                from firebase_utils import initialize_firebase, require_active_account
                await asyncio.to_thread(lambda: require_active_account(initialize_firebase(), user_id))

    media_files = Path(__file__).parent / "live_audio"

    @application.get("/live-call/{asset}")
    async def call_asset(asset: str, request: Request):
        media = {"index.html": "text/html", "live.js": "text/javascript", "capture.js": "text/javascript", "call.css": "text/css"}
        if asset not in media:
            raise HTTPException(404)
        hostname = request.url.hostname or ""
        relay_origin = " wss://" + hostname if re.fullmatch(r"[A-Za-z0-9.-]+", hostname) else ""
        headers = {"Cache-Control": "no-store", "Referrer-Policy": "no-referrer",
                   "Permissions-Policy": "microphone=(self), camera=()",
                   "Content-Security-Policy": "default-src 'none'; script-src 'self'; style-src 'self'; worker-src 'self'; connect-src 'self'" + relay_origin + " wss://generativelanguage.googleapis.com; frame-ancestors 'none'"}
        return FileResponse(media_files / asset, media_type=media[asset], headers=headers)

    async def media_user(req, authorization, consent):
        await authenticate(req.userId, authorization)
        if selected_mode == "demo":
            raise HTTPException(503, "실제 통화와 사진 분석은 운영 버전에서 사용할 수 있어요.")
        if consent != disclosure(False)["version"]:
            raise HTTPException(428, "음성과 사진 전송 안내를 먼저 확인해 주세요.")

    def media_unavailable(feature, error):
        reason, code = provider_failure(error)
        logger.warning("Media unavailable feature=%s reason=%s provider_http=%s", feature, reason, code)
        if feature == "meal":
            detail = "사진을 분석하지 못했어요. 식사 기록은 추가되지 않았어요."
        else:
            detail = "지금은 웰코와 통화할 수 없어요. 채팅은 계속할 수 있어요."
        if reason in ("rate_limited", "provider_timeout"):
            detail += " 잠시 뒤 다시 시도해 주세요."
        return HTTPException(503, detail, headers={"X-Wellness-Media-Error": reason})

    @application.post("/voice/session")
    async def start_voice(req: VoiceRequest, authorization: str | None = Header(default=None),
                          x_wellness_consent: str | None = Header(default=None)):
        await media_user(req, authorization, x_wellness_consent)
        try:
            return await voice_ticket(req)
        except Exception as exc:
            raise media_unavailable("voice", exc) from None

    @application.websocket("/voice/stream")
    async def stream_voice(socket: WebSocket):
        if selected_mode != "live" or not uses_vertex():
            await socket.close(code=1008)
            return
        from vertex_voice import serve_voice
        await serve_voice(socket)

    @application.post("/meals/analyze")
    async def analyze_meal(req: MealRequest, authorization: str | None = Header(default=None),
                           x_wellness_consent: str | None = Header(default=None)):
        await media_user(req, authorization, x_wellness_consent)
        try:
            jpeg = await asyncio.to_thread(clean_photo, req.jpeg)
        except ValueError as exc:
            raise HTTPException(422, str(exc)) from None
        try:
            return await asyncio.wait_for(describe_meal(jpeg), timeout=42)
        except Exception as exc:
            raise media_unavailable("meal", exc) from None

    @application.post("/account/delete")
    async def delete_account(request: Account, authorization: str | None = Header(default=None)):
        await authenticate(request.userId, authorization, deletion=True)
        bookings = application.state.appointments.store
        if selected_mode == "demo":
            bookings.erase_user(request.userId)
            application.state.manager.erase_user(request.userId)
        else:
            from firebase_utils import erase_account, initialize_firebase
            try:
                await asyncio.to_thread(lambda: erase_account(initialize_firebase(), request.userId, bookings))
            except Exception as exc:
                logger.error("Account erasure pending (%s)", type(exc).__name__)
                raise HTTPException(503, "계정 삭제를 완료하지 못했어요. 다시 시도해주세요.") from None
        return {"deleted": True}

    @application.post("/reflection", dependencies=[Depends(check_disclosure)])
    async def reflection(request: Reflection, authorization: str | None = Header(default=None)):
        await authenticate(request.userId, authorization)
        try:
            return await asyncio.wait_for(respond(request, selected_mode == "demo"), timeout=50)
        except TimeoutError:
            raise HTTPException(504, "응답이 늦어지고 있어요.") from None
        except Exception:
            raise HTTPException(502, "AI에 연결하지 못했어요. 입력한 내용은 직접 편집할 수 있어요.") from None

    @application.post("/appointments", dependencies=[Depends(check_disclosure)])
    async def appointments(request: Booking, authorization: str | None = Header(default=None)):
        await authenticate(request.userId, authorization)
        return await asyncio.to_thread(application.state.appointments.execute, request.userId,
                                       request.action, request.slot, request.note)

    @application.get("/partners/{partner}/agenda")
    async def agenda(partner: str, authorization: str = Header(default="")):
        return await asyncio.to_thread(application.state.appointments.agenda, partner,
                                       authorization.removeprefix("Bearer ") if authorization.startswith("Bearer ") else "")

    @application.post("/chat", response_model=ChatResponse, dependencies=[Depends(check_disclosure)])
    async def chat(request: ChatRequest, authorization: str | None = Header(default=None)):
        manager = application.state.manager
        if manager is None:
            raise HTTPException(503, "코치 서버를 준비 중입니다.")
        await authenticate(request.userId, authorization)
        try:
            data = dict(request.healthData or {})
            if request.coachContext:
                data["confirmed_device_context"] = request.coachContext
            data.pop("survey_self_report", None)
            data.pop("survey_already_shown", None)
            notice = ""
            action, reply = survey_request(request.message, data)
            if action:
                day = request.observationDate.isoformat() if request.observationDate else survey_day(data)
                state, notice = await asyncio.to_thread(manager.survey, request.userId, day,
                                                        request.sessionId, action, reply)
                if notice.startswith(get_health_questionnaire()):
                    return ChatResponse(chatResponse=notice + "\n‘설문 답변: …’으로 남기거나 ‘설문 건너뛰기’라고 보내도 돼요.")
                if action == "skip" and request.message == "설문 건너뛰기":
                    return ChatResponse(chatResponse="이 날짜의 설문을 건너뛸게요. ‘설문 다시 보기’로 다시 열 수 있어요.")
                if state:
                    data["survey_already_shown"] = True
                if state.get("answer") and (notice or action == "context"):
                    data.setdefault("date", day)
                    data["survey_self_report"] = state["answer"]
            raw = await asyncio.wait_for(manager.send_message_for_api(
                request.message, data or None, request.userId, request.sessionId
            ), timeout=60)
            answer, new_status = parse_response(raw)
            if new_status:
                await asyncio.to_thread(manager.update_status, request.userId, new_status)
            return ChatResponse(chatResponse=(notice + "\n\n" if notice else "") + answer)
        except HTTPException:
            raise
        except asyncio.TimeoutError:
            raise HTTPException(504, "응답이 지연되고 있어요. 잠시 후 다시 시도해주세요.") from None
        except Exception as exc:
            logger.error("Coach request failed (%s)", type(exc).__name__)
            raise HTTPException(502, "코치에 연결하지 못했어요. 잠시 후 다시 시도해주세요.") from None

    return application


app = create_app()

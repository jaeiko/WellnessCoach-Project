import base64
import io
import os
import unittest
from unittest.mock import AsyncMock, MagicMock, patch

import httpx
from google.genai.errors import ClientError
from fastapi.testclient import TestClient
from PIL import Image
from pydantic import ValidationError

from coach_media import Food, VoiceRequest, clean_photo, provider_failure, voice_ticket
from server import create_app


class MediaRoutes(unittest.TestCase):
    def setUp(self):
        self.client = TestClient(create_app(service=object(), mode="live", token_verifier=lambda token: {"uid": token}))
        self.client.__enter__()
        self.addCleanup(self.client.__exit__, None, None, None)
        self.headers = {"Authorization":"Bearer alice", "X-Wellness-Consent":self.client.get("/privacy").json()["version"]}

    def test_only_the_signed_in_user_with_current_consent_can_start_media(self):
        for route, payload in [("/voice/session", {}), ("/meals/analyze", {"jpeg":"eA=="})]:
            body = {"userId":"alice", **payload}
            self.assertEqual(self.client.post(route,json=body).status_code,401)
            self.assertEqual(self.client.post(route,json=body,headers={**self.headers,"Authorization":"Bearer bob"}).status_code,403)
            self.assertEqual(self.client.post(route,json=body,headers={**self.headers,"X-Wellness-Consent":"old"}).status_code,428)
        with patch("server.voice_ticket",new=AsyncMock(return_value={"token":"auth_tokens/test","model":"models/test"})) as issue:
            body={"userId":"alice","context":{"confirmed":{"goal":"점심에 걷기"}},"history":[{"role":"user","text":"점심이 좋아"}]}
            self.assertEqual(self.client.post("/voice/session",json=body,headers=self.headers).status_code,200)
            self.assertEqual(issue.await_args.args[0].context,body["context"])
        self.assertEqual(self.client.post("/voice/session",json={"userId":"alice","context":{"v":"가"*12001}},headers=self.headers).status_code,422)

    def test_food_jpeg_is_resized_and_metadata_removed(self):
        image=Image.new("RGB",(1600,900),"orange")
        exif=Image.Exif(); exif[0x10e]="private caption"
        raw=io.BytesIO();image.save(raw,"JPEG",exif=exif)
        encoded=base64.b64encode(raw.getvalue()).decode()
        with patch("server.describe_meal",new=AsyncMock(return_value={"items":[],"note":"음식 없음"})) as describe:
            self.assertEqual(self.client.post("/meals/analyze",json={"userId":"alice","jpeg":encoded},headers=self.headers).json()["items"],[])
            cleaned=Image.open(io.BytesIO(describe.await_args.args[0]))
            self.assertEqual(cleaned.size,(1280,720));self.assertEqual(len(cleaned.getexif()),0)
            self.assertEqual(self.client.post("/meals/analyze",json={"userId":"alice","jpeg":"eA=="},headers=self.headers).status_code,422)
            self.assertEqual(describe.await_count,1)
        with self.assertRaises(ValueError):clean_photo("malformed")
        with self.assertRaises(ValidationError):Food(name="밥",grams=30,low=40,high=50,kcal=130,carbs=30,protein=2,fat=1)

    def test_provider_failure_is_actionable_without_leaking_the_request(self):
        error = ClientError(402, {"error": {"status": "RESOURCE_EXHAUSTED",
                                            "message": "Your prepayment credits are depleted. private fixture"}})
        self.assertEqual(provider_failure(error), ("prepayment_depleted", 402))
        with patch("server.voice_ticket", new=AsyncMock(side_effect=error)), self.assertLogs("server", "WARNING") as logs:
            reply = self.client.post("/voice/session", json={"userId":"alice"}, headers=self.headers)
        self.assertEqual(reply.status_code, 503)
        self.assertEqual(reply.headers["X-Wellness-Media-Error"], "prepayment_depleted")
        self.assertIn("provider_http=402", logs.output[0])
        self.assertNotIn("private fixture", str(logs.output) + reply.text)
        for code, label in ((400,"provider_request"),(403,"provider_permission"),(429,"rate_limited")):
            response = httpx.Response(code, json={"error":{"message":"fixture"}}, request=httpx.Request("POST","https://example.invalid"))
            self.assertEqual(provider_failure(httpx.HTTPStatusError("status", request=response.request, response=response)), (label,code))

    def test_live_assets_have_restricted_origin_and_policy(self):
        for name in ("index.html","live.js","capture.js","call.css"):
            r=self.client.get("/live-call/"+name)
            self.assertEqual(r.status_code,200)
            self.assertIn("wss://generativelanguage.googleapis.com",r.headers["content-security-policy"])
        self.assertEqual(self.client.get("/live-call/server.py").status_code,404)


class TicketConstraints(unittest.IsolatedAsyncioTestCase):
    async def test_provider_receives_single_use_locked_audio_setup(self):
        http=AsyncMock()
        response=MagicMock();response.json.return_value={"name":"auth_tokens/fake"}
        http.__aenter__.return_value.post.return_value=response
        with patch.dict(os.environ,{"GOOGLE_API_KEY":"synthetic-test-only"}),patch("coach_media.httpx.AsyncClient",return_value=http):
            result=await voice_ticket(VoiceRequest(userId="alice",context={"goal":"산책"}))
        body=http.__aenter__.return_value.post.await_args.kwargs["json"]
        self.assertEqual(body["uses"],1)
        self.assertLess(body["newSessionExpireTime"],body["expireTime"])
        setup=body["bidiGenerateContentSetup"]
        self.assertIn("산책",setup["systemInstruction"]["parts"][0]["text"])
        self.assertEqual(setup["generationConfig"]["responseModalities"],["AUDIO"])
        self.assertIn("outputAudioTranscription",setup)
        self.assertNotIn("synthetic-test-only",str(result))

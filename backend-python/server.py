"""WellnessCoach API. Demo mode is explicit and never calls cloud services."""
import asyncio
from contextlib import asynccontextmanager
import json
import logging
import os
from typing import Any

from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field, field_validator
from util import get_health_questionnaire, is_data_sufficient

logger = logging.getLogger(__name__)
STATUSES = {"NEEDS_ANALYSIS", "AWAITING_SURVEY_RESPONSE", "ROUTINE_IN_PROGRESS", "GOAL_ACHIEVED"}


class ChatRequest(BaseModel):
    userId: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")
    sessionId: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")
    message: str = Field(min_length=1, max_length=4000)
    healthData: dict[str, Any] | None = None

    @field_validator("message")
    @classmethod
    def nonblank(cls, value):
        if not value.strip():
            raise ValueError("메시지를 입력해주세요.")
        return value.strip()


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
        yield
        app.state.manager = None

    application = FastAPI(title="WellnessCoach", lifespan=lifespan)

    @application.get("/")
    @application.get("/health")
    async def health():
        if application.state.manager is None:
            raise HTTPException(503, "코치 서버 설정을 확인해주세요.")
        return {"status": "ready", "mode": selected_mode}

    @application.post("/chat", response_model=ChatResponse)
    async def chat(request: ChatRequest, authorization: str | None = Header(default=None)):
        manager = application.state.manager
        if manager is None:
            raise HTTPException(503, "코치 서버를 준비 중입니다.")
        if selected_mode == "live":
            if not authorization or not authorization.startswith("Bearer "):
                raise HTTPException(401, "로그인이 필요합니다.")
            try:
                verifier = token_verifier
                if verifier is None:
                    from firebase_admin.auth import verify_id_token
                    verifier = verify_id_token
                identity = await asyncio.to_thread(verifier, authorization[7:])
            except Exception:
                raise HTTPException(401, "인증을 확인해주세요.") from None
            if identity.get("uid") != request.userId:
                raise HTTPException(403, "다른 사용자의 데이터에 접근할 수 없습니다.")
        try:
            status = await asyncio.to_thread(manager.get_status, request.userId)
            if "분석" in request.message and status != "AWAITING_SURVEY_RESPONSE" and not is_data_sufficient(request.healthData):
                await asyncio.to_thread(manager.update_status, request.userId, "AWAITING_SURVEY_RESPONSE")
                return ChatResponse(chatResponse=get_health_questionnaire())
            raw = await asyncio.wait_for(manager.send_message_for_api(
                request.message, request.healthData, request.userId, request.sessionId
            ), timeout=60)
            answer, new_status = parse_response(raw)
            if new_status:
                await asyncio.to_thread(manager.update_status, request.userId, new_status)
            return ChatResponse(chatResponse=answer)
        except asyncio.TimeoutError:
            raise HTTPException(504, "응답이 지연되고 있어요. 잠시 후 다시 시도해주세요.") from None
        except Exception as exc:
            logger.error("Coach request failed (%s)", type(exc).__name__)
            raise HTTPException(502, "코치에 연결하지 못했어요. 잠시 후 다시 시도해주세요.") from None

    return application


app = create_app()

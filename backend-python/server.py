"""WellnessCoach API. Demo mode is explicit and never calls cloud services."""
import asyncio
from contextlib import asynccontextmanager
import json
import logging
import os
from typing import Any, Literal
from appointments import Appointments
from disclosure import disclosure
from reflections import Reflection, respond
from survey import sounds_like_reply, survey_day
from datetime import date

from fastapi import Depends, FastAPI, Header, HTTPException
from pydantic import BaseModel, Field, field_validator
from util import get_health_questionnaire, is_data_sufficient

logger = logging.getLogger(__name__)
STATUSES = {"NEEDS_ANALYSIS", "AWAITING_SURVEY_RESPONSE", "ROUTINE_IN_PROGRESS", "GOAL_ACHIEVED"}


class ChatRequest(BaseModel):
    userId: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")
    sessionId: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")
    message: str = Field(min_length=1, max_length=4000)
    healthData: dict[str, Any] | None = None
    observationDate: date | None = None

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
            data.pop("survey_self_report", None)
            data.pop("survey_already_shown", None)
            notice = ""
            action = None
            reply = ""
            needs_survey = ("분석" in request.message or request.healthData is not None) and not is_data_sufficient(data)
            if request.message == "설문 다시 보기":
                action = "show"
            elif request.message.startswith("설문 답변:") or "제 답으로 분석" in request.message:
                reply = request.message.removeprefix("설문 답변:").strip()
                action = "answer" if reply else "show"
            elif sounds_like_reply(request.message):
                action, reply = ("reply_or_ask" if needs_survey else "possible_reply"), request.message
            elif needs_survey:
                action = "ask"
            if action:
                day = request.observationDate.isoformat() if request.observationDate else survey_day(data)
                state, notice = await asyncio.to_thread(manager.survey, request.userId, day,
                                                        request.sessionId, action, reply)
                if notice.startswith(get_health_questionnaire()):
                    return ChatResponse(chatResponse=notice + "\n답변은 ‘설문 답변: …’으로 남길 수 있어요.")
                if notice:
                    data["survey_already_shown"] = True
                if state.get("answer") and notice:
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

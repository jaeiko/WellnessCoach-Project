"""Live ADK bridge. User context is isolated per request; samples are never used."""
import asyncio
import json
import os
from pathlib import Path
from datetime import datetime
from zoneinfo import ZoneInfo
from dotenv import load_dotenv

BASE = Path(__file__).resolve().parent
load_dotenv(BASE / "multi_tool_agent" / ".env")
if os.getenv("GOOGLE_AI_API_KEY") and not os.getenv("GOOGLE_API_KEY"):
    os.environ["GOOGLE_API_KEY"] = os.environ["GOOGLE_AI_API_KEY"]

from firebase_utils import initialize_firebase, save_conversation_turn, get_conversation_history, get_user_status, update_user_status
from google.genai import types
from google.adk.sessions import InMemorySessionService
from google.adk.runners import Runner
from multi_tool_agent.tools import HEALTH_CONTEXT


def _load_prompt_for_status(status: str) -> str:
    names = {"ROUTINE_IN_PROGRESS": "routine_feedback_prompt.txt", "GOAL_ACHIEVED": "new_goal_prompt.txt"}
    return (BASE / "prompts" / names.get(status, "analytics_prompt.txt")).read_text(encoding="utf-8")


class ConversationManager:
    def __init__(self, agent):
        if not os.getenv("GOOGLE_API_KEY"):
            raise ValueError("GOOGLE_API_KEY is required in live mode")
        self.agent = agent
        self.db = initialize_firebase()

    async def initialize(self):
        pass

    def get_status(self, user_id):
        return get_user_status(self.db, user_id)

    def update_status(self, user_id, status):
        update_user_status(self.db, user_id, status)

    async def send_message_for_api(self, query, health_data, user_id, session_id):
        service = InMemorySessionService()
        await service.create_session(app_name="wellness_coach_app", user_id=user_id, session_id=session_id)
        runner = Runner(agent=self.agent, app_name="wellness_coach_app", session_service=service)
        status = await asyncio.to_thread(self.get_status, user_id)
        history = await asyncio.to_thread(get_conversation_history, self.db, user_id, 10, session_id)
        prompt = _load_prompt_for_status(status)
        replacements = {
            "USER_PROFILE": json.dumps((health_data or {}).get("user_profile", {}), ensure_ascii=False),
            "CURRENT_HEALTH_DATA": json.dumps(health_data or {}, ensure_ascii=False),
            "CONVERSATION_HISTORY": "\n".join(history),
            "USER_GOAL": query,
        }
        for key, value in replacements.items():
            prompt = prompt.replace(f"(({key}))", value)
        now = datetime.now(ZoneInfo("Asia/Seoul")).isoformat()
        content = types.Content(role="user", parts=[types.Part(text=f"{prompt}\n현재 시각: {now}\n선택 날짜: {(health_data or {}).get('date', '미제공')}\nLatest User Query: {query}")])
        token = HEALTH_CONTEXT.set(health_data or {})
        try:
            answer = None
            async for event in runner.run_async(user_id=user_id, session_id=session_id, new_message=content):
                if event.is_final_response() and event.content and event.content.parts:
                    answer = "".join(part.text or "" for part in event.content.parts)
                    if answer.strip():
                        break
            if not answer:
                raise ValueError("Model returned no text")
            # Validate before persistence; the API alone owns status transitions.
            from server import parse_response
            parse_response(answer)
            await asyncio.to_thread(save_conversation_turn, self.db, user_id, session_id, query, answer)
            return answer
        finally:
            HEALTH_CONTEXT.reset(token)

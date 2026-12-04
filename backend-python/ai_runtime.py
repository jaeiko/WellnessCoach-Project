"""Provider selection shared by the coach and ephemeral journal/voice turns."""

import os
from uuid import uuid4

from google.adk.agents import Agent
from google.adk.runners import Runner
from google.adk.sessions import InMemorySessionService
from google.genai import types


def coach_model():
    if os.getenv("WELLNESS_MODEL_PROVIDER", "gemini") == "gemini":
        return os.getenv("GEMINI_MODEL", "gemini-3.8-flash")
    if os.environ["WELLNESS_MODEL_PROVIDER"] != "litellm":
        raise ValueError("Unsupported WELLNESS_MODEL_PROVIDER")
    from google.adk.models.lite_llm import LiteLlm

    options = {}
    if os.getenv("WELLNESS_MODEL_BASE_URL"):
        options["api_base"] = os.environ["WELLNESS_MODEL_BASE_URL"]
    return LiteLlm(model=os.environ["WELLNESS_MODEL"], **options)


async def run_turn(agent: Agent, text: str, user: str, session: str) -> str:
    service = InMemorySessionService()
    app_name = "wellness_coach_app"
    await service.create_session(app_name=app_name, user_id=user, session_id=session)
    runner = Runner(agent=agent, app_name=app_name, session_service=service)
    content = types.Content(role="user", parts=[types.Part(text=text)])
    answer = ""
    try:
        async for event in runner.run_async(
            user_id=user, session_id=session, new_message=content
        ):
            if event.is_final_response() and event.content:
                parts = event.content.parts or []
                visible = "".join(part.text or "" for part in parts if not part.thought)
                if visible.strip():
                    answer = visible.strip()
    finally:
        await runner.close()
    if not answer:
        raise ValueError("Model returned no answer")
    return answer


async def private_turn(instruction: str, content: str, user: str) -> str:
    agent = Agent(
        name="WellnessReflection", model=coach_model(), instruction=instruction
    )
    return await run_turn(agent, content, user, uuid4().hex)

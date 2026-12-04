"""One version of the daily questionnaire per account and observation date."""

import re
from datetime import date, datetime
from zoneinfo import ZoneInfo
from util import get_health_questionnaire


def survey_day(health):
    raw = (health or {}).get("date")
    try:
        return date.fromisoformat(raw).isoformat()
    except (TypeError, ValueError):
        return datetime.now(ZoneInfo("Asia/Seoul")).date().isoformat()


def sounds_like_reply(text):
    if any(
        word in text
        for word in (
            "?",
            "？",
            "알려",
            "얼마나",
            "무엇",
            "어떻게",
            "분석",
            "인가요",
            "일까요",
        )
    ):
        return False
    return bool(
        re.search(
            r"(?:\d+\s*(?:시간|분|걸음)|잤|걸었|피곤|가뿐|산책했|운동했|하고 싶어요|하고 싶어)",
            text,
        )
    )


def transition(old, session, action, reply=""):
    state = dict(old or {})
    if action == "show" or (not state and action == "ask"):
        state.update(askedSession=session, waiting=True)
        notice = get_health_questionnaire()
        if state.get("answer"):
            notice += "\n지난 답변: " + state["answer"]
        return state, notice
    if action in {"possible_reply", "reply_or_ask"}:
        if state.get("askedSession") == session and state.get(
            "waiting", "answer" not in state
        ):
            action = "answer"
        elif action == "reply_or_ask":
            return transition(state, session, "ask")
        else:
            return state, ""
    if action == "answer":
        state.update(askedSession=session, answer=reply, waiting=False)
        return state, "이 날짜의 설문 답변을 반영했어요."
    if action == "ask" and state:
        if state.get("answer"):
            return (
                state,
                "같은 날짜에 남긴 설문 답변을 참고할게요. ‘설문 다시 보기’로 수정할 수 있어요.",
            )
        return (
            state,
            "같은 날짜에 이미 안내한 설문은 건너뛸게요. ‘설문 다시 보기’로 언제든 답할 수 있어요.",
        )
    return state, ""

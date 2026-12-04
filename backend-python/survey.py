"""One version of the daily questionnaire per account and observation date."""
from datetime import date, datetime
from zoneinfo import ZoneInfo
from util import get_health_questionnaire


def survey_day(health):
    raw = (health or {}).get("date")
    try:
        return date.fromisoformat(raw).isoformat()
    except (TypeError, ValueError):
        return datetime.now(ZoneInfo("Asia/Seoul")).date().isoformat()


def transition(old, session, action, reply=""):
    state = dict(old or {})
    if action == "show" or (not state and action == "ask"):
        state["askedSession"] = session
        return state, get_health_questionnaire()
    if action == "answer":
        state.update(askedSession=session, answer=reply)
        return state, "이 날짜의 설문 답변을 반영했어요."
    if action == "ask" and state:
        if state.get("answer"):
            return state, "같은 날짜에 남긴 설문 답변을 참고할게요. ‘설문 다시 보기’로 수정할 수 있어요."
        return state, "같은 날짜에 이미 안내한 설문은 건너뛸게요. ‘설문 다시 보기’로 언제든 답할 수 있어요."
    return state, ""

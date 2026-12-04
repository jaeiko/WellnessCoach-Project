"""One version of the daily questionnaire per account and observation date."""

import re
from datetime import date, datetime
from zoneinfo import ZoneInfo
from util import get_health_questionnaire, is_data_sufficient


# A record attachment is common even in ordinary mobile chat. Reserve the
# automatic questionnaire for an explicit, general request to analyse records.
_GENERAL_ANALYSIS = re.compile(
    r"(?:(?:오늘|어제|이날|이번\s*주|선택한\s*날짜|내|나의|건강|하루|활동|기록|데이터|전체|좀)"
    r"(?:의|을|를)?\s*)*분석(?:\s*해(?:\s*(?:줘요?|주세요|줄래요?))?)?[\s.!?~]*"
)
_DECLINES_SURVEY = re.compile(
    r"설문(?:\s*(?:답변|응답))?(?:에는|은|는|을|를|에)?\s*"
    r"(?:없이|건너뛸|건너뛰(?:기|고|어|자|겠)|(?:생략|패스)(?:할|해|하겠)|(?:답(?:변)?(?:을)?\s*)?"
    r"(?:하지\s*않|안\s*할|하고\s*싶지))"
)
_DO_NOT_SAVE = re.compile(r"(?:저장|기록)\s*하지\s*(?:마|말)")
_ANSWER_PREFIX = re.compile(r"^설문\s*(?:답변|응답|답)\s*[:：]\s*")
_EDIT_PREFIX = re.compile(
    r"^설문\s*(?:답변|응답|답)(?:을|를)?\s*(?:수정|정정)"
    r"(?:(?:할게요?|하겠습니다|합니다|해요)(?=$|[\s.,!:：])|(?=$|[:：]))[\s.,!:：]*"
)
_BARE_MEASUREMENT = re.compile(
    r"(?:\d+(?:[.,]\d+)?\s*(?:시간|분|걸음|보)\s*)+(?:정도|이에요|예요|이요|요)?[.!]?"
)
_SELF_REPORT = re.compile(
    r"잤|걸었|산책했|운동했|(?:피곤|가뿐)(?:했|해|합니다)|(?:운동|산책|스트레칭)하고 싶어|걷고 싶어"
)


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
            "추천",
            "방법",
            "해줘",
            "해 줘",
            "주세요",
        )
    ):
        return False
    # A duration by itself can answer a pending survey; a time limit in an
    # unrelated request ("5분 휴식") is not a self-report.
    return bool(_BARE_MEASUREMENT.fullmatch(text) or _SELF_REPORT.search(text))


def survey_request(message, health):
    text = message.strip()
    declines_storage = _DO_NOT_SAVE.search(text)
    if _DECLINES_SURVEY.search(text) or ("설문" in text and declines_storage):
        return "skip", ""
    if declines_storage:
        return None, ""
    if text == "설문 다시 보기":
        return "show", ""
    prefix = _ANSWER_PREFIX.match(text) or _EDIT_PREFIX.match(text)
    if prefix:
        answer = text[prefix.end():].strip()
        return ("answer", answer) if answer else ("show", "")
    # Older clients append this instruction to a typed survey answer.
    legacy = re.fullmatch(r"(.*?)제 답으로 분석(?:해\s*(?:줘|주세요)?)?[.!?]?", text, re.DOTALL)
    if legacy:
        answer = legacy[1].strip().rstrip("., ").strip()
        return ("answer", answer) if answer else ("ask", "")
    if _GENERAL_ANALYSIS.fullmatch(text) and not is_data_sufficient(health):
        return "ask", ""
    if sounds_like_reply(text):
        return "possible_reply", text
    if any(word in text for word in ("기록", "분석", "걸음", "수면", "설문")):
        return "context", ""
    return None, ""


def transition(old, session, action, reply=""):
    state = dict(old or {})
    if action == "skip":
        state.setdefault("askedSession", session)
        state["waiting"] = False
        return state, ""
    if action == "show" or (not state and action == "ask"):
        state.update(askedSession=session, waiting=True)
        notice = get_health_questionnaire()
        if state.get("answer"):
            notice += "\n지난 답변: " + state["answer"]
        return state, notice
    if action == "possible_reply":
        if state.get("askedSession") == session and state.get(
            "waiting", "answer" not in state
        ):
            action = "answer"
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

"""Data coverage checks: a measured zero is different from a missing record."""
from math import isfinite


def _nonnegative(value) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool) and isfinite(value) and value >= 0


def is_data_sufficient(health_data: dict | None) -> bool:
    if not isinstance(health_data, dict):
        return False
    exercise = health_data.get("exercise_data")
    sleep = health_data.get("sleep_data")
    if not isinstance(exercise, list) or not exercise:
        return False
    stats = exercise[0].get("stats") if isinstance(exercise[0], dict) else None
    if not isinstance(stats, dict) or not _nonnegative(stats.get("total_steps")):
        return False
    if isinstance(sleep, list):
        sleep = sleep[0] if sleep else None
    return isinstance(sleep, dict) and _nonnegative(sleep.get("duration_minutes"))


def get_health_questionnaire() -> str:
    return (
        "아직 걸음 또는 수면 기록이 충분하지 않아요. 기록이 없는 항목은 추정하지 않을게요.\n\n"
        "1. 어젯밤 얼마나 주무셨나요? 교대 근무라면 낮에 잔 시간도 괜찮아요.\n"
        "2. 오늘 활동량과 컨디션은 어땠나요?\n"
        "3. 이번 주에 만들고 싶은 작은 습관은 무엇인가요?\n\n"
        "아는 항목만 알려주셔도 괜찮아요. 직접 알려주신 내용과 기기 기록을 구분해서 참고할게요."
    )

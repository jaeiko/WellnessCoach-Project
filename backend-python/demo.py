"""Deterministic preview, no model calls, credentials, or real health claims."""
import json
from threading import Lock
from survey import transition


class DemoConversationManager:
    def __init__(self):
        self.statuses = {}
        self.surveys = {}
        self.lock = Lock()

    def survey(self, user, day, session, action, reply):
        key = (user, day)
        with self.lock:
            state, notice = transition(self.surveys.get(key), session, action, reply)
            if state:
                self.surveys[key] = state
            return state, notice

    def erase_user(self, uid):
        with self.lock:
            self.statuses.pop(uid, None)
            self.surveys = {key: state for key, state in self.surveys.items() if key[0] != uid}

    async def initialize(self):
        pass

    def get_status(self, user_id):
        return self.statuses.get(user_id, "NEEDS_ANALYSIS")

    def update_status(self, user_id, status):
        self.statuses[user_id] = status

    async def send_message_for_api(self, query, health_data, user_id, session_id):
        if health_data:
            exercise = health_data.get("exercise_data")
            first = exercise[0] if isinstance(exercise, list) and exercise and isinstance(exercise[0], dict) else {}
            stats = first.get("stats", {})
            count = stats.get("total_steps") if isinstance(stats, dict) else None
            count_text = f"{count:,}걸음" if isinstance(count, (int, float)) else "미기록"
            answer = f"선택한 날짜 {health_data.get('date', '')}의 걸음 기록은 {count_text}이에요. 기록된 수치만 표시했어요. 컨디션에 맞는 작은 목표를 정해보세요."
        else:
            answer = "알려주신 내용을 참고했어요. 이번 주에 실천할 작은 습관 하나를 정하고, 다음 대화에서 어떻게 느꼈는지 기록해보세요."
        return json.dumps({"response_for_user": "[데모 · 실제 AI 분석 아님]\n" + answer, "status_update": "ROUTINE_IN_PROGRESS"}, ensure_ascii=False)

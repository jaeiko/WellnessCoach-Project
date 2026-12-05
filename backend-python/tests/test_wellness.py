import concurrent.futures
import unittest
from datetime import datetime, timedelta, timezone
from tempfile import TemporaryDirectory
from pathlib import Path
from unittest.mock import patch
import json

from fastapi.testclient import TestClient
from server import create_app
from demo import DemoConversationManager
from appointments import Appointments


class WellnessFlows(unittest.TestCase):
    def setUp(self):
        self.client = TestClient(create_app(mode="demo"))
        self.client.__enter__()
        self.addCleanup(self.client.__exit__, None, None, None)

    def chat(self, message, session="a", date="2026-12-04", user="u"):
        res = self.client.post(
            "/chat",
            json=dict(
                userId=user,
                sessionId=session,
                message=message,
                healthData={"date": date},
            ),
        )
        self.assertEqual(res.status_code, 200)
        return res.json()["chatResponse"]

    def test_same_question_across_rooms_and_explicit_corrections(self):
        self.assertIn("1.", self.chat("분석"))
        self.assertIn("건너뛸", self.chat("분석", "b"))
        self.assertIn("1.", self.chat("설문 다시 보기", "b"))
        self.chat("설문 답변: 6시간 수면", "b")
        self.assertIn("답변을 참고", self.chat("분석", "c"))
        self.assertIn("1.", self.chat("분석", date="2026-12-05"))
        self.assertIn("1.", self.chat("분석", user="new"))
        self.chat("설문 답변: 7시간 수면", "c")
        manager = self.client.app.state.manager
        self.assertEqual(manager.surveys[("u", "2026-12-04")]["answer"], "7시간 수면")

    def test_skipped_survey_provides_usable_context_to_the_coach(self):
        manager = self.client.app.state.manager
        self.chat("분석")
        with patch.object(manager, "send_message_for_api", wraps=manager.send_message_for_api) as turn:
            self.chat("분석", "b")
            context = turn.await_args.args[1]
            self.assertIs(context["survey_already_shown"], True)
            self.assertNotIn("survey_self_report", context)
            self.chat("설문 답변: 6시간 잤어요")
            self.chat("분석", "c")
            self.assertEqual(turn.await_args.args[1]["survey_self_report"], "6시간 잤어요")

    def test_plain_reply_only_updates_the_pending_room_and_date(self):
        day = "2026-01-02"
        self.chat("분석", date=day)
        self.chat("6시간 잤어요", session="other", date=day)
        saved = self.client.app.state.manager.surveys
        self.assertNotIn("answer", saved["u", day])
        self.chat("6시간 자면 피곤할까요?", date=day)
        self.assertNotIn("answer", saved["u", day])
        response = self.client.post(
            "/chat",
            json=dict(
                userId="u", sessionId="a", observationDate=day, message="6시간 잤어요"
            ),
        )
        self.assertIn("반영했어요", response.json()["chatResponse"])
        self.assertEqual(saved["u", day]["answer"], "6시간 잤어요")
        self.assertIn("지난 답변: 6시간 잤어요", self.chat("설문 다시 보기", date=day))
        self.chat("7시간 잤어요", date=day)
        self.assertEqual(saved["u", day]["answer"], "7시간 잤어요")

    def test_attaching_a_date_or_partial_records_does_not_replace_a_question(self):
        manager = self.client.app.state.manager
        for message in ("3분 동안 조용히 쉴 방법 하나만 추천해 줘.", "내일 8시 물병 알림 제목 하나만 줘.",
                        "수면은 빼고 걸음만 분석해줘."):
            with self.subTest(message=message), patch.object(manager, "send_message_for_api",
                                                              wraps=manager.send_message_for_api) as model:
                data = {"date": "2026-12-04", "exercise_data": [{"stats": {"total_steps": 3150}}]}
                result = self.client.post("/chat", json={"userId": "u", "sessionId": "a", "message": message,
                                                          "healthData": data})
                self.assertEqual(result.status_code, 200)
                model.assert_awaited_once_with(message, data, "u", "a")
                self.assertNotIn("1. 어젯밤", result.json()["chatResponse"])
        self.assertFalse(manager.surveys)

    def test_declining_closes_the_pending_survey_but_not_the_conversation(self):
        manager = self.client.app.state.manager
        self.chat("오늘 내 기록 분석해줘")
        message = "설문에는 답하지 않을게. 이 문장은 설문에 저장하지 말고 눈을 1분 쉬는 방법을 추천해 줘."
        with patch.object(manager, "send_message_for_api", wraps=manager.send_message_for_api) as model:
            response = self.chat(message)
            self.assertEqual(model.await_args.args[0], message)
            self.assertNotIn("survey_self_report", model.await_args.args[1])
            self.assertNotIn("반영했어요", response)
        self.chat("오늘은 6시간 잤어요")
        self.assertNotIn("지난 답변:", self.chat("설문 다시 보기", session="b"))
        self.assertIn("반영했어요", self.chat("오늘은 6시간 잤어요", session="b"))

    def test_question_with_a_duration_does_not_become_a_pending_answer(self):
        self.chat("기록 분석해줘")
        self.chat("5분 눈을 쉴 방법 한 가지만 추천해 줘.")
        self.chat("설문 답변 수정 방법이 궁금해요.")
        self.chat("지금은 다른 이야기를 하고 싶어요.")
        self.assertNotIn("지난 답변:", self.chat("설문 다시 보기"))
        self.assertIn("반영했어요", self.chat("6시간 30분"))

    def test_skipping_again_keeps_the_previous_answer_and_does_not_share_it(self):
        manager = self.client.app.state.manager
        self.chat("설문 답변: 낮에 4시간 잤어요.")
        self.chat("설문 다시 보기")
        with patch.object(manager, "send_message_for_api", wraps=manager.send_message_for_api) as model:
            self.chat("설문은 건너뛰어 줘. 오늘 들을 음악을 추천해 줘.")
            self.assertTrue(model.await_args.args[1]["survey_already_shown"])
            self.assertNotIn("survey_self_report", model.await_args.args[1])
            model.reset_mock()
            self.assertIn("건너뛸게요", self.chat("설문 건너뛰기"))
            model.assert_not_called()
        self.chat("6시간 잤어요")
        self.assertIn("지난 답변: 낮에 4시간 잤어요.", self.chat("설문 다시 보기", session="b"))

    def test_editing_a_daily_answer_persists_only_the_replacement(self):
        original = "야간 근무 후 낮에 6시간 잤고 산책은 쉬었어요."
        replacement = "야간 근무 후 낮에 5시간 잤고 산책은 쉬었어요."
        self.chat("설문 답변: " + original)
        self.assertIn("반영했어요", self.chat("설문 답변을 수정할게요. " + replacement))
        self.assertIn("지난 답변: " + replacement, self.chat("설문 다시 보기", session="b"))
        self.assertNotIn("지난 답변:", self.chat("설문 다시 보기", session="b", date="2026-12-05"))
        self.chat("설문 답변 수정:", session="b")
        self.assertEqual(self.client.app.state.manager.surveys["u", "2026-12-04"]["answer"], replacement)

    def test_ephemeral_reflection_and_crisis_route(self):
        data = dict(userId="u", kind="journal", text="오늘은 슬프지 않았다.")
        self.assertEqual(
            self.client.post("/reflection", json=data).json()["text"], data["text"]
        )
        self.assertTrue(
            self.client.post(
                "/reflection", json={**data, "kind": "listen", "text": "죽고 싶어요"}
            ).json()["urgent"]
        )
        self.assertEqual(
            self.client.post("/reflection", json={**data, "text": "  "}).status_code,
            422,
        )

    def test_booking_race_cancel_and_join(self):
        def send(user, action, slot="", note=""):
            return self.client.post(
                "/appointments",
                json=dict(userId=user, action=action, slot=slot, note=note),
            )

        slot = send("u", "list").json()["slots"][0]["id"]
        with concurrent.futures.ThreadPoolExecutor(2) as executor:
            results = list(
                executor.map(lambda uid: send(uid, "book", slot), ["a", "b"])
            )
        self.assertEqual(sorted(r.status_code for r in results), [200, 409])
        winner, other = ("a", "b") if results[0].status_code == 200 else ("b", "a")
        self.assertEqual(send(other, "join", slot).status_code, 404)
        self.assertTrue(send(winner, "join", slot).json()["demo"])
        self.assertFalse(send(winner, "cancel", slot).json()["slots"][0]["mine"])
        self.assertEqual(send(other, "book", slot).status_code, 200)

    def test_protected_partner_agenda_and_persistence(self):
        with TemporaryDirectory() as directory:
            config = Path(directory) / "partners.json"
            config.write_text(
                json.dumps(
                    [
                        {
                            "id": "p",
                            "name": "Test",
                            "qualification": "fixture",
                            "rosterToken": "staff-only",
                            "slots": [
                                {
                                    "id": "s",
                                    "start": (
                                        datetime.now(timezone.utc)
                                        + timedelta(minutes=3)
                                    ).isoformat(),
                                    "joinUrl": "https://example.org/meeting",
                                }
                            ],
                        }
                    ]
                )
            )
            with patch.dict(
                "os.environ",
                WELLNESS_PARTNERS_FILE=str(config),
                WELLNESS_BOOKING_DB=str(Path(directory) / "db"),
            ):
                with TestClient(
                    create_app(
                        DemoConversationManager(),
                        mode="live",
                        token_verifier=lambda token: {"uid": token},
                    )
                ) as client:
                    payload = {
                        "userId": "u",
                        "action": "book",
                        "slot": "p/s",
                        "note": "선택한 문장",
                    }
                    self.assertEqual(
                        client.post("/appointments", json=payload).status_code, 401
                    )
                    self.assertEqual(
                        client.post(
                            "/appointments",
                            json=payload,
                            headers={"Authorization": "Bearer b"},
                        ).status_code,
                        403,
                    )
                    res = client.post(
                        "/appointments",
                        json=payload,
                        headers={"Authorization": "Bearer u"},
                    )
                    self.assertEqual(res.status_code, 200)
                    self.assertNotIn("joinUrl", res.text)
                    self.assertEqual(client.get("/partners/p/agenda").status_code, 403)
                    self.assertEqual(
                        client.get(
                            "/partners/p/agenda",
                            headers={"Authorization": "Bearer staff-only"},
                        ).json()["appointments"][0]["note"],
                        "선택한 문장",
                    )
                    self.assertTrue(
                        Appointments().execute("u", "list")["slots"][0]["mine"]
                    )

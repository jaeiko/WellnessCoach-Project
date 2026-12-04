"""Exercise the live API with disposable accounts in the local Firebase emulators."""
import concurrent.futures
from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import AsyncMock, patch
from uuid import uuid4

import firebase_admin
from firebase_admin import auth, credentials
from google.auth.credentials import AnonymousCredentials
import httpx
from fastapi import HTTPException
from fastapi.testclient import TestClient

from appointments import Appointments
from firebase_utils import daily_survey, erase_account, initialize_firebase, save_conversation_turn
from main import ConversationManager
from server import create_app

PROJECT = "demo-wellness-local"
AUTH = "127.0.0.1:9191"
STORE = "127.0.0.1:8787"
LOCAL = (os.getenv("GCLOUD_PROJECT") == PROJECT and
         os.getenv("FIREBASE_AUTH_EMULATOR_HOST") == AUTH and
         os.getenv("FIRESTORE_EMULATOR_HOST") == STORE)


if os.getenv("WELLNESS_REQUIRE_EMULATORS") == "1" and not LOCAL:
    raise RuntimeError("Expected the local demo Auth and Firestore emulator configuration")


class LocalCredential(credentials.Base):
    def get_credential(self):
        return AnonymousCredentials()


@unittest.skipUnless(LOCAL, "Run through local Auth and Firestore emulators")
class FirebaseFlows(unittest.TestCase):
    def setUp(self):
        self.app = firebase_admin.initialize_app(LocalCredential(), {"projectId": PROJECT})
        self.addCleanup(firebase_admin.delete_app, self.app)
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        config = Path(directory.name) / "partners.json"
        self.slot = uuid4().hex
        self.slot_id = "p/" + self.slot
        config.write_text(json.dumps([{
            "id": "p", "name": "Fixture", "qualification": "Fixture", "rosterToken": "staff",
            "slots": [{"id": self.slot, "start": (datetime.now(timezone.utc) + timedelta(minutes=5)).isoformat(),
                       "joinUrl": "https://example.org/room"}],
        }]))
        env = patch.dict(os.environ, WELLNESS_PARTNERS_FILE=str(config), WELLNESS_BOOKING_DB="",
                         WELLNESS_MODEL_PROVIDER="litellm")
        env.start()
        self.addCleanup(env.stop)
        manager = ConversationManager(None)
        self.client = TestClient(create_app(manager, mode="live"))
        self.client.__enter__()
        self.addCleanup(self.client.__exit__, None, None, None)
        self.db = initialize_firebase()
        self.bookings = self.client.app.state.appointments.store

    def account(self):
        result = httpx.post(f"http://{AUTH}/identitytoolkit.googleapis.com/v1/accounts:signUp?key=fixture",
                            json={"returnSecureToken": True}).raise_for_status().json()
        uid = result["localId"]
        self.addCleanup(self.db.collection("accountDeletions").document(uid).delete)
        self.addCleanup(erase_account, self.db, uid, self.bookings)
        return uid, {"Authorization": "Bearer " + result["idToken"]}

    def test_two_instances_compete_for_one_slot_and_only_owner_can_join(self):
        a, b = self.account(), self.account()

        def book(who):
            uid, headers = who
            with TestClient(create_app(ConversationManager(None), mode="live")) as instance:
                return instance.post("/appointments", headers=headers,
                                     json={"userId": uid, "action": "book", "slot": self.slot_id, "note": "memo"})
        with concurrent.futures.ThreadPoolExecutor(2) as workers:
            results = list(workers.map(book, (a, b)))
        self.assertEqual(sorted(r.status_code for r in results), [200, 409], [r.text for r in results])
        owner, other = (a, b) if results[0].status_code == 200 else (b, a)
        for who, status in ((owner, 200), (other, 404)):
            uid, headers = who
            r = self.client.post("/appointments", json={"userId": uid, "action": "join", "slot": self.slot_id},
                                 headers=headers)
            self.assertEqual(r.status_code, status, r.text)
        self.assertTrue(Appointments().execute(owner[0], "list")["slots"][0]["mine"])

    def test_existing_sqlite_reservations_migrate_once_without_overwriting(self):
        from booking_store import SQLiteBookings
        from migrate_bookings import migrate
        from contextlib import closing
        uid, _ = self.account()
        with TemporaryDirectory() as directory:
            source = str(Path(directory) / "previous.db")
            old = SQLiteBookings(source)
            old.change(self.slot_id, uid, "book", "fixture", datetime.now(timezone.utc) + timedelta(minutes=3))
            self.assertEqual(migrate(source), {"new": 1, "existing": 0})
            self.assertEqual(self.bookings.rows([self.slot_id]), {})
            self.assertEqual(migrate(source, apply=True)["new"], 1)
            self.assertEqual(migrate(source, apply=True)["existing"], 1)
            with closing(old.connect()) as sql, sql:
                sql.execute("UPDATE bookings SET note=?", ("changed",))
            with self.assertRaises(ValueError):
                migrate(source, apply=True)
            self.assertEqual(self.bookings.rows([self.slot_id])[self.slot_id]["note"], "fixture")

    def test_interrupted_deletion_can_be_resumed_without_recreating_data(self):
        from finish_deletions import main as finish_pending
        uid, headers = self.account()
        marker = self.db.collection("accountDeletions").document(uid)
        with patch("firebase_utils.auth.delete_user", side_effect=RuntimeError("simulated outage")):
            response = self.client.post("/account/delete", json={"userId": uid}, headers=headers)
        self.assertEqual(response.status_code, 503)
        self.assertEqual(marker.get().get("state"), "pending")
        self.assertEqual(self.client.post("/chat", json={"userId": uid, "sessionId": "a", "message": "안녕"},
                                          headers=headers).status_code, 410)
        finish_pending()
        self.assertEqual(marker.get().get("state"), "complete")
        self.assertGreater(marker.get().get("expiresAt"), datetime.now(timezone.utc))
        with self.assertRaises(auth.UserNotFoundError):
            auth.get_user(uid)

    def test_erasure_removes_identity_orphan_messages_survey_and_booking(self):
        (uid, headers), (other, other_headers) = self.account(), self.account()
        doc = self.db.collection("users").document(uid)
        managed = self.client.app.state.manager
        daily_survey(self.db, uid, "2026-12-04", "one", "ask", "")
        state, notice = daily_survey(self.db, uid, "2026-12-04", "two", "ask", "")
        self.assertIn("건너뛸", notice)
        with patch("main.run_turn", new=AsyncMock(return_value='{"response_for_user":"시험 응답"}')):
            response = self.client.post("/chat", headers=headers,
                                        json={"userId": uid, "sessionId": "one", "message": "안녕"})
            self.assertEqual(response.status_code, 200, response.text)
        history = doc.collection("sessions").document("one").collection("conversation_history")
        self.assertEqual(len(list(history.stream())), 1)
        self.assertGreater(next(history.stream()).get("expiresAt"), datetime.now(timezone.utc) + timedelta(days=29))
        managed.update_status(other, "ROUTINE_IN_PROGRESS")
        self.bookings.change(self.slot_id, uid, "book", "private", datetime.now(timezone.utc) + timedelta(minutes=5))
        url = f"http://{STORE}/v1/projects/{PROJECT}/databases/(default)/documents"
        self.assertEqual(httpx.get(f"{url}/users/{other}", headers=other_headers).status_code, 403)
        self.assertEqual(self.client.post("/account/delete", json={"userId": uid}, headers=other_headers).status_code, 403)
        self.assertEqual(self.client.post("/account/delete", json={"userId": uid}).status_code, 401)
        for _ in range(2):
            resp = self.client.post("/account/delete", json={"userId": uid}, headers=headers)
            self.assertEqual(resp.status_code, 200, resp.text)
        self.assertFalse(doc.get().exists)
        self.assertEqual(list(history.stream()), [])
        self.assertEqual(list(doc.collection("surveys").stream()), [])
        self.assertEqual(self.bookings.rows([self.slot_id]), {})
        with self.assertRaises(auth.UserNotFoundError):
            auth.get_user(uid)
        with self.assertRaises(HTTPException) as error:
            save_conversation_turn(self.db, uid, "late", "q", "a")
        self.assertEqual(error.exception.status_code, 410)
        self.assertTrue(self.db.collection("users").document(other).get().exists)
        self.assertEqual(auth.get_user(other).uid, other)
        self.assertNotEqual(self.client.post("/reflection", headers=headers,
                             json={"userId": uid, "kind": "listen", "text": "퇴근"}).status_code, 200)

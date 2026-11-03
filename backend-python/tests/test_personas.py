import asyncio
import json
import unittest
from unittest.mock import patch
from fastapi.testclient import TestClient
from demo import DemoConversationManager
from server import create_app, parse_response
from util import is_data_sufficient


def records(steps=5000, sleep=420):
    return {"date": "2026-10-01", "exercise_data": [{"stats": {"total_steps": steps}}], "sleep_data": {"duration_minutes": sleep}}


def request(user="new_user", message="기록 분석해줘", data=None):
    return {"userId": user, "sessionId": "session_a", "message": message, "healthData": data}


class PersonaTests(unittest.TestCase):
    def setUp(self):
        self.manager = DemoConversationManager()
        self.client = TestClient(create_app(self.manager, mode="demo"))
        self.client.__enter__()

    def tearDown(self):
        self.client.__exit__(None, None, None)

    def test_new_user_survey_then_answer_without_loop(self):
        first = self.client.post('/chat', json=request()).json()['chatResponse']
        self.assertIn('기록이 충분하지', first)
        second = self.client.post('/chat', json=request(message='6시간 잤어요. 제 답으로 분석해줘')).json()['chatResponse']
        self.assertIn('데모', second)
        self.assertEqual(self.manager.get_status('new_user'), 'ROUTINE_IN_PROGRESS')

    def test_zero_steps_are_measured_data(self):
        self.assertTrue(is_data_sufficient(records(0)))
        result = self.client.post('/chat', json=request(data=records(0)))
        self.assertEqual(result.status_code, 200)
        self.assertIn('0걸음', result.json()['chatResponse'])
        self.assertNotIn('충분하지', result.json()['chatResponse'])

    def test_selected_historical_date_is_preserved(self):
        text = self.client.post('/chat', json=request(data=records())).json()['chatResponse']
        self.assertIn('2026-10-01', text)
        self.assertIn('5,000걸음', text)

    def test_missing_sleep_requests_coverage(self):
        data = records(); del data['sleep_data']
        self.assertIn('충분하지', self.client.post('/chat', json=request(data=data)).json()['chatResponse'])

    def test_users_do_not_share_survey_state(self):
        self.client.post('/chat', json=request(user='alice'))
        self.assertEqual(self.manager.get_status('bob'), 'NEEDS_ANALYSIS')

    def test_blank_and_oversized_messages_rejected(self):
        for message in ['', '   ', 'a' * 4001]:
            with self.subTest(message=message[:10]):
                self.assertEqual(self.client.post('/chat', json=request(message=message)).status_code, 422)

    def test_path_ids_rejected(self):
        self.assertEqual(self.client.post('/chat', json=request(user='../other')).status_code, 422)

    def test_malformed_health_shapes_do_not_crash(self):
        for value in [None, {}, {"exercise_data": {}}, {"exercise_data": [None]}, {"exercise_data": [{"stats": []}]}, records(-1), records(True), records('100')]:
            with self.subTest(data=value): self.assertFalse(is_data_sufficient(value))

    def test_demo_health_is_explicit(self):
        self.assertEqual(self.client.get('/health').json()['mode'], 'demo')

    def test_upstream_errors_do_not_expose_secrets(self):
        async def fail(*args): raise RuntimeError('private-api-key')
        self.manager.send_message_for_api = fail
        result = self.client.post('/chat', json=request(message='안녕'))
        self.assertEqual(result.status_code, 502)
        self.assertNotIn('private-api-key', result.text)

    def test_timeout_returns_retryable_error(self):
        async def timeout(*args): raise asyncio.TimeoutError()
        self.manager.send_message_for_api = timeout
        self.assertEqual(self.client.post('/chat', json=request(message='안녕')).status_code, 504)


class ResponseTests(unittest.TestCase):
    def test_plain_and_fenced_json(self):
        self.assertEqual(parse_response(' 안녕하세요 '), ('안녕하세요', None))
        self.assertEqual(parse_response('```json\n{"response_for_user":"답변","status_update":"GOAL_ACHIEVED"}\n```'), ('답변', 'GOAL_ACHIEVED'))

    def test_bad_envelopes_are_rejected(self):
        for raw in ['', '{}', '[]', 'null', '42', '{bad', '{"response_for_user": []}', '{"response_for_user":" "}']:
            with self.subTest(raw=raw):
                with self.assertRaises(ValueError): parse_response(raw)

    def test_unknown_status_is_ignored(self):
        self.assertEqual(parse_response('{"response_for_user":"답변", "status_update": "ADMIN"}'), ('답변', None))


class AuthenticationTests(unittest.TestCase):
    def test_live_requires_matching_token(self):
        manager = DemoConversationManager()
        with TestClient(create_app(manager, mode='live', token_verifier=lambda t: {'uid': 'alice'})) as client:
            body = request(user='alice', message='안녕')
            self.assertEqual(client.post('/chat', json=body).status_code, 401)
            self.assertEqual(client.post('/chat', json=request(user='bob', message='안녕'), headers={'Authorization': 'Bearer valid'}).status_code, 403)
            self.assertEqual(client.post('/chat', json=body, headers={'Authorization': 'Bearer valid'}).status_code, 200)

    def test_invalid_token_rejected(self):
        def bad(token): raise ValueError('expired')
        with TestClient(create_app(DemoConversationManager(), mode='live', token_verifier=bad)) as client:
            self.assertEqual(client.post('/chat', json=request(), headers={'Authorization': 'Bearer invalid'}).status_code, 401)

    def test_live_configuration_failure_reports_unready(self):
        with patch('main.ConversationManager', side_effect=ValueError('missing credentials')):
            with TestClient(create_app(mode='live')) as client:
                self.assertEqual(client.get('/health').status_code, 503)
                self.assertEqual(client.post('/chat', json=request()).status_code, 503)


if __name__ == '__main__': unittest.main()

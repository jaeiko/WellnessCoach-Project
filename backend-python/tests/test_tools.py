import asyncio
import json
import unittest
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo
from multi_tool_agent.tools import HEALTH_CONTEXT, get_health_data, convert_natural_time_to_iso


class ToolTests(unittest.TestCase):
    def test_explicit_date_never_silently_becomes_today(self):
        self.assertEqual(convert_natural_time_to_iso('25.08.25 20시'), '2025-08-25T20:00:00')
        self.assertEqual(convert_natural_time_to_iso('2026-11-03T08:30:00'), '2026-11-03T08:30:00')

    def test_korean_relative_time(self):
        tomorrow = datetime.now(ZoneInfo('Asia/Seoul')).date() + timedelta(days=1)
        self.assertEqual(convert_natural_time_to_iso('내일 오후 7시 30분'), f'{tomorrow}T19:30:00')

    def test_invalid_time_does_not_invent_a_date(self):
        for text in ['언젠가 저녁', '2026-02-30 12시', '오늘 25시', '오늘 오후 20시']:
            with self.subTest(text=text): self.assertTrue(convert_natural_time_to_iso(text).startswith('오류:'))

    def test_current_request_only_and_context_reset(self):
        async def read(value):
            token = HEALTH_CONTEXT.set({'user': value})
            try:
                await asyncio.sleep(0)
                return json.loads(get_health_data())
            finally:
                HEALTH_CONTEXT.reset(token)
        async def run(): return await asyncio.gather(read('alice'), read('bob'))
        self.assertEqual(asyncio.run(run()), [{'user': 'alice'}, {'user': 'bob'}])
        self.assertNotIn('user', json.loads(get_health_data()))

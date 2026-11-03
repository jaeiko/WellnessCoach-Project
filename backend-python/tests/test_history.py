import unittest
from types import SimpleNamespace
from firebase_utils import get_conversation_history


class Query:
    def __init__(self, rows):
        self.rows = rows
        self.path = []
    def collection(self, name): self.path.append(name); return self
    def document(self, name): self.path.append(name); return self
    def order_by(self, *args, **kwargs): return self
    def limit(self, count): return self
    def stream(self): return [SimpleNamespace(to_dict=lambda row=row: row) for row in self.rows]


class HistoryTests(unittest.TestCase):
    def test_recent_turns_are_chronological_and_session_scoped(self):
        db = Query([
            {'user_query': '새 질문', 'ai_response': '{"response_for_user":"새 답"}'},
            {'user_query': '이전 질문', 'ai_response': '이전 답'},
        ])
        self.assertEqual(get_conversation_history(db, 'alice', session_id='session_a'), ['User: 이전 질문', 'AI: 이전 답', 'User: 새 질문', 'AI: 새 답'])
        self.assertEqual(db.path, ['users', 'alice', 'sessions', 'session_a', 'conversation_history'])

    def test_unscoped_history_and_invalid_structured_turns_are_not_used(self):
        with self.assertRaises(ValueError): get_conversation_history(Query([]), 'alice')
        db = Query([{'user_query': '질문', 'ai_response': '{"internal":"metadata"}'}])
        self.assertEqual(get_conversation_history(db, 'alice', session_id='s'), [])

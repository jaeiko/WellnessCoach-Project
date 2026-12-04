"""Exercise ADK's optional adapter against a local chat-completions service."""

import asyncio
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from importlib.util import find_spec
import json
import threading
import unittest
from unittest.mock import patch

from ai_runtime import private_turn


@unittest.skipUnless(
    find_spec("litellm"), "Install requirements-litellm.txt to exercise this adapter"
)
class ModelProviderTest(unittest.TestCase):
    def test_private_turn_uses_configured_endpoint(self):
        requests = []

        class Completion(BaseHTTPRequestHandler):
            def do_POST(self):
                request = json.loads(
                    self.rfile.read(int(self.headers["Content-Length"]))
                )
                requests.append((self.path, request))
                response = {
                    "id": "fixture",
                    "object": "chat.completion",
                    "created": 1,
                    "model": "local-fixture",
                    "choices": [
                        {
                            "index": 0,
                            "finish_reason": "stop",
                            "message": {
                                "role": "assistant",
                                "content": "산책하고 돌아왔다.",
                            },
                        }
                    ],
                    "usage": {
                        "prompt_tokens": 10,
                        "completion_tokens": 5,
                        "total_tokens": 15,
                    },
                }
                body = json.dumps(response).encode()
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):
                pass

        with ThreadingHTTPServer(("127.0.0.1", 0), Completion) as endpoint:
            worker = threading.Thread(target=endpoint.serve_forever, daemon=True)
            worker.start()
            try:
                with patch.dict(
                    "os.environ",
                    WELLNESS_MODEL_PROVIDER="litellm",
                    WELLNESS_MODEL="openai/local-fixture",
                    OPENAI_API_KEY="test-only",
                    LITELLM_LOCAL_MODEL_COST_MAP="True",
                    WELLNESS_MODEL_BASE_URL=f"http://127.0.0.1:{endpoint.server_port}/v1",
                ):
                    result = asyncio.run(
                        private_turn("일기 문장을 정돈하세요.", "산책했어.", "test")
                    )
            finally:
                endpoint.shutdown()
                worker.join()
        self.assertEqual(result, "산책하고 돌아왔다.")
        self.assertEqual(len(requests), 1)
        path, request = requests[0]
        self.assertEqual(path, "/v1/chat/completions")
        self.assertEqual(request["model"], "local-fixture")
        self.assertIn("산책했어.", json.dumps(request["messages"], ensure_ascii=False))

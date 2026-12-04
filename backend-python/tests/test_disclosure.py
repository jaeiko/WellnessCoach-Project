import os
import unittest
from unittest.mock import MagicMock, patch
from fastapi.testclient import TestClient

from server import create_app
from multi_tool_agent.tools import ask_knowledge_base


class ThirdPartyProcessing(unittest.TestCase):
    def test_provider_change_requires_mobile_consent_before_model_call(self):
        with patch.dict(os.environ, WELLNESS_MODEL_PROVIDER="gemini", GEMINI_CACHE_NAME=""), TestClient(
                create_app(service=MagicMock(), mode="live", token_verifier=lambda t: {"uid": t})) as client:
            original = client.get("/privacy").json()
            self.assertEqual(original["provider"], "Google Gemini")
            with patch.dict(os.environ, WELLNESS_MODEL_PROVIDER="litellm", WELLNESS_AI_PROCESSOR="Fixture AI",
                            GEMINI_CACHE_NAME="cachedContents/example"):
                new = client.get("/privacy").json()
                self.assertTrue(new["geminiCache"])
                self.assertNotEqual(new["version"], original["version"])
                reply = client.post("/reflection", json={"userId": "alice", "kind": "listen", "text": "안녕"},
                                    headers={"X-Wellness-Consent": original["version"], "Authorization": "Bearer alice"})
                self.assertEqual(reply.status_code, 428)

    def test_optional_cache_stays_on_selected_gemini_resource(self):
        with patch.dict(os.environ, GEMINI_CACHE_NAME=""), patch("multi_tool_agent.tools.genai.Client") as factory:
            self.assertIn("설정되지", ask_knowledge_base("수면"))
            factory.assert_not_called()
            with patch.dict(os.environ, GEMINI_CACHE_NAME="cachedContents/fixture", GEMINI_MODEL="fixture-model"):
                model = factory.return_value.__enter__.return_value.models
                model.generate_content.return_value.text = "자료 답변"
                self.assertEqual(ask_knowledge_base("수면"), "자료 답변")
                arguments = model.generate_content.call_args.kwargs
                self.assertEqual(arguments["model"], "fixture-model")
                self.assertEqual(arguments["config"].cached_content, "cachedContents/fixture")

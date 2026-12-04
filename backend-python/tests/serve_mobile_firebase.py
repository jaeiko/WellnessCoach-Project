"""Run the live HTTP handlers against local emulators for the Android instrumented test."""
import os
from unittest.mock import AsyncMock, patch

import firebase_admin
from google.auth.credentials import AnonymousCredentials
import uvicorn

from main import ConversationManager
from server import create_app
from test_firebase_emulators import LOCAL, PROJECT


def main():
    if not LOCAL:
        raise SystemExit("Use demo-wellness-local and the configured loopback Auth and Firestore emulators.")
    app = firebase_admin.initialize_app(AnonymousCredentials(), {"projectId": PROJECT})
    try:
        with patch.dict(os.environ, WELLNESS_MODEL_PROVIDER="litellm", WELLNESS_BOOKING_DB=""), patch(
            "main.run_turn", new=AsyncMock(return_value="기록을 확인했어요.")
        ):
            uvicorn.run(create_app(ConversationManager(None), mode="live"), host="127.0.0.1", port=3018)
    finally:
        firebase_admin.delete_app(app)


if __name__ == "__main__":
    main()

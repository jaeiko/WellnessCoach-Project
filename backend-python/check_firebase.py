"""Check the server's Firebase Admin access without creating accounts or records."""
import argparse
import os
from uuid import uuid4

from firebase_admin import auth
from firebase_utils import firebase_app, initialize_firebase


def check(project):
    app = firebase_app()
    if app.project_id != project:
        raise ValueError("Firebase Admin project does not match --project")
    uid = "wellness_check_" + uuid4().hex
    try:
        auth.get_user(uid, app=app)
    except auth.UserNotFoundError:
        pass
    initialize_firebase().collection("users").document(uid).get(field_paths=["status"])
    return {
        "project": project,
        "Auth": "emulator" if os.getenv("FIREBASE_AUTH_EMULATOR_HOST") else "managed",
        "Firestore": "emulator" if os.getenv("FIRESTORE_EMULATOR_HOST") else "managed",
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True, help="Expected Firebase project ID")
    args = parser.parse_args()
    try:
        result = check(args.project)
    except Exception as exc:
        parser.exit(1, f"Firebase connection check failed ({type(exc).__name__}). Check project, ADC and IAM.\n")
    print(f'{result["project"]} — Auth ({result["Auth"]}) and Firestore ({result["Firestore"]}) reads succeeded.')

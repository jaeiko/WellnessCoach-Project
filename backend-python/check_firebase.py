"""Check Firebase Admin access, optionally writing and deleting a synthetic survey."""
import argparse
import os
from datetime import datetime, timezone
from uuid import uuid4

from firebase_admin import auth
from firebase_utils import daily_survey, firebase_app, initialize_firebase


def check(project, *, survey_round_trip=False):
    app = firebase_app()
    if app.project_id != project:
        raise ValueError("Firebase Admin project does not match --project")
    uid = "wellness_check_" + uuid4().hex
    try:
        auth.get_user(uid, app=app)
    except auth.UserNotFoundError:
        pass
    else:
        raise RuntimeError("The generated test user already exists. Run the check again.")
    db = initialize_firebase()
    user = db.collection("users").document(uid)
    if user.get(field_paths=["status"]).exists:
        raise RuntimeError("The generated test document already exists. Run the check again.")
    if survey_round_trip:
        day = datetime.now(timezone.utc).date().isoformat()
        ref = user.collection("surveys").document("daily_v1_" + day)
        if ref.get().exists:
            raise RuntimeError("The generated survey already exists. Run the check again.")
        answer = "synthetic connection check"
        try:
            daily_survey(db, uid, day, "first-room", "answer", answer)
            recalled, _ = daily_survey(db, uid, day, "second-room", "ask", "")
            if recalled.get("answer") != answer or recalled.get("askedSession") != "first-room":
                raise RuntimeError("The second room did not retrieve the saved test answer.")
        finally:
            ref.delete()
    return {
        "project": project,
        "Auth": "emulator" if os.getenv("FIREBASE_AUTH_EMULATOR_HOST") else "managed",
        "Firestore": "emulator" if os.getenv("FIRESTORE_EMULATOR_HOST") else "managed",
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True, help="Expected Firebase project ID")
    parser.add_argument("--survey-round-trip", action="store_true",
                        help="Save a synthetic answer, read it from another room and delete the test document")
    args = parser.parse_args()
    try:
        result = check(args.project, survey_round_trip=args.survey_round_trip)
    except Exception as exc:
        parser.exit(1, f"Firebase connection check failed ({type(exc).__name__}). Check project, ADC and IAM.\n")
    print(f'{result["project"]} — Auth ({result["Auth"]}) and Firestore ({result["Firestore"]}) reads succeeded.')
    if args.survey_round_trip:
        print("Survey saved, read from a second room and deleted.")

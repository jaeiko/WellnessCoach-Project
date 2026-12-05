"""Run a synthetic mobile user's survey across two rooms on the deployed API."""
import argparse
import json
import sys
from datetime import datetime
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urlsplit
from urllib.request import Request, urlopen
from zoneinfo import ZoneInfo

PROJECT = "wellnesscoach-agentic-ai"
PACKAGE = "com.samsung.health.mysteps"
AUTH_API = "https://identitytoolkit.googleapis.com/v1"
CONFIG = Path(__file__).resolve().parents[1] / "android-app/app/google-services.json"


def request(url, body=None, headers=None):
    payload = json.dumps(body).encode() if body is not None else None
    headers = {"Content-Type": "application/json", **(headers or {})}
    with urlopen(Request(url, data=payload, headers=headers), timeout=100) as response:
        return json.load(response)


def verify(url, signup_url, signup_headers):
    if request(url + "/health") != {"status": "ready", "mode": "live"}:
        raise RuntimeError("The service did not report ready in live mode.")
    disclosure = request(url + "/privacy")
    probe = {"userId": "synthetic-check", "sessionId": "first-room", "message": "기록 분석해줘"}
    try:
        request(url + "/chat", probe)
    except HTTPError as error:
        if error.code != 401:
            raise
    else:
        raise RuntimeError("The unauthenticated chat request was accepted.")

    account = request(signup_url, {"returnSecureToken": True}, signup_headers)
    uid = account["localId"]
    headers = {"Authorization": "Bearer " + account["idToken"], "X-Wellness-Consent": disclosure["version"]}
    day = datetime.now(ZoneInfo("Asia/Seoul")).date().isoformat()
    answer = "배포 점검용 합성 답변입니다. 낮에 6시간 잤어요."

    def chat(room, message):
        payload = {"userId": uid, "sessionId": room, "observationDate": day, "message": message}
        return request(url + "/chat", payload, headers)["chatResponse"]

    try:
        if "어젯밤 얼마나" not in chat("first-room", "기록 분석해줘"):
            raise RuntimeError("The initial questionnaire did not open.")
        if "설문 답변을 반영했어요" not in chat("first-room", "설문 답변: " + answer):
            raise RuntimeError("The survey reply was not acknowledged.")
        reused = chat("second-room", "기록 분석해줘")
        if "같은 날짜에 남긴 설문 답변을 참고할게요" not in reused:
            raise RuntimeError("The second room did not reuse the survey.")
        if "지난 답변: " + answer not in chat("second-room", "설문 다시 보기"):
            raise RuntimeError("The stored answer did not match.")
    finally:
        try:
            deleted = request(url + "/account/delete", {"userId": uid}, headers)
            if deleted.get("deleted") is not True:
                raise RuntimeError("Account deletion was not confirmed.")
        except Exception:
            print(f"Cleanup needs attention for synthetic Firebase UID {uid}.", file=sys.stderr)
            raise


def cloud_run_origin(value):
    target = value.rstrip("/")
    parsed = urlsplit(target)
    if (parsed.scheme != "https" or not (parsed.hostname or "").endswith(".run.app")
            or parsed.netloc != parsed.hostname or parsed.path or parsed.query or parsed.fragment):
        raise argparse.ArgumentTypeError("Use the Cloud Run service's HTTPS origin.")
    return target


def mobile_signup():
    config = json.loads(CONFIG.read_text())
    if config["project_info"]["project_id"] != PROJECT:
        raise ValueError("The Android registration points to another Firebase project.")
    app = next(item for item in config["client"]
               if item["client_info"]["android_client_info"]["package_name"] == PACKAGE)
    query = urlencode({"key": app["api_key"][0]["current_key"]})
    return AUTH_API + "/accounts:signUp?" + query, {"X-Android-Package": PACKAGE}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("url", type=cloud_run_origin, help="HTTPS URL returned by gcloud run services describe")
    target = parser.parse_args().url
    try:
        verify(target, *mobile_signup())
        print("PASS: live HTTPS, Firebase sign-in, authenticated coach reply, cross-room survey and test account deletion.")
    except HTTPError as error:
        parser.exit(1, f"Verification failed (HTTP {error.code}) at {urlsplit(error.url).path}.\n")
    except (URLError, OSError, RuntimeError, ValueError) as error:
        parser.exit(1, f"Verification failed: {error}.\n")


if __name__ == "__main__":
    main()

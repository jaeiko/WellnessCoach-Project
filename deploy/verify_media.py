"""Check a real meal and a real duplex audio turn using a disposable Firebase user."""
import argparse
import base64
import json
from pathlib import Path
import subprocess
import time
from urllib.error import HTTPError

from verify_service import cloud_run_origin, mobile_signup, request

HERE = Path(__file__).resolve().parent


def check(url):
    spec = request(url + "/openapi.json")
    if not {"/voice/session", "/meals/analyze"} <= spec["paths"].keys():
        raise RuntimeError("This Cloud Run revision does not have the new media endpoints.")
    consent = request(url + "/privacy")["version"]
    endpoint, app_headers = mobile_signup()
    account = request(endpoint, {"returnSecureToken": True}, app_headers)
    uid = account["localId"]
    headers = {"Authorization": "Bearer " + account["idToken"], "X-Wellness-Consent": consent}
    try:
        photo = base64.b64encode((HERE / "fixtures/coffee.jpg").read_bytes()).decode()
        start = time.monotonic()
        estimate = request(url + "/meals/analyze", {"userId": uid, "jpeg": photo}, headers)
        foods = estimate["items"]
        if not foods or not any(any(word in item["name"].lower() for word in
                ("커피", "에스프레소", "라테", "라떼", "카푸치노", "아메리카노", "coffee", "espresso", "cappuccino", "latte"))
                for item in foods):
            raise RuntimeError("The public coffee photo was not recognized as coffee.")
        for item in foods:
            if not 0 < item["low"] <= item["grams"] <= item["high"] or any(item[k] < 0 for k in ("kcal","carbs","protein","fat")):
                raise RuntimeError("The meal estimate has invalid quantities.")
        print(f"PASS vision ({time.monotonic()-start:.2f}s): {', '.join(i['name'] for i in foods)}", flush=True)
        body = {"userId": uid, "history": [], "context": {"confirmed": {"goal": {
            "value": "점심 뒤 17분 걷기", "source": "직접 답변", "date": time.strftime("%Y-%m-%d")}}}}
        ticket = request(url + "/voice/session", body, headers)
        # Only the child process receives the one-use credential, on stdin.
        subprocess.run(["node", str(HERE / "verify_live.cjs")], input=json.dumps(ticket), text=True,
                       check=True, timeout=65)
    finally:
        deleted = request(url + "/account/delete", {"userId": uid}, headers)
        if deleted.get("deleted") is not True:
            raise RuntimeError("The synthetic account was not deleted.")
        print("PASS media test account deletion", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("url", type=cloud_run_origin)
    try:
        check(parser.parse_args().url)
    except HTTPError as err:
        parser.exit(1, f"Verification failed (HTTP {err.code}).\n")
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as err:
        parser.exit(1, f"Verification failed: {err}.\n")

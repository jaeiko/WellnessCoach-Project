"""Exercise meal vision and one native audio turn on a staged service using a disposable account."""
import argparse
import base64
import json
from pathlib import Path
import subprocess
import sys
import time
from urllib.error import HTTPError
from urllib.parse import urlsplit

from verify_service import cloud_run_origin, mobile_signup, request

HERE = Path(__file__).resolve().parent
REASONS = {"prepayment_depleted", "rate_limited", "provider_permission", "provider_request",
           "provider_timeout", "invalid_estimate", "provider_unavailable"}


def vision(url, uid, headers):
    photo = base64.b64encode((HERE / "fixtures/coffee.jpg").read_bytes()).decode()
    start = time.monotonic()
    foods = request(url + "/meals/analyze", {"userId": uid, "jpeg": photo}, headers)["items"]
    names = [food["name"].lower() for food in foods]
    coffee = ("커피", "에스프레소", "라테", "라떼", "카푸치노", "아메리카노", "coffee", "espresso", "cappuccino", "latte")
    if not any(word in name for name in names for word in coffee):
        raise RuntimeError("The public coffee photo was not recognized as coffee.")
    for item in foods:
        if not 0 < item["low"] <= item["grams"] <= item["high"] or any(item[k] < 0 for k in ("kcal", "carbs", "protein", "fat")):
            raise RuntimeError("The meal estimate has invalid quantities.")
    print(f"PASS /meals/analyze, coffee recognized in {time.monotonic()-start:.2f}s", flush=True)


def voice(url, uid, headers):
    body = {"userId": uid, "history": [], "context": {"confirmed": {"goal": {
        "value": "점심 뒤 17분 걷기", "source": "직접 답변", "date": time.strftime("%Y-%m-%d")}}}}
    ticket = request(url + "/voice/session", body, headers)
    print("PASS /voice/session, single-use ticket received. Checking audio.", flush=True)
    # Only the child process receives the one-use credential, on stdin.
    result = subprocess.run(["node", str(HERE / "verify_live.cjs"), url], input=json.dumps(ticket),
                            text=True, timeout=65)
    if result.returncode:
        raise RuntimeError("Audio round trip did not pass.")


def http_failure(error):
    reason = error.headers.get("X-Wellness-Media-Error", "")
    suffix = f", {reason}" if reason in REASONS else ""
    return f"HTTP {error.code} at {urlsplit(error.url).path}{suffix}"


def check(url):
    paths = request(url + "/openapi.json")["paths"]
    if not {"/voice/session", "/meals/analyze"} <= paths.keys():
        raise RuntimeError("This Cloud Run revision does not have both media endpoints.")
    consent = request(url + "/privacy")["version"]
    endpoint, app_headers = mobile_signup()
    account = request(endpoint, {"returnSecureToken": True}, app_headers)
    uid = account["localId"]
    headers = {"Authorization": "Bearer " + account["idToken"], "X-Wellness-Consent": consent}
    failures = []
    try:
        for name, probe in (("meal vision", vision), ("native audio", voice)):
            try:
                probe(url, uid, headers)
            except HTTPError as error:
                failures.append(name)
                print(f"FAIL {name}: {http_failure(error)}", file=sys.stderr, flush=True)
            except (OSError, ValueError, KeyError, RuntimeError, subprocess.SubprocessError) as error:
                failures.append(name)
                print(f"FAIL {name}: {error if isinstance(error, RuntimeError) else type(error).__name__}",
                      file=sys.stderr, flush=True)
    finally:
        deleted = request(url + "/account/delete", {"userId": uid}, headers)
        if deleted.get("deleted") is not True:
            raise RuntimeError("The synthetic account was not deleted.")
        print("PASS media test account deletion", flush=True)
    if failures:
        raise RuntimeError("Failed checks: " + ", ".join(failures))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("url", type=cloud_run_origin)
    try:
        check(parser.parse_args().url)
    except HTTPError as error:
        parser.exit(1, http_failure(error) + "\n")
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        parser.exit(1, f"Verification failed: {error}.\n")

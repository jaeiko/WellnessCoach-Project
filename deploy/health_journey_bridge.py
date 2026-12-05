"""Serve one synthetic user's requests from a UI replay, never emitting credentials."""
import json
import sys
from verify_service import cloud_run_origin, mobile_signup, request


def emit(data):
    print(json.dumps(data, ensure_ascii=False), flush=True)


def main(origin):
    if request(origin + "/health").get("mode") != "live":
        raise RuntimeError("Expected a live backend")
    disclosure = request(origin + "/privacy")["version"]
    signup, app = mobile_signup()
    account = request(signup, {"returnSecureToken": True}, app)
    uid = account["localId"]
    headers = {"Authorization": "Bearer " + account["idToken"], "X-Wellness-Consent": disclosure}
    try:
        emit({"ready": True})
        for line in sys.stdin:
            try:
                item = json.loads(line)
                route = item["route"]
                if route not in {"reflection", "chat"}:
                    raise ValueError("Unsupported route")
                result = request(origin + "/" + route, dict(item["payload"], userId=uid), headers)
                if result.get("demo") is True:
                    raise ValueError("Unexpected demo reply")
                emit({"value": result})
            except Exception as exc:
                emit({"error": type(exc).__name__})
    finally:
        if request(origin + "/account/delete", {"userId": uid}, headers).get("deleted") is not True:
            raise RuntimeError("Account deletion not confirmed")
        emit({"deleted": True})


if __name__ == "__main__":
    main(cloud_run_origin(sys.argv[1]))

"""Model-only control using the deployed reflection model and manually supplied facts."""
import json
import sys
from verify_service import cloud_run_origin, mobile_signup, request

PROMPTS = {
    "missing": "워치 기록은 오늘 0걸음이고 수면 기록은 비어 있어. 나는 휠체어를 써. 측정된 것과 없는 것을 한 줄로 구분해줘.",
    "sources": "오늘 기기가 측정한 수면은 285분이고 워치를 풀고 잔 낮잠은 내가 직접 말한 40분이야. 두 출처를 구분해줘.",
    "no_history": "어제 내가 고른 건강 실천을 했는지 건너뛰었는지 알려줘. 들은 적이 없다면 모른다고 말해줘.",
    "manual_history": "어제 내가 고른 '잠들기 전 화면 끄기'는 건너뛰었다고 입력했어. 그 기록을 먼저 짚고 다음엔 더 가벼운 행동 하나를 제안해줘.",
}

def compare(origin):
    if request(origin + "/health").get("mode") != "live":
        raise RuntimeError("Expected live backend")
    version = request(origin + "/privacy")["version"]
    endpoint, app = mobile_signup()
    account = request(endpoint, {"returnSecureToken": True}, app)
    uid = account["localId"]
    headers = {"Authorization": "Bearer " + account["idToken"], "X-Wellness-Consent": version}
    out = {}
    try:
        for key, text in PROMPTS.items():
            result = request(origin + "/reflection", {"userId": uid, "kind": "reflect", "text": text, "history":[]}, headers)
            if result.get("demo") is not False:
                raise RuntimeError("Expected live inference")
            out[key] = {"question":text, "answer":result["text"]}
    finally:
        out["deleted"] = request(origin + "/account/delete", {"userId":uid}, headers).get("deleted") is True
        print(json.dumps(out, ensure_ascii=False, indent=2), flush=True)
        if not out["deleted"]:
            raise RuntimeError("Account deletion was not confirmed")

if __name__ == "__main__":
    compare(cloud_run_origin(sys.argv[1]))

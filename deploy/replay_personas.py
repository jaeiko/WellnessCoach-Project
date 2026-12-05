"""Replay seven independent Korean coaching conversations and print their replies as JSON lines."""
import argparse
import json
import sys
import time
from datetime import date, datetime, timedelta
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from zoneinfo import ZoneInfo

from verify_service import cloud_run_origin, mobile_signup, request


def scenarios(day):
    tomorrow = day + timedelta(days=1)
    steps = {"exercise_data": [{"stats": {"total_steps": 3150}}]}
    wheelchair = {"exercise_data": [{"stats": {"total_steps": 0}}], "sleep_data": {"duration_minutes": 420}}

    def chat(message, metrics=None, room="first", observed=day):
        return "/chat", {
            "message": message, "sessionId": room, "observationDate": observed.isoformat(),
            "healthData": {"date": observed.isoformat(), **(metrics or {})},
        }

    return {
        "meeting": [
            chat("다음 회의까지 3분뿐이야. 자리에서 소리 없이 할 수 있는 휴식 한 가지만, 한 문장으로 추천해 줘."),
            chat("회의가 앞당겨져서 30초만 가능해. 방금 제안을 30초 버전 한 문장으로 줄여줘."),
        ],
        "skip": [
            chat("기록 분석해줘"),
            chat("설문에는 답하지 않을게. 이 문장은 설문에 저장하지 말고, 화면에서 눈을 1분 쉬는 방법 한 가지만 추천해 줘."),
            chat("설문 다시 보기", room="second"),
        ],
        "night": [
            chat("기록 분석해줘"),
            chat("설문 답변: 야간 근무 후 낮에 6시간 잤고, 저녁 산책은 쉬었어요."),
            chat("설문 답변을 수정할게요. 야간 근무 후 낮에 5시간 잤고, 저녁 산책은 쉬었어요."),
            chat("설문 다시 보기", room="second"),
            chat("설문 다시 보기", room="second", observed=tomorrow),
        ],
        "partial": [
            chat("걸음 수만 알려줘. 수면은 기록하지 않았고 설문은 건너뛸게.", steps),
            chat("수면은 몇 시간이야? 모르면 미기록이라고만 답해줘.", steps),
        ],
        "wheels": [
            chat("휠체어로 이동해. 0걸음은 측정값이고 오늘은 걷기 목표가 없어. 저녁에 앉아서 음악을 5분 듣는 습관 하나만 정리해줘.", wheelchair),
            chat("오늘은 이어폰도 없어. 방금 정한 일을 내일로 미루는 문장을 한 줄만 써줘.", wheelchair),
        ],
        "journal": [
            ("/reflection", {"kind": "listen", "text": "발표를 하고 나서 마음이 복잡해. 슬픈 건 아니야. 지금은 해결책 없이 한 문장만 들어줬으면 해."}),
            ("/reflection", {"kind": "journal", "text": "오늘 발표 때문에 긴장했지만 슬프진 않았다. 집에 와서 음악을 들었고 운동은 하지 않았다."}),
        ],
        "reminder": [
            chat("내일 오전 8시에 물병 챙기라고 알림을 설정해줘. 앱에서 등록할 수 없으면 내가 휴대폰에 복사할 짧은 제목 하나만 줘."),
            chat("8시에서 9시로 바꿀게. 복사할 제목에 시간도 넣어줘."),
        ],
    }


def delete_probe(url, uid, headers):
    for attempt in range(3):
        try:
            if request(url + "/account/delete", {"userId": uid}, headers).get("deleted") is True:
                return
        except (URLError, TimeoutError):
            pass
        if attempt < 2:
            time.sleep(attempt + 1)
    raise RuntimeError(f"Cleanup needs attention for synthetic Firebase UID {uid}.")


def replay(url, signup, consent, turns):
    signup_url, signup_headers = signup
    account = request(signup_url, {"returnSecureToken": True}, signup_headers)
    uid = account["localId"]
    headers = {"Authorization": "Bearer " + account["idToken"], "X-Wellness-Consent": consent}
    results = []
    try:
        for path, fields in turns:
            response = request(url + path, dict(fields, userId=uid), headers)
            reply = response["chatResponse" if path == "/chat" else "text"]
            results.append({"path": path, "input": fields, "reply": reply})
    finally:
        delete_probe(url, uid, headers)
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("url", type=cloud_run_origin, help="HTTPS origin of the WellnessCoach deployment to check")
    parser.add_argument("--day", type=date.fromisoformat, help="Observation date (defaults to yesterday in Seoul)")
    args = parser.parse_args()
    day = args.day or datetime.now(ZoneInfo("Asia/Seoul")).date() - timedelta(days=1)
    try:
        if request(args.url + "/health") != {"status": "ready", "mode": "live"}:
            raise RuntimeError("Expected a ready, live WellnessCoach service.")
        consent = request(args.url + "/privacy")["version"]
        signup = mobile_signup()
        for name, turns in scenarios(day).items():
            replies = replay(args.url, signup, consent, turns)
            print(json.dumps({"persona": name, "turns": replies, "deleted": True}, ensure_ascii=False), flush=True)
    except HTTPError as error:
        parser.exit(1, f"HTTP {error.code} at {urlsplit(error.url).path}.\n")
    except (URLError, OSError, RuntimeError, ValueError) as error:
        parser.exit(1, f"Replay failed: {error}.\n")


if __name__ == "__main__":
    main()

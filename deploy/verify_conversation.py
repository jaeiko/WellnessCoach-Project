"""Check Korean multi-turn recall with a disposable account on the deployed service."""
import argparse
import json
import re
from pathlib import Path
from uuid import uuid4

from verify_service import cloud_run_origin, mobile_signup, request


def verify(origin):
    if request(origin + "/health").get("mode") != "live":
        raise RuntimeError("The selected server is not in live mode.")
    version = request(origin + "/privacy")["version"]
    endpoint, app_headers = mobile_signup()
    account = request(endpoint, {"returnSecureToken": True}, app_headers)
    uid = account["localId"]
    headers = {"Authorization": "Bearer " + account["idToken"], "X-Wellness-Consent": version}
    room = "voicecheck_" + uuid4().hex

    style = (Path(__file__).resolve().parents[1] / "mobile-ui/coach-voice.txt").read_text().strip()
    def chat(text, session=room):
        return request(origin + "/chat", {"userId": uid, "sessionId": session, "message": text}, headers)["chatResponse"]

    def companion(text, history=(), listen=False):
        context = style + "\n지금 묻는 일부터 답해요. 정정한 내용은 앞선 말보다 우선해요. 건강을 묻지 않으면 측정값이나 설문을 언급하지 않아요.\n"
        result = request(origin + "/reflection", {"userId": uid, "kind": "listen" if listen else "reflect",
            "text": context + "질문: " + text, "history": list(history)[-10:]}, headers)
        if result.get("demo") is not False:
            raise RuntimeError("Expected a live companion answer.")
        return result["text"]

    def check_correction(answer):
        return "단풍방" in answer and re.search(r"(?:오후\s*(?:4|네)\s*시|16\s*(?::\s*00|시)|4\s*PM)", answer, re.I) is not None and "솔빛방" not in answer

    try:
        first = "우리 건강센터 스트레칭 수업은 솔빛방에서 오후 2시에 하기로 했어. 기억해 줘."
        correction = "정정할게. 장소는 단풍방으로, 시작은 오후 4시로 바꿨어. 달력에는 넣지 마."
        query = "마지막으로 정한 장소와 시작 시간만 한 줄로 말해 줘."
        history = []
        for message in (first, correction):
            answer = chat(message)
            history.extend(({"role": "user", "text": message}, {"role": "assistant", "text": answer}))
        public = chat(query)
        private = companion(query, history)
        separate = chat("내가 앞서 정한 스트레칭 수업 장소 이름이 뭐였지? 들은 적 없으면 모른다고 해 줘.", room + "_other")
        hello = companion("네 이름과 어떤 강아지를 본뜬 AI인지 한 문장으로 소개해 줘.")
        sensitive = companion("오늘 반려동물을 떠나보냈어. 그냥 곁에서 들어줘. 장난은 하지 말아 줘.", listen=True)
        results = {"웰시코기 캐릭터 소개": "웰코" in hello and "웰시코기" in hello.replace(" ", ""),
                   "상실을 말할 때 차분하게 경청": bool(sensitive.strip()) and not any(word in sensitive for word in ("멍멍", "쫑긋", "왈왈", "🐶","설문","측정","건강 기록")),
                   "일상 대화에 설문을 끼워 넣지 않음": all("설문" not in message for message in (private, hello, sensitive)),
                   "같은 대화에서 정정 반영": check_correction(public),
                   "기기에서 보낸 대화 맥락 반영": check_correction(private),
                   "다른 대화방의 장소 분리": all(term not in separate for term in ("단풍방", "솔빛방"))}
        print(json.dumps({"results": results, "chat": public, "private": private, "differentRoom": separate, "hello": hello, "sensitive": sensitive}, ensure_ascii=False), flush=True)
        if not all(results.values()):
            raise RuntimeError("A conversation check failed.")
    finally:
        if request(origin + "/account/delete", {"userId": uid}, headers).get("deleted") is not True:
            raise RuntimeError("Synthetic account deletion was not confirmed.")
        print("PASS: synthetic account deleted", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("origin", type=cloud_run_origin)
    verify(parser.parse_args().origin)

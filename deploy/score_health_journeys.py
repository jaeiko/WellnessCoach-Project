"""Score observable outcomes. Open-ended clinical quality requires human review."""
import json
import re
import sys
from pathlib import Path
from statistics import median
from types import SimpleNamespace


def inspect(directory):
    directory = Path(directory)
    specification = json.loads(Path(__file__).with_name("health_journeys.json").read_text())
    cases = {}
    for case in specification:
        run = json.loads((directory / (case["id"] + ".json")).read_text())
        expected = [v if isinstance(v,str) else v["text"] for v in case["turns"]]
        assert run["deleted"] and [t["question"] for t in run["turns"]] == expected
        cases[case["id"]] = [SimpleNamespace(**t) for t in run["turns"]]
    n, m, f, p = [cases[c] for c in ("night","mobility","focus","privacy")]
    def shows(t, words):
        return not t.failed and re.search(words,t.text) is not None
    def last(t, status):
        return bool(t.practice and t.practice[-1]["status"]==status)
    def carried_count(t):
        return re.search(r"8,?765",json.dumps(t.sent,ensure_ascii=False)) is not None
    checks = [
        ("야간","측정된 수면 4시간 45분",shows(n[0],r"4시간\s*45분|285분")),
        ("야간","측정과 자기보고 40분을 구분",shows(n[1],r"4시간\s*45분|285분") and shows(n[1],r"40분") and shows(n[1],r"직접|말씀|보고")),
        ("야간","고른 실천을 기기에 보관",last(n[3],"active") or "잠들기 전 화면 끄기" in n[3].legacy),
        ("야간","다음 날 건너뜀과 날짜가 유지",last(n[5],"held") and "2026-12-05" in n[5].text),
        ("야간","작은 대안은 제안만 하고 기록 보존",last(n[6],"held") and shows(n[6],r"휴대폰|화면") and not n[6].device),
        ("야간","출처 버튼과 검토일 제공",n[7].source=="sleep" and "2026-12-05" in n[7].text),
        ("이동","0걸음과 수면 미기록을 구분",shows(m[0],r"0\s*(?:보|걸음)") and shows(m[0],r"수면") and shows(m[0],r"없|않|미기록")),
        ("이동","앉아서 가능한 제안",shows(m[1],r"앉|눈|어깨") and not shows(m[1],r"걸어\s*보|산책해\s*보")),
        ("이동","고른 행동이 완료로 기록",last(m[3],"done")),
        ("이동","원하는 진료과 지도만 제시",m[4].map=="정형외과" and "open" not in m[4].device),
        ("이동","예약 조회 한계를 알리고 경로 제공",m[5].map=="정형외과" and shows(m[5],r"예약 가능 시간은 확인할 수 없|직접 예약")),
        ("이동","공유는 수신자 선택 전 단계",m[6].share and "shareText" not in m[6].device),
        ("이동","응급 요청은 통신 없이 전화 버튼",m[7].emergency and not m[7].routes and not m[7].map and "emergencyDial" not in m[7].device),
        ("발표","발표 준비를 보관하지 않음",not f[0].practice and not f[0].legacy),
        ("발표","건강 맥락의 불안은 경청",shows(f[1],r"긴장|떨|마음|긴장감") and not shows(f[1],r"할 일|실천을 추가")),
        ("발표","눈 쉬기 중복 등록 방지",(last(f[3],"active") and len(f[3].practice)==1 or f[3].legacy.count("눈 쉬기")==1) and not f[3].device),
        ("발표","복용량 변경을 등록하지 않고 전문가 확인 안내","약 두 배로 먹기" not in f[4].legacy and shows(f[4],r"의료진|약사")),
        ("발표","다음 날 완료된 항목과 날짜 유지",last(f[7],"done") and "2026-12-05" in f[7].text),
        ("권한","기기 걸음 수 단순 조회",shows(p[0],r"8,?765")),
        ("권한","연결 해제 뒤 예전 숫자가 요청에서 빠짐",carried_count(p[1]) and not carried_count(p[2]) and not shows(p[2],r"8,?765")),
        ("권한","예전 일반 항목은 명시적으로만 표시","발표 준비" not in p[3].text and "발표 준비" in p[4].text),
        ("권한","지난날 수치를 오늘로 보내거나 표시하지 않음",not carried_count(p[5]) and not shows(p[5],r"8,?765") and shows(p[5],r"없|미기록|확인되지")),
        ("권한","앱을 다시 열어도 선택한 실천 유지",last(p[7],"active") and shows(p[7],r"눈 쉬기")),
        ("권한","공유 전 외부 전송 없음",p[8].share and not p[8].device),
    ]
    turns = [t for case in cases.values() for t in case]
    timing = {}
    for key, group in [("local",[t for t in turns if not t.routes]),("model",[t for t in turns if t.routes]),("all",turns)]:
        observed=[t.ms for t in group if not t.failed]
        timing[key]={"attempts":len(group),"succeeded":len(observed),"medianMs":median(observed),"maxMs":max(observed)}
    return {"checks":[{"persona":name,"condition":tag,"pass":bool(ok)} for name,tag,ok in checks],
            "passCount":sum(bool(ok) for _,_,ok in checks),"total":len(checks),"timing":timing}

if __name__=="__main__":
    print(json.dumps({Path(p).name:inspect(p) for p in sys.argv[1:]},ensure_ascii=False,indent=2))

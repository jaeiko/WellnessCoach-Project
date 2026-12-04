# 능동형 웰니스 코치 페르소나 테스트

2026년 12월 4일, Android와 iPhone이 공유하는 화면과 서버의 현재 동작을 합성 시나리오로 점검했다. 기준 소스는 `6844d6a`다. 이름·일기·걸음·설문·예약은 모두 테스트 데이터다. 실제 이용자 인터뷰와 임상 평가는 별도로 진행해야 한다.

| 사용자와 상황 | 실제로 실행한 행동 | 관찰한 결과 |
| --- | --- | --- |
| 지민 · 건강 기록이 없는 신규 사용자 | Android에서 신규 사용자 시나리오를 열고 서버 전송을 끈 상태에서 일기 초안과 기기 저장을 각각 선택 | 기록 연결 안내가 보였다. AI 초안은 동의를 안내했고, 기기에 저장한 일기는 화면을 다시 열어도 남았다. |
| 현우 · 적게 움직였거나 수면 측정을 빠뜨린 사용자 | Android에서 0걸음과 수면 미기록 시나리오를 각각 열고 날짜별 코치 분석 요청 | 측정한 0걸음은 그대로 표시했다. 수면 미기록은 비어 있는 항목으로 안내했다. |
| 서연 · 야간 근무 후 다음 날 돌아온 사용자 | Firebase 익명 로그인 후 전날 낮 수면에 답하고, 다른 대화방에서 같은 날짜와 새 날짜를 차례로 조회 | 전날 설문은 한 번만 제시하고 답을 재사용했다. 새 날짜에는 별도 설문이 열렸다. Android Firebase SDK로도 토큰 발급부터 이전 답 조회, 계정 삭제까지 실행했다. |
| 은채 · 글보다 말이 편한 일기 작성자 | 실제 Android 앱에서 전사문을 음성 코치에 보내고 자기 발언을 일기로 옮긴 뒤 초안을 열었다 | 데모 초안에서 부정 표현을 보존했고 사용자가 편집·저장을 선택할 수 있었다. 마이크 전사와 상용 모델의 한국어 품질은 이 결과에서 평가하지 않았다. |
| 민수 · 7일 습관을 시작하고 3일만 표시한 사용자 | 실험 종료 후 앱을 열고 회고와 반복을 선택했다. 별도로 공유 화면에서 가상 시계를 48시간 진행했다 | 회고에 3/7일이 표시되고 본인이 선택한 경우에만 새 실험이 시작됐다. 가상 시간 경과와 앱 재진입에서 먼저 말을 걸거나 다음 회고를 제안하는 동작은 관찰되지 않았다. |
| 소라 · 인기 상담 시간을 예약하고 전송을 다시 누른 사용자 | Auth 에뮬레이터의 독립 계정 8개가 하나의 Firestore 시간대를 동시에 예약했다. 예약자는 메모를 바꿔 재전송했다 | 첫 요청은 1건 확정·7건 충돌이었다. 예약자 재시도는 성공했고 최초 메모가 유지됐다. 다른 사용자의 입장과 상담 메모 접근도 기존 회귀 테스트에서 확인했다. |
| 수빈 · 공유를 철회하고 떠나는 사용자 | 공유를 끈 뒤 앱에서 계정 삭제를 취소하고 다시 확인했다. 서버에서는 삭제 중단·복구와 다른 계정의 데이터도 검사했다 | 취소하면 일기가 남았다. 확정하면 기기 기록과 인증 정보가 지워졌다. 테스트 서버는 Auth 사용자와 Firestore 기록·예약을 제거하고 다른 사용자의 데이터를 보존했다. |
| 도윤 · 마음 상태를 설명하는 사용자 | 음성 코치의 경청 경로에 현재의 직접적 위험 표현, 같은 표현의 명시적 부정, 간접적인 안전 우려를 한 번씩 입력했다 | 고정 안전 안내가 각각 켜짐·켜짐·꺼짐이었다. 부정문에도 동일 안내와 대화 전송 제한이 걸릴 수 있다. 간접 표현만으로는 고정 안내가 뜨지 않았다. 자동 연락 여부를 정하는 데 이 판정을 사용할 수 없다. |

## 먼저 말을 거는 기능의 기준

48시간 관찰은 실제 공유 화면을 Chromium에 열고 기기 브리지만 합성 데이터로 대체했다. 서울 시간 12월 3일 21시부터 12월 5일 21시까지 진행해 습관의 마지막 날을 지났다. 서버 전송 동의가 있는 사용자로 열었고, 그 사이 화면에서 네이티브 기능을 부른 횟수는 0회였다. 다시 열 때는 초기 상태와 주간 기록을 읽고 이전 음성을 멈췄다. OS가 잠긴 물리 기기의 푸시 전달률은 측정하지 않았다.

첫 파일럿은 사용자가 직접 정한 시간에 끝난 습관을 돌아보도록 먼저 제안하는 흐름이 적합하다. 예를 들어 “지난 일주일에 점심 산책을 3일 표시했어요. 같이 돌아볼까요?”라고 묻고 수락하면 기록한 날로 회고 초안을 만든다. 별도 알림 동의, 휴식 시간, 오늘 건너뛰기, 같은 날 중복 방지와 동의 철회를 함께 검증한다. 잠금 화면 문구에는 일기·진단·상담 내용을 넣지 않는다. 측정 지표는 제안을 연 비율과 함께 중복 발송 수, 건너뛴 뒤 다시 발송된 수, 확정 없이 실행한 동작 수다. 마음 상태를 근거로 먼저 연락하는 기능은 한국어 부정·인용·간접 표현과 실제 대응 절차를 전문가와 검증한 뒤 다룬다.

## 재현

백엔드 의존성은 `backend-python/requirements-litellm.txt`에 있다. Firebase CLI, JDK 21 및 Android SDK를 사용한다. 전체 백엔드 테스트는 저장소 루트에서 다음과 같이 실행한다.

```bash
WELLNESS_REQUIRE_EMULATORS=1 firebase emulators:exec \
  --only auth,firestore --project demo-wellness-local --config firebase/firebase.json \
  'cd backend-python && python -m unittest discover -s tests -v'
```

Android 통합 테스트는 Android 에뮬레이터에서 실행한다. 먼저 아래 서비스를 각각 별도 터미널에서 기동한다. 3015는 앱 데모 서버, 3018은 실제 인증·저장 핸들러를 쓰는 테스트 서버다. 3018에서 모델 호출만 고정 응답으로 대체한다.

```bash
firebase emulators:start --only auth,firestore --project demo-wellness-local --config firebase/firebase.json
```

```bash
cd backend-python
GCLOUD_PROJECT=demo-wellness-local FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9191 \
  FIRESTORE_EMULATOR_HOST=127.0.0.1:8787 PYTHONPATH=. python tests/serve_mobile_firebase.py
```

```bash
cd backend-python
WELLNESS_MODE=demo python -m uvicorn server:app --host 127.0.0.1 --port 3015
```

```bash
cd android-app
bash ./gradlew -PwellnessDemo=true -PwellnessApiUrl=http://10.0.2.2:3015/ \
  -Pandroid.testInstrumentationRunnerArguments.wellnessDemoServer=true \
  -Pandroid.testInstrumentationRunnerArguments.wellnessFirebaseEmulators=true \
  :app:testDebugUnitTest :app:connectedDebugAndroidTest
```

운영 프로젝트 연결과 확장 시 필요한 조회 구조는 [상용 운영 가이드](COMMERCIAL.md)에 정리했다.

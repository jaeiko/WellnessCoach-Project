# 웰시코기

웰시코기는 강아지 캐릭터 웰코와 채팅하거나 통화하는 건강·생활 가이드입니다. 글로 묻거나 앱 안에서 통화를 시작하면 같은 대화에 이어집니다. Android에서는 워치와 삼성 헬스에서 허용한 수면, 활동, 식사 등의 기록을 대화 중에도 받을 수 있습니다. iPhone은 건강 앱에서 허용한 오늘의 걸음과 수면을 선택해 연결합니다.

대화에서 **건강 실천**을 눌러 지금 할 수 있는 행동 하나를 고릅니다. “오늘 실천은 건너뛸게”, “내 건강 실천 보여줘”로 결과를 남기고 다음 날 이어갑니다. “근처 내과 찾아줘”는 지도, “방금 답변 공유해줘”는 받을 사람을 직접 고르는 공유 창으로 이어집니다. [건강 코칭 기획서](docs/HEALTH_COACH_PLAN.md) / [수정 전후 사용자 시나리오](docs/HEALTH_COACH_EVALUATION.md)

## 앱에서 할 수 있는 일

| 기능 | 사용 흐름 |
| --- | --- |
| 워치 일상 코칭 (Android) | 워치를 평소처럼 착용하고 측정 시각과 출처를 확인합니다. 질문을 보내거나, 동의한 경우 코치가 목표에 맞는 한 가지 행동을 먼저 제안합니다. |
| 마음 일기 | 날짜를 고르고 말하거나 글을 씁니다. 전사와 AI 초안을 직접 수정한 뒤 기기에 저장하며 다시 열어 편집하거나 삭제할 수 있습니다. |
| 주간 회고와 7일 습관 실험 | 실제 기록이 있는 날 수, 걸음·수면·컨디션과 활동 태그를 함께 봅니다. 작은 습관을 정해 실천한 날을 표시하고 다음 7일로 이어갈 수 있습니다. |
| AI 음성 코치 | 3분 동안 ‘그냥 들어줘’ 또는 ‘같이 정리해줘’로 대화합니다. 음성과 글을 번갈아 쓰고 자신의 발언만 일기로 옮길 수 있습니다. |
| 전문가 상담 | 제휴 상담사의 자격과 시간을 보고 선택한 메모를 확인한 뒤 예약합니다. 예약 취소와 제휴 통화방 재입장을 지원합니다. 데모에는 연습용 일정이 표시됩니다. |

Android는 Samsung Health, iPhone은 HealthKit에서 걸음과 수면을 읽습니다. 같은 사용자·관찰 날짜의 설문은 다른 대화에서 한 줄로 안내하고 이미 남긴 답을 참고합니다. ‘설문 다시 보기’로 답을 확인하고 수정할 수 있습니다. 측정된 0과 미기록은 각각 표시합니다.

일기와 습관은 기기에 저장됩니다. AI 기능을 선택하고 동의하면 해당 글을 코치 서버와 설정한 모델에 보냅니다. 일기 초안·음성 대화 경로는 서버에 대화 이력을 저장하지 않으며 외부 모델의 보관 정책은 해당 공급자를 따릅니다. 휴대폰 첫 화면의 일상 대화는 최근 대화를 기기에서 읽어 보내고 서버에 대화로 저장하지 않습니다. 설문·기록 종합 분석·뉴스나 날씨 같은 조회 도구를 쓰는 대화는 Firebase에 저장합니다. 워치 측정값은 먼저 페어링한 폰으로 갑니다. 일상 코칭 화면에서 보낸 질문과 자동 제안은 서버에 대화로 저장하지 않는 인증된 경로를 사용합니다.

[상용 배포와 Firebase 운영](docs/COMMERCIAL.md) · [Google ADK 측정과 모델 교체](docs/ADK.md) · [제품 비교와 출시 순서](docs/PRODUCT.md)

## Android 화면

기록 화면의 마음 메뉴에서 일기, 회고, 음성 코치와 상담 예약을 열 수 있습니다. Android 채팅에서는 분석에 사용할 날짜와 기록 첨부 여부를 선택할 수 있습니다.

아래는 실제 Android 에뮬레이터에서 캡처한 화면이며, 수치와 대화는 **합성 데모 데이터**입니다. 실기기 센서나 Gemini 응답의 검증 자료가 아닙니다.

### 기록과 코치

<img src="docs/screenshots/dashboard-demo.png" width="280" alt="날짜 선택과 걸음·수면 기록을 표시하는 데모 대시보드" />
<img src="docs/screenshots/coach-demo.png" width="280" alt="데모 서버의 응답을 표시하는 코치 대화 화면" />

### 개인정보와 컨디션 체크인

<img src="docs/screenshots/privacy-demo.png" width="280" alt="데이터 출처와 외부 전송 범위를 설명하는 설정 화면" />
<img src="docs/screenshots/checkin-demo.png" width="280" alt="앱 재실행 후에도 유지된 날짜별 컨디션 체크인" />

### 다크 모드와 작은 화면

<img src="docs/screenshots/dashboard-dark-demo.png" width="280" alt="다크 모드 기록 화면" />
<img src="docs/screenshots/compact-dark-demo.png" width="220" alt="320dp 폭과 글자 130% 상태의 기록 화면" />

[검증 기록과 한계](docs/VALIDATION.md)에는 페르소나별 확인 범위와 테스트 결과를 정리했습니다.

## 빠른 실행: 데모

Python 3.15.2, JDK 21, Android SDK 37.2 / Build Tools 37.0.0이 필요합니다. Android 에뮬레이터는 API 30 이상을 사용합니다.

저장소 루트에서:

```bash
python3.15 -m venv .venv
source .venv/bin/activate
pip install -r backend-python/requirements.txt
cd backend-python
WELLNESS_MODE=demo uvicorn server:app --host 127.0.0.1 --port 8000
```

다른 터미널에서:

```bash
cd android-app
bash ./gradlew -PwellnessDemo=true :app:assembleDebug :app:installDebug
```

에뮬레이터 앱의 서버 주소는 `http://10.0.2.2:8000/`입니다. 데모 서버는 외부에 공개하지 않습니다. 물리 기기에서 USB로 시험할 때는 `adb reverse tcp:8000 tcp:8000`을 실행하고 `-PwellnessApiUrl=http://127.0.0.1:8000/`를 추가합니다. 주소 끝의 `/`가 필요합니다.

데모 앱의 **시나리오** 메뉴에서 일반 기록, 신규 사용자, 0걸음, 수면 미기록을 바꿀 수 있습니다. 데모 앱은 Firebase를 초기화하거나 건강 기록을 업로드하지 않습니다. 서버의 `/health` 응답에서 `mode: demo`를 확인할 수 있습니다.

## iPhone에서 실행

Mac에서 `ios-app/WellnessCoach.xcodeproj`를 열고 `WellnessCoach` 스킴과 iOS 16 이상 iPhone 시뮬레이터를 선택해 실행합니다. Debug는 합성 데이터와 `http://127.0.0.1:8000/`에 연결됩니다. 일기 저장과 회고는 서버 없이 쓸 수 있습니다.

Actions 실행의 Artifacts에서 `WellnessCoach-iPhone-Simulator`를 받으면 Mac에서 데모 빌드를 바로 사용할 수 있습니다. 내려받은 압축과 그 안의 ZIP을 풀고, Xcode에서 실행한 iPhone 시뮬레이터 위로 `WellnessCoach.app`을 끌어 놓습니다.

실기기용은 Xcode의 Signing & Capabilities에서 본인의 Team과 HealthKit을 설정합니다. Android와 iPhone은 `wellnesscoach-agentic-ai`에 등록돼 있습니다. iPhone은 `com.wellnesscoach.mobile`에 발급된 공개 Firebase 앱 키를 사용합니다. 다른 Firebase 환경을 사용할 때는 `FIREBASE_API_KEY`를 빌드 설정으로 지정할 수 있습니다. 운영 빌드에는 `WELLNESS_DEMO=NO`와 배포한 서버의 HTTPS 주소 `WELLNESS_API_URL`을 지정합니다. 건강 앱 읽기, 마이크, 음성 인식 권한을 기능별로 요청합니다. 한국어 기기 내 인식이 없는 환경에서는 글로 입력할 수 있습니다. Android의 기기 내 음성 인식은 API 31 이상에서 지원 여부를 확인합니다.

## 실제 서비스 연결

1. Firebase 프로젝트에서 Anonymous Authentication과 Firestore를 활성화하고, 본인의 `android-app/app/google-services.json`을 설정합니다. 저장소의 기존 설정을 운영 계정으로 간주하지 않습니다. 앱에서 계정과 기록을 삭제할 수 있습니다. 익명 계정의 기기 간 복구에는 영구 로그인 연결이 필요합니다.
2. 서버에 `GOOGLE_APPLICATION_CREDENTIALS`로 서비스 계정 파일의 **절대 경로**를 전달하거나 Application Default Credentials를 설정합니다. 계정 키를 저장소에 커밋하지 않습니다.
3. 기본 Gemini 모델에는 `GOOGLE_API_KEY`와 `GEMINI_MODEL`을 설정합니다. 기본 모델은 `gemini-3.8-flash`이며 실제 계정에서의 모델 접근 가능 여부와 비용은 확인되지 않았습니다. 기존 `GOOGLE_AI_API_KEY`도 호환합니다.
4. `WELLNESS_MODE=live uvicorn server:app --host 127.0.0.1 --port 8000`으로 실행하고 HTTPS 프록시를 연결합니다. 초기화가 실패하면 `/health`와 `/chat`은 503을 반환합니다.
5. 앱은 다음과 같이 **실제 HTTPS 주소**를 지정해 빌드합니다.

```bash
cd android-app
bash ./gradlew -PwellnessApiUrl=https://YOUR_SERVER/ :app:assembleDebug
```

6. Samsung Health 앱 및 SDK 개발 모드/파트너 등록 조건을 준비하고 앱에서 읽기 권한을 연결합니다. 앱의 **연결과 개인정보**에서 외부 전송에 동의한 뒤 코치를 사용합니다. 기존 사용자의 동의·권한은 자동으로 부여되지 않습니다.

서버는 Firebase ID 토큰 철회 여부와 UID를 검사합니다. 모바일 앱은 서버 API를 통해서만 Firestore 데이터에 접근합니다. 운영 프로젝트에 적용할 규칙, 보관 기간, 계정 삭제와 배포 절차는 운영 문서에 정리했습니다. [상용 배포와 Firebase 운영](docs/COMMERCIAL.md)

## 제휴 상담 일정 연결

서버에 자격과 일정을 확인한 상담사의 비공개 JSON 경로를 `WELLNESS_PARTNERS_FILE`로 지정합니다. 운영 기본 저장소는 Firestore입니다. 데모는 임시 SQLite를 사용하며 기존 `WELLNESS_BOOKING_DB` 설정은 유지됩니다. 이전 예약을 옮기는 방법은 운영 문서에 있습니다. 설정 전에는 예약 가능 일정이 비어 있습니다.

```json
[{
  "id": "partner-a", "name": "상담사 표시 이름", "qualification": "확인한 자격",
  "rosterToken": "REPLACE_WITH_RANDOM_PRIVATE_TOKEN",
  "slots": [{"id": "session-1", "start": "2027-01-10T15:00:00+09:00", "joinUrl": "https://example.org/private-session"}]
}]
```

회차마다 고유한 통화방과 일정 ID를 사용합니다. 상담사는 자신의 토큰을 Bearer 헤더에 담아 `GET /partners/{id}/agenda`에서 예약 시간과 사용자가 확정한 메모를 봅니다. 예약 당사자는 시작 10분 전부터 종료 기준인 시작 1시간 후까지 통화방 링크를 받을 수 있습니다. 연습 예약의 입장 버튼은 연습임을 안내합니다.

## 실연동 검증 준비 체크리스트

운영 계정·기기에서 실연동을 확인하는 순서입니다. 아래 설정을 준비해도 실제 계정·기기의 호환성과 응답 성공은 실호출로 확인해야 합니다. 실기기 코칭에는 이 프로젝트의 HTTPS 서버를 지정해 `wellnessDemo=false`로 빌드한 폰과 워치 APK 한 쌍을 사용합니다.

### 1. Google Gemini

- Google 계정과 Google AI Studio에서 사용할 프로젝트, 해당 프로젝트의 Gemini API 키를 준비합니다. 서버의 `GOOGLE_API_KEY`로 설정합니다. Firebase 앱 설정의 API 키와는 용도가 다릅니다.
- `GEMINI_MODEL`에는 그 계정에서 실제 호출 가능한 모델 ID를 지정합니다. 코드의 기본값은 접근 권한을 보장하지 않습니다. 프로젝트의 할당량, 무료/유료 사용 조건, 필요한 결제 설정과 예산 알림을 확인합니다.
- 키는 서버 환경 변수 또는 로컬 `backend-python/multi_tool_agent/.env`에 저장합니다. Android APK, README, 채팅에 키 값을 넣지 않습니다. 현재 고정된 SDK 버전과 발급받은 키·모델의 호환성은 실제 호출로 검증합니다.

근거: [Gemini 키 생성·관리](https://aistudio.google.com/docs/api-key), [모델 지원 일정](https://aistudio.google.com/docs/deprecations).

### 2. Firebase / Google Cloud

- 테스트용 Firebase 프로젝트를 준비하고 Android 앱을 패키지명 **`com.samsung.health.mysteps`**로 등록합니다. 다운로드한 `google-services.json`을 `android-app/app/`에 배치합니다. 기존 저장소의 파일을 본인의 계정 설정으로 간주하지 않습니다.
- Authentication의 로그인 제공업체에서 **Anonymous(익명)**를 활성화합니다. 현재 앱은 Google 로그인 버튼 대신 익명 로그인을 사용합니다.
- Cloud Firestore의 기본 `(default)` 데이터베이스를 만들고 지역과 사용량을 설정합니다. 앱과 서버가 같은 Firebase 프로젝트를 사용하도록 맞춥니다.
- 서버에서는 해당 프로젝트의 Firestore 읽기·쓰기 권한을 가진 전용 서비스 계정 또는 ADC를 준비합니다. 서비스 계정 JSON은 저장소 밖에 두고 `GOOGLE_APPLICATION_CREDENTIALS`로 절대 경로를 지정합니다. 이 파일은 Android용 `google-services.json`과 다릅니다.
- 이 저장소의 서버 전용 Firestore 규칙과 TTL 정책을 검토·배포합니다. 서버 Admin SDK는 별도의 IAM 권한으로 접근하므로 클라이언트 규칙만으로 서버 접근이 제한되지는 않습니다.
- 저장소에 이미 추적 중인 `google-services.json`을 개인 설정으로 교체하면 Git diff에 나타납니다. 설정 파일의 값은 채팅에 붙이지 않고, 커밋 대상에서도 별도로 검토합니다. 서비스 계정 개인 키는 커밋하지 않습니다.

**App Check 주의점:** 현재 실제 모드 앱은 Play Integrity 제공자를 초기화하지만, 디버그 제공자 전환과 FastAPI의 App Check 토큰 검증은 구현하지 않았습니다. Firebase ID 토큰 인증과 App Check는 별개입니다. 개발용으로 직접 설치한 APK가 Play Integrity 검증을 통과한다고 가정하면 안 됩니다. 테스트 프로젝트에서 제품별 enforcement 상태를 먼저 확인하고, 개발 검증은 디버그 제공자 구현·테스트 토큰 등록 후 진행하거나 enforcement를 적용하지 않은 테스트 환경을 사용합니다. 운영 enforcement는 Play Integrity 등록, 서명 SHA-256 및 배포 방식에 맞는 verdict 설정을 확인한 다음 적용합니다.

근거: [익명 인증](https://firebase.google.com/docs/auth/android/anonymous-auth), [서버 Admin SDK 설정](https://firebase.google.com/docs/admin/setup), [Firestore 서버 보안](https://firebase.google.com/docs/firestore/security/rules-conditions#authentication), [Play Integrity 설정](https://firebase.google.com/docs/app-check/android/play-integrity-provider), [개발용 App Check](https://firebase.google.com/docs/app-check/android/debug-provider).

### 3. Android 휴대전화와 Samsung Health

- **이 앱의 최소 조건은 Android 11(API 30)**인 실제 휴대전화입니다. Galaxy 휴대전화와 Galaxy Watch 조합은 초기 검증 구성을 단순하게 만들지만, Data SDK 자체가 삼성 휴대전화만을 요구하는 것은 아닙니다.
- Samsung Health를 설치·업데이트하고, 걸음 기록과 워치에서 동기화된 수면 기록이 Samsung Health 앱 자체에 보이는지 먼저 확인합니다. 수면 검증에는 최소 한 번의 실제 수면 기록을 준비합니다.
- 현재 공식 Data SDK 안내는 Samsung Health **6.30.2 이상**, 에뮬레이터 미지원입니다. 저장소에 포함된 Data SDK는 **1.0.0**, 공식 안내의 다운로드 버전은 **1.1.0**으로 차이가 있으므로 현재 기기와의 호환성 또는 SDK 업데이트 필요성은 실기기에서 확인합니다.
- 삼성 연동은 일반 REST API 키가 아니라 앱 **패키지명·서명 SHA-256·허용 데이터 범위**를 맞추는 방식입니다. 개발·디버그 검증은 Samsung Health의 Data SDK 읽기 개발 모드를 사용하고, 일반 사용자 배포에는 파트너 등록 조건을 확인해야 합니다. 개발 모드는 일반 사용자용 설정이 아닙니다.
- 앱에서 Samsung Health 권한을 연결하고 **걸음, 걸음 목표, 수면** 읽기를 허용합니다. Android USB 디버깅과 Samsung Health SDK 개발 모드는 서로 다른 설정입니다.

근거: [Data SDK 지원 조건](https://developer.samsung.com/health/data/overview.html), [Data SDK 개발자 모드](https://developer.samsung.com/health/data/guide/developer-mode.html).

### 4. Galaxy Watch 일상 코칭 연결

1. Galaxy Wearable로 Android 폰과 Galaxy Watch를 페어링하고, 아래 빌드 명령으로 만든 폰·워치 APK를 각 기기에 설치합니다. Wear OS Data Layer가 양쪽에서 같은 앱을 찾도록 두 APK의 패키지명은 `com.samsung.health.mysteps`이고 같은 키로 서명합니다.
2. 폰의 첫 화면은 **대화**입니다. **기록 연결**에서 삼성 헬스를 연결하거나 **기록 → 내 건강 가이드 → 건강 가이드 사용**을 켭니다. 워치 없이도 폰에서 공유한 건강 기록을 쓸 수 있습니다. 워치를 연결하려면 폰에서 **워치 기록 받기**, 워치의 **웰시코기 → 일상 연동 시작**을 선택합니다.
3. 메인에서 **삼성 헬스 연결**을 열고 걸음과 수면 중 원하는 항목을 허용합니다. 삼성 헬스 설정에서 헬스 커넥트에 해당 기록을 쓸 수 있는지도 확인합니다. 코칭에 식사, 수분, 운동 등 다른 항목을 쓰려면 **내 건강 가이드 → 헬스 커넥트로 삼성 헬스 연결**에서 고릅니다. **삼성 헬스에 직접 연결**로 읽을 수 있는 항목은 기기와 파트너 권한에 따라 다릅니다.
4. **요즘 챙기고 싶은 것**에 목표를 적고 **코치가 먼저 제안하기**를 켭니다. **내가 남긴 컨디션과 활동 함께 보기**를 선택하면 오늘의 컨디션과 활동 태그도 참고합니다. 일기 본문은 자동 전송하지 않습니다. 새 수면, 운동, 식사, 수분, 직접 남긴 컨디션이나 워치 활동이 들어오면 AI가 목표와 지난 제안에 대한 응답을 함께 봅니다. 설정한 시간 안에서 최소 4시간 간격, 하루 최대 두 번 판단합니다. 필요하면 보류합니다.
5. **대화와 통화에 연결한 기록 사용**을 켜면 매번 다시 첨부할 필요가 없습니다. **통화**를 누르면 기기에서 한국어를 글로 바꿔 보낸 뒤 답변을 읽고 다시 듣습니다. **종료**를 누르거나 “통화 종료”라고 말하면 끝납니다.
6. 최근 제안에서 **해봤어요** 또는 **이번엔 건너뛸게요**를 선택합니다. **30분 뒤 알림**을 누르면 그때도 유효한 제안을 한 번 더 알려줍니다. “오늘은 제안 그만”이라고 하면 자정까지 쉽니다. **주변 병원 찾기**는 메인과 채팅에서 열 수 있습니다. 현재 위치나 직접 입력한 동네와 진료과로 Google 지도에서 찾습니다. 지도에 건강 기록을 보내지 않습니다.
5. Health Connect의 기록을 앱이 닫힌 동안에도 코칭에 사용하려면 지원되는 폰에서 **백그라운드 읽기 권한 선택**을 허용합니다. 기록 점검은 Android에 30분 간격으로 요청하며 실제 실행 시각은 시스템과 연결 상태에 따릅니다. 잠금 화면에는 제안 도착만 알립니다.

| 경로 | 코치가 볼 수 있는 항목 | 시각의 의미 |
| --- | --- | --- |
| 워치 센서 → 폰 | 심박수, 연동 시작 후 걸음, 지원되는 삼성 센서 상세 화면에서 수동으로 측정한 산소포화도 | 새 값은 연결 중 최대 약 5초 간격으로 묶어 전송을 시도합니다. 심박·산소포화도는 45초가 지나면 지난 측정으로 표시합니다. |
| 워치 Health Services → 폰 | 지원되는 일일 걸음·거리·소모 열량·오른 층·누적 상승 고도 및 심박 샘플 | 워치가 제공한 시각을 유지합니다. 일일 활동 합계는 일괄 갱신될 수 있습니다. |
| 폰 Samsung Health Data SDK | 활동량, 최근 수면·수면 점수·운동, 심박·산소포화도, 피부 온도·체온, 체중·체지방률·골격근량, 식사·물, 에너지 점수, 혈압·혈당 | 실제로 기록되고 허용된 값만 표시합니다. 일일 합계에는 조회 시각, 개별 기록에는 기록 시각을 붙입니다. |
| 폰 Health Connect | 삼성 헬스가 공유한 걸음·거리·활동 열량·수면·운동·심박·산소포화도·체중·체지방·물·식사. 안정 시 심박·심박변이도(RMSSD)·호흡수도 해당 항목이 공유되면 읽습니다. | 최근 24시간과 오늘 누계를 읽으며, 원본 앱을 삼성 헬스로 제한합니다. 수면 단계가 없는 경우 수면 구간으로 표시합니다. |

평소에는 가까운 폰과 연결합니다. 폰 없이 외출할 때 워치에서 **폰이 멀 때도 Wi-Fi나 LTE로 연결**을 켜면 연결 가능한 페어링 폰으로 Google의 암호화된 중계를 사용할 수 있습니다. 두 기기가 오프라인이면 현재 측정값과 누계를 워치에 유지하고 연결이 돌아오면 최신 상태를 보냅니다. 운동 시작은 필요하지 않습니다. 폰의 **워치 기록 받기**를 끄면 저장한 워치 측정값을 지웁니다. **건강 가이드 사용**을 끄면 저장한 목표, 제안과 응답도 지웁니다.

일반 사용자용 Samsung Health Data SDK와 워치의 선택형 삼성 센서 상세 측정은 패키지·서명 및 삼성 파트너 범위가 적용됩니다. 표준 워치 센서, Wear OS Data Layer와 Health Connect로 공유된 기록은 각각 기기의 지원과 이용자 권한으로 동작합니다. [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview) · [Health Services의 기기별 데이터 지원](https://developer.android.com/health-and-fitness/health-services/compatibility) · [삼성 헬스와 Health Connect 동기화](https://developer.samsung.com/health/health-connect-faq.html) · [삼성 센서 SDK 조건](https://developer.samsung.com/health/sensor/overview.html)

### 5. 개발 PC, 서명과 서버 연결

- Python 3.15.2, JDK 21, Android SDK 37.2 / Build Tools 37.0.0, ADB, USB 케이블, 워치 무선 디버깅이 가능한 네트워크를 준비합니다.
- 두 앱의 실제 설치 APK에 사용한 서명 SHA-256을 확인합니다. 다른 PC나 CI에서 만든 디버그 APK는 다른 디버그 서명을 사용할 수 있습니다. 파트너 등록과 App Check에는 실제 사용하는 서명이 필요합니다.

```bash
cd android-app
bash ./gradlew -PwellnessDemo=true :app:signingReport :wear:signingReport
```

- 휴대전화에서 접근 가능한 **유효한 HTTPS 서버 주소**를 준비합니다. 로컬 개발 서버에는 신뢰할 수 있는 HTTPS 프록시/터널을 연결할 수 있습니다. `10.0.2.2`는 에뮬레이터용 주소입니다. 위의 `adb reverse` HTTP 예시는 데모 전용이며 실제 모드는 HTTPS를 요구합니다.
- 서버 환경 변수는 다음 이름으로 준비합니다. 실제 값은 로컬 환경에만 넣습니다.

```dotenv
GOOGLE_API_KEY=YOUR_GEMINI_API_KEY
GEMINI_MODEL=MODEL_ID_AVAILABLE_TO_YOUR_ACCOUNT
GOOGLE_APPLICATION_CREDENTIALS=/absolute/private/path/firebase-service-account.json
```

`backend-python/`에서 `WELLNESS_MODE=live uvicorn server:app --host 127.0.0.1 --port 8000`으로 실행하고, 해당 포트를 HTTPS 주소에 연결합니다. `WELLNESS_MODE`는 이 실행 명령에서 지정합니다.

```bash
cd android-app
bash ./gradlew -PwellnessDemo=false -PwellnessApiUrl=https://YOUR_SERVER/ :app:assembleDebug :wear:assembleDebug
# 연결한 휴대전화와 워치의 식별자는 adb devices로 확인합니다.
adb -s PHONE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s WATCH_SERIAL install -r wear/build/outputs/apk/debug/wear-debug.apk
```

### 6. 검증 순서와 성공 기준

1. **서버 준비:** `/health`가 200과 `mode: live`를 반환하는지 확인합니다. 이는 초기화 확인이며 Gemini 응답이나 Firestore 권한 검증을 대신하지 않습니다.
2. **Firebase 인증·저장:** 휴대전화의 설정에서 기록 전송에 동의하고 일반 메시지를 보냅니다. 익명 UID가 생성되고, 실제 코치 응답과 `users/{uid}/sessions/{sessionId}/conversation_history` 저장을 함께 확인합니다. 인증 누락은 401, 다른 UID 요청은 403인지 확인합니다.
3. **Samsung Health 읽기:** 날짜를 바꿔 걸음·수면을 Samsung Health 원본과 비교합니다. 실제 0걸음과 기록 누락을 구분하고, 수면 구간은 선택일 전날 정오~당일 정오라는 앱 기준을 적용합니다.
4. **건강 기록 기반 코칭:** 선택 날짜의 기록으로 분석을 요청하고 응답에 다른 날짜나 샘플 데이터가 섞이지 않는지 확인합니다. 실제 건강 수치는 명시적으로 동의한 테스트 계정에서만 전송합니다.
5. **워치에서 코치까지.** 시각을 기록하며 심박·걸음이 폰에 나타나는지 보고, 화면을 끄거나 워치를 벗기고 기다린 뒤 지난 값이 현재 심박으로 표시되지 않는지 확인합니다. 재연결, 동기화된 수면, 선택한 항목만 공유, 조용한 시간·일시정지와 실제 알림도 확인합니다.
6. **복구와 계정 분리:** 서버 연결 끊김/재시도, 권한 철회, 앱 재시작, 별도 테스트 계정·기기의 UID 분리를 확인합니다. 익명 계정은 앱 데이터 삭제 후 복구를 보장하지 않습니다.

준비 완료 여부를 공유할 때는 **Firebase 프로젝트 ID, 선택 모델 ID, HTTPS 주소, 휴대전화 Android/Samsung Health 버전, 워치 모델·Wear OS·Health Sensor Service 버전, 파트너 승인/개발 모드 상태**만으로 시작할 수 있습니다. API 키·서비스 계정 개인 키·인증 토큰·실제 건강 기록을 채팅에 붙일 필요는 없습니다.

## 선택적 외부 도구

다음 환경 변수는 선택 사항입니다. `backend-python/multi_tool_agent/.env`에서 로드하거나 프로세스 환경에 전달할 수 있습니다.

```dotenv
GOOGLE_API_KEY=YOUR_KEY
GEMINI_MODEL=gemini-3.8-flash
YOUTUBE_API_KEY=YOUR_KEY
NAVER_DEV_CLIENT_ID=YOUR_ID
NAVER_DEV_CLIENT_SECRET=YOUR_SECRET
OPENWEATHER_API_KEY=YOUR_KEY
GEMINI_CACHE_NAME=YOUR_CACHE_RESOURCE_NAME
```

캘린더 함수는 과거 실험 코드로만 남아 있고 현재 에이전트에서는 호출할 수 없습니다. 재연결하려면 사용자별 OAuth, 사용자 확인, 일정 중복 방지가 필요합니다. `create_cache.py` 역시 과거 지식 캐시 생성 스크립트로, 별도의 자료·자격 증명이 필요하며 빠른 실행에는 사용하지 않습니다.

## 검증

```bash
# backend-python 디렉터리에서
../.venv/bin/python -m unittest discover -s tests -v

# android-app 디렉터리에서
bash ./gradlew -PwellnessDemo=true :app:testDebugUnitTest :app:assembleDebug :wear:assembleDebug

# Android 에뮬레이터가 실행 중일 때
bash ./gradlew -PwellnessDemo=true :app:connectedDebugAndroidTest
```

[검증 기록과 한계](docs/VALIDATION.md)에 페르소나별 검증, 수정 내용과 실기기 확인이 필요한 항목을 구분합니다. GitHub Actions는 Python과 모델 어댑터 테스트, Android·Wear 빌드와 JVM 테스트, macOS의 iPhone 시뮬레이터 빌드와 화면 테스트를 실행합니다.

## 구조

```text
android-app/app/       Compose 화면, Health SDK 조회, 인증, 코치 API
android-app/wear/      일상 착용 센서·Health Services와 폰 전송
android-app/wear-link/ 폰·워치 공통 측정값/시각·전송 규약
backend-python/       FastAPI, ADK, Firestore, 읽기 도구
ios-app/              SwiftUI, HealthKit, 음성 인식, 인증, 기기 저장
mobile-ui/            Android와 iPhone에 번들로 탑재하는 일기·회고·상담 화면
backend-python/tests/ 페르소나 및 API 회귀 테스트
docs/                 검증 근거와 실제 에뮬레이터 화면
```

## UI와 API 방향의 근거

이번 화면은 [Material 3](https://m3.material.io/)와 [Google Open Health Stack 디자인 지침](https://developers.google.com/open-health-stack/design)의 데이터 입력·연결 상태 구분을 참고해 정리했습니다. [Health Connect](https://developer.android.com/health-and-fitness/health-connect)는 여러 Android 건강 앱을 연결하는 후속 확장 후보이며, 이번 변경에는 통합하지 않았습니다. [Gemini 모델 지원 일정](https://aistudio.google.com/docs/deprecations)은 운영 시 다시 확인해야 합니다.

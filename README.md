# WellnessCoach

Android에서 하루 걸음·수면 기록을 돌아보고, 대화를 통해 작은 생활 습관을 정하는 웰니스 코치입니다. Kotlin / Jetpack Compose 앱, Python / FastAPI 서버, 별도의 Wear OS 센서 예제로 구성됩니다.

## 현재 구현 범위

- **하루 기록**: Samsung Health의 걸음·목표·수면 조회, 선택 날짜 기준 표시, 로딩·권한·연결 실패 상태.
- **웰니스 코치**: Firebase 사용자 인증, 기록 전송 동의, Gemini/ADK 대화, 응답 대기·전송 실패·재시도.
- **컨디션 체크인**: 날짜별 자기 보고를 기기에 저장합니다. 코치나 외부 서비스로 전송하지 않습니다.
- **명시적 데모 모드**: 합성 기록 4개 시나리오와 정해진 코치 응답. Firebase·Gemini·Samsung Health 계정 없이 실행합니다. 실제 건강 분석이 아닙니다.
- **읽기 도구**: YouTube, Naver 뉴스/장소, OpenWeather, 설정된 지식 캐시. API 키가 있는 경우에만 사용 가능합니다.

심박수 수집, Wear OS→모바일 데이터 동기화, 위험 자동 감지, 알림, 캘린더 등록은 현재 완성된 앱 기능이 아닙니다. Wear 모듈은 독립 센서 예제입니다. 기존 공용 `user_1` 자동 업로드와 공용 Calendar OAuth 도구 연결은 제거했습니다.

## 실제 에뮬레이터 화면

아래 수치는 모두 합성 데모 기록입니다. [검증 기록](docs/VALIDATION.md)에서 다크 모드와 작은 화면도 확인할 수 있습니다.

<img src="docs/screenshots/dashboard-demo.png" width="280" alt="하루 기록 데모 화면" />
<img src="docs/screenshots/coach-demo.png" width="280" alt="코치 대화 데모 화면" />

## 빠른 실행: 데모

Python 3.12, JDK 17, Android SDK 36 / Build Tools 36.0.0이 필요합니다. Android 에뮬레이터는 API 30 이상을 사용합니다.

저장소 루트에서:

```bash
python3.12 -m venv .venv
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

## 실제 서비스 연결

1. Firebase 프로젝트에서 Anonymous Authentication과 Firestore를 활성화하고, 본인의 `android-app/app/google-services.json`을 설정합니다. 저장소의 기존 설정을 운영 계정으로 간주하지 않습니다. 익명 계정은 앱 데이터 삭제 후 복구할 수 없으므로 운영에는 계정 연결·탈퇴 절차가 추가로 필요합니다.
2. 서버에 `GOOGLE_APPLICATION_CREDENTIALS`로 서비스 계정 파일의 **절대 경로**를 전달하거나 Application Default Credentials를 설정합니다. 계정 키를 저장소에 커밋하지 않습니다.
3. `GOOGLE_API_KEY`와 `GEMINI_MODEL`을 설정합니다. 기본 모델은 `gemini-3.8-flash`이며 실제 계정에서의 모델 접근 가능 여부와 비용은 확인되지 않았습니다. 기존 `GOOGLE_AI_API_KEY`도 호환합니다.
4. `WELLNESS_MODE=live uvicorn server:app --host 127.0.0.1 --port 8000`으로 실행하고 HTTPS 프록시를 연결합니다. 초기화가 실패하면 `/health`와 `/chat`은 503을 반환합니다.
5. 앱은 다음과 같이 **실제 HTTPS 주소**를 지정해 빌드합니다.

```bash
cd android-app
bash ./gradlew -PwellnessApiUrl=https://YOUR_SERVER/ :app:assembleDebug
```

6. Samsung Health 앱 및 SDK 개발 모드/파트너 등록 조건을 준비하고 앱에서 읽기 권한을 연결합니다. 앱의 **연결과 개인정보**에서 외부 전송에 동의한 뒤 코치를 사용합니다. 기존 사용자의 동의·권한은 자동으로 부여되지 않습니다.

서버는 `Authorization: Bearer <Firebase ID token>`을 검증하고 토큰 UID와 요청 `userId`가 다르면 403을 반환합니다. 앱·서버는 같은 Firebase 프로젝트를 사용해야 합니다. Firestore 클라이언트 접근은 다음 규칙 예시를 자신의 프로젝트에서 검토·배포해야 합니다. 이 저장소 변경으로 원격 규칙이 배포되지는 않습니다.

```text
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{userId}/{document=**} {
      allow read, write: if request.auth != null && request.auth.uid == userId;
    }
  }
}
```

메시지와 분석 요청의 선택 날짜 걸음·수면 데이터는 코치 서버와 Gemini로 전달되며, 대화는 Firestore에 저장됩니다. 대화 이력은 사용자·세션별로 분리합니다. 전송 동의를 꺼도 기존 서버 기록은 삭제되지 않습니다. **운영 전 보관 기간, 삭제·탈퇴, 계정 복구, 레이트 제한과 접근 통제를 확정해야 합니다.** 자동 백그라운드 업로드는 비활성화했으며 기존 예약 작업도 취소합니다.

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

[검증 기록과 한계](docs/VALIDATION.md)에 페르소나별 검증, 수정 내용과 실기기 확인이 필요한 항목을 구분합니다. GitHub Actions는 Python 테스트와 Android·Wear 빌드 및 JVM 테스트를 실행합니다.

## 구조

```text
android-app/app/       Compose 화면, Health SDK 조회, 인증, 코치 API
android-app/wear/      Samsung Health Sensor SDK 센서 예제
backend-python/       FastAPI, ADK, Firestore, 읽기 도구
backend-python/tests/ 페르소나 및 API 회귀 테스트
docs/                 검증 근거와 실제 에뮬레이터 화면
```

## UI와 API 방향의 근거

이번 화면은 [Material 3](https://m3.material.io/)와 [Google Open Health Stack 디자인 지침](https://developers.google.com/open-health-stack/design)의 데이터 입력·연결 상태 구분을 참고해 정리했습니다. [Health Connect](https://developer.android.com/health-and-fitness/health-connect)는 여러 Android 건강 앱을 연결하는 후속 확장 후보이며, 이번 변경에는 통합하지 않았습니다. [Gemini 모델 지원 일정](https://aistudio.google.com/docs/deprecations)은 운영 시 다시 확인해야 합니다.

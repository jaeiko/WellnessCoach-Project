# 상용 iPhone 앱의 저장소와 운영 구성

한국어 웰니스 앱의 첫 상용 버전은 Firebase Auth와 Cloud Firestore를 사용한다. 걸음·수면의 원본은 HealthKit 또는 Samsung Health에 두고, 편집한 일기·컨디션·습관은 기기에 보관한다. 서버에는 사용자가 보낸 대화와 설문, 직접 확정한 예약과 상담 메모를 저장한다.

## Firestore를 선택한 이유

주요 조회는 한 사용자의 대화 이력, 날짜별 설문, 특정 상담 시간의 예약 상태다. 한 시간대의 소유권을 Firestore 문서 하나로 표현하면 여러 서버가 동시에 요청을 받아도 트랜잭션으로 한 건만 확정할 수 있다. 같은 사용자의 재시도는 기존 예약을 유지한다. 가입과 동시에 별도 DB 계정이나 상시 DB 서버를 관리할 필요도 없다. 비용은 문서 읽기·쓰기·삭제와 저장량에 따라 변하므로 파트너 일정 수와 회고 조회량으로 추산한다. [Firestore 트랜잭션](https://firebase.google.com/docs/firestore/manage-data/transactions) · [요금 구조](https://firebase.google.com/docs/firestore/pricing)

정산·환불·다기관 계약처럼 여러 테이블을 조인하거나 원장 대사를 자주 해야 한다면 그 영역은 PostgreSQL이 더 알맞다. 그 시점에도 사용자 인증과 원장을 별도로 운영할 수 있다. 국내 이용자가 중심이라면 새 Firestore DB를 만들 때 서울 리전 가용성과 서버와의 거리를 확인한다. DB 위치는 생성 후 변경할 수 없고, AI 공급자의 처리 지역과 보관 조건은 별도로 결정된다. [Firestore 위치](https://firebase.google.com/docs/firestore/locations)

### 사용자가 늘어날 때

현재 일반 대화는 사용자·대화방별 최근 10건을 가져온다. 반면 예약 목록은 제휴 일정 파일을 전부 읽고 유효한 시간대마다 예약 문서를 조회한다. 상담사와 일정이 늘면 날짜·상담사별 조회와 커서 페이지네이션을 먼저 적용한다. 특정 인기 시간대를 예약하는 요청은 계속 한 문서에서 경쟁하므로 실제 리전에서 충돌·지연을 별도로 측정한다. 전체 사용자를 주기적으로 읽는 방식은 안부 알림 한 건을 위해서도 읽기 요금이 늘어난다. 알림을 켠 사용자 중 다음 발송 시각이 된 대상만 처리하고, 사용자·날짜별 발송 키로 중복을 막는 방식을 권한다. [Firestore 확장 설계](https://firebase.google.com/docs/firestore/understand-reads-writes-scale) · [쿼리·인덱스 권장사항](https://firebase.google.com/docs/firestore/best-practices)

예를 들어 일 활성 사용자 10만 명이 하루 문서 20건을 읽고 3건을 쓰면 30일에 읽기 6,000만 건, 쓰기 900만 건이다. 이는 사용량 가정이다. 실제 월 비용에는 리전·에디션별 문서 또는 읽기 단위 요금, 인덱스 조회, TTL 삭제, 저장·전송·백업, 인증 방식과 Identity Platform 사용 여부, 별도의 AI 추론비가 반영된다. 출시 전 실서비스와 같은 리전의 테스트 프로젝트에서 사용자당 읽기·쓰기, 예약 충돌률, 95백분위 응답 시간, AI 요청당 비용을 측정한다. [Firestore 요금](https://firebase.google.com/docs/firestore/pricing) · [인증 방식과 요금](https://firebase.google.com/docs/auth/) · [인증 할당량](https://firebase.google.com/docs/auth/limits)

## 실행 환경

서버·CI·Docker의 Python은 3.15.2, 에이전트 프레임워크는 Google ADK 2.16.0이다. Firebase Admin Python은 7.8.0으로 업데이트했다. 해당 SDK가 요구하는 HTTPX 0.28.1과 검증한 전이 의존성 버전을 함께 고정했다. [Python 3.15.2](https://www.python.org/downloads/release/python-3152/) · [Firebase Admin 7.8.0](https://pypi.org/project/firebase-admin/7.8.0/) · [ADK 2.16.0](https://github.com/google/adk-python/releases/tag/v2.16.0)

Android는 Gradle 9.9.3, Android Gradle Plugin 9.5.3, JDK 21, Firebase BoM 35.2.0을 사용한다. Kotlin 2.5.0에서 Hilt 2.61의 메타데이터 처리 오류를 재현해 Kotlin 2.4.21을 사용했다. Samsung Health Data와 Sensor SDK는 저장소에 포함된 1.0.0과 1.4.0을 사용한다. 새 바이너리 1.1.0과 1.4.1은 각각의 배포 약관과 실제 기기 호환성을 확인한 뒤 교체할 수 있다. [Samsung Data SDK](https://developer.samsung.com/health/data/overview.html) · [Samsung Sensor SDK](https://developer.samsung.com/health/sensor/overview.html)

## 데이터별 저장 위치

| 데이터 | 저장과 접근 |
| --- | --- |
| 원음·일기·컨디션·습관 | 기기 내 전사와 기기 저장. AI 초안을 요청하면 사용자가 선택한 글을 전달한다. |
| 일기 초안·3분 음성 대화 | 서버의 메모리 세션에서 처리한다. 서버는 해당 경로의 대화 이력을 Firestore에 쓰지 않는다. 외부 AI의 보관 조건은 운영 계약을 따른다. |
| 일반 코치·설문 | 서버가 Firebase ID 토큰의 UID와 요청 UID를 확인한다. 철회·삭제한 사용자와 다른 계정의 요청을 차단한다. Firestore 직접 클라이언트 접근은 규칙으로 차단한다. |
| 상담 예약 | 서버 전용 `wellnessBookings`에 예약자와 확인한 메모를 쓴다. 목록에 입장 링크를 노출하지 않고 소유자·입장 시간을 따로 검증한다. |
| Gemini 지식 캐시 | `GEMINI_CACHE_NAME`을 설정했을 때 기존 도구가 지정한 Gemini 캐시를 사용한다. 앱은 동의 전에 일반 모델의 처리 제공자와 캐시 사용 여부를 표시한다. 캐시에는 사용할 권리를 확보한 참고자료를 넣는다. |

신규 대화·분석 기록은 작성 후, 설문은 답변 갱신 후, 예약은 상담 시작 시각 후 각각 30일 시점의 `expiresAt`을 기록한다. 정상 운영하려면 함께 제공한 TTL 정책을 실제 DB에 배포해야 한다. Firestore의 만료 삭제는 비동기로 수행되며 일반적으로 만료 후 24시간 이내에 처리된다. 과거 버전의 만료 필드 없는 문서에는 자동 적용되지 않는다. 상담 기록이나 결제 증빙에 별도 보존 의무가 있는 사업자는 출시 전에 해당 데이터와 보존 근거를 구분한다. [Firestore TTL](https://firebase.google.com/docs/firestore/ttl)

## 서울 Cloud Run 배포

`wellnesscoach-agentic-ai`의 결제 계정이 연결되어 있으면 프로젝트에 배포 권한이 있는 Google Cloud Shell에서 저장소 루트의 다음 명령을 실행한다.

```bash
bash deploy/seoul.sh
```

기본 보안 비밀 이름은 `wellnesscoach-gemini`다. 이미 다른 이름으로 등록한 Gemini 서버 키를 쓰려면 `GEMINI_SECRET=등록된이름 bash deploy/seoul.sh`로 실행한다. 활성 버전이 없으면 Cloud Shell의 숨김 입력으로 최초 키를 받아 Secret Manager에 저장한다. 배포는 특정 버전을 고정해 사용한다. 최초 설정에는 서비스 활성화, 서비스 계정과 역할 생성, IAM 바인딩 권한이 필요하다.

서비스 이름은 `wellnesscoach-api`이고 리전은 Firestore와 같은 서울 `asia-northeast3`이다. HTTPS 입구를 공개하고 FastAPI가 사용자별 Firebase ID 토큰을 검증한다. 런타임 계정에는 Firestore 읽기·쓰기, Firebase 사용자 조회·삭제, 지정한 보안 비밀 읽기 권한을 부여한다. 이미지 빌드는 별도 계정으로 실행한다. 초기 설정은 요청 기반 과금, 최소 인스턴스 0개, 최대 2개다. 첫 요청은 컨테이너 시작을 기다릴 수 있으며, 모델과 데이터베이스 사용료 및 빌드·이미지 보관료는 따로 계산한다. [Cloud Run 요금](https://cloud.google.com/run/pricing)

배포가 끝나면 서비스 URL을 출력하고 `/health`, 미인증 요청 차단, 실제 익명 사용자의 설문 저장·다른 대화방 조회, 테스트 계정 삭제를 확인한다. 합성 답변을 처리할 때 설정된 모델을 호출한다. URL만 다시 검증하려면 `python3 deploy/verify_service.py https://서비스주소.run.app`을 실행한다.

## 서버 배포

1. 두 앱의 운영 프로젝트는 `wellnesscoach-agentic-ai`이며 Android 패키지는 `com.samsung.health.mysteps`, iOS 번들은 `com.wellnesscoach.mobile`이다. 운영자가 Firebase 콘솔에서 확인한 데이터베이스는 서울 `asia-northeast3`의 `(default)`이며 Standard 에디션, Firestore Native 모드다. 앱은 Firebase 익명 인증으로 시작한다. 유료 멤버십과 기기 간 복원이 필요할 때는 익명 UID에 영구 로그인 방식을 연결한다.
2. 서버 실행 계정에 필요한 Firestore 읽기·쓰기와 Firebase Auth 사용자 조회·삭제 권한을 부여한다. 관리형 환경에서는 실행 계정의 Application Default Credentials를 사용한다. 파일 방식 키를 쓸 때는 서버의 비공개 경로에 마운트한다.
3. 서비스 소유자의 개인정보 처리방침 URL을 `WELLNESS_PRIVACY_URL`에 설정한다. 앱의 데이터 처리 안내에서 열 수 있다. LiteLLM을 쓰면 `WELLNESS_AI_PROCESSOR`에 처리 업체의 표시 이름을 설정한다. Gemini와 선택형 지식 캐시 설정 방법은 모델 문서에 있다. 새 모바일 앱은 동의한 제공자가 바뀌면 서버가 기존 동의로 보낸 요청을 반려하고 새 안내를 확인하게 한다. [모델 설정](ADK.md)
4. 대상 프로젝트 ID로 익명 인증과 서버 전용 Firestore 규칙을 배포한다. TTL 구성을 적용할 때는 해당 프로젝트의 과금 및 권한 조건을 확인한다. 첫 명령으로 익명 인증과 규칙을 적용할 수 있고 두 번째 명령은 TTL을 포함한 인덱스 구성을 적용한다.

```bash
export WELLNESS_FIREBASE_PROJECT="wellnesscoach-agentic-ai"
npx -y firebase-tools@latest deploy --only auth,firestore:rules --config firebase/firebase.json --project "$WELLNESS_FIREBASE_PROJECT"
npx -y firebase-tools@latest deploy --only firestore:indexes --config firebase/firebase.json --project "$WELLNESS_FIREBASE_PROJECT"
```

5. 서버 이미지를 빌드해 HTTPS를 제공하는 호스팅에 배포한다. 이미지의 기본 모드는 live이고 런타임의 `PORT`를 사용한다. 운영 인증·모델 키·상담 일정 파일은 실행 환경에서 주입한다. 서버 준비 상태는 `/health`, 처리 제공자와 정책 URL은 `/privacy`에서 확인한다.

```bash
docker build -t wellnesscoach backend-python
# LiteLLM을 사용하는 서버
docker build --build-arg REQUIREMENTS=requirements-litellm.txt -t wellnesscoach-with-litellm backend-python
```

서버와 같은 실행 계정·환경에서 아래 명령으로 대상 프로젝트의 Auth 사용자 조회와 Firestore 문서 읽기 권한을 점검할 수 있다. 매번 임의의 새 식별자를 사용해 두 서비스의 조회 권한을 확인한다. 성공 시 서비스별로 `managed` 또는 `emulator`가 표시된다. 익명 로그인 제공자 활성화 여부와 앱에서 발급한 토큰으로 쓰는 동작은 별도의 실연동 항목이다.

```bash
cd backend-python
export WELLNESS_FIREBASE_PROJECT="wellnesscoach-agentic-ai"
python -m check_firebase --project "$WELLNESS_FIREBASE_PROJECT"
```

서버를 배포하기 전에도 같은 실행 계정으로 설문 저장을 점검할 수 있다. 아래 명령은 합성 응답 하나를 저장하고, 다른 대화방에서 다시 읽은 뒤 테스트 문서를 삭제한다. AI 모델은 호출하지 않는다.

```bash
python -m check_firebase --project "$WELLNESS_FIREBASE_PROJECT" --survey-round-trip
```

Admin SDK는 ADC로 실행 계정, Workload Identity Federation 구성, 기존 서비스 계정 파일을 읽는다. 교차 프로젝트 배포에서는 `WELLNESS_FIREBASE_PROJECT`를 앱의 Firebase 프로젝트에 맞춘다. Android는 `google-services.json`을 사용한다. iPhone의 REST 인증은 등록된 `GoogleService-Info.plist`의 `API_KEY`를 기본값으로 사용하며 빌드 설정 `FIREBASE_API_KEY`로 바꿀 수 있다. [Admin SDK 초기화](https://firebase.google.com/docs/admin/setup)

## 기존 SQLite 예약이 있는 경우

`WELLNESS_BOOKING_DB`가 설정된 기존 인스턴스는 명시한 SQLite 파일을 계속 사용한다. 새 운영 구성은 이 변수를 비우고 Firestore를 사용한다. 데이터가 있을 때는 먼저 기존 예약 서비스의 쓰기를 중지하고 SQLite 백업을 보존한다. 동일한 Firebase 프로젝트와 상담 일정 파일을 지정한 관리 환경에서 다음 순서로 옮긴다.

```bash
cd backend-python
python migrate_bookings.py /private/bookings.db
python migrate_bookings.py /private/bookings.db --apply
python migrate_bookings.py /private/bookings.db
```

첫 실행은 기존 문서의 소유자와 메모가 일치하는지 검사한다. 적용 중 오류가 나면 수정 후 같은 명령을 재실행할 수 있다. 마지막 결과의 `new`가 0이고 `existing`이 원본 건수와 일치할 때 `WELLNESS_BOOKING_DB`를 해제하고 새 서버를 기동한다. 검증 후 옛 파일과 백업에도 해당 보관·삭제 정책을 적용한다.

## 계정 삭제와 앱 심사

앱의 **계정과 기록 삭제**에서 영구 삭제 내용을 확인하고 실행한다. 서버는 삭제 요청을 먼저 기록해 뒤늦은 대화 저장과 예약을 차단한다. 예약·상담 메모와 사용자 하위 문서를 모두 지우고 마지막에 Auth 사용자를 삭제한다. 완료한 앱은 이 기기의 일기·컨디션·습관·인증 정보도 지운다. 실패할 경우 앱에서 재시도할 수 있다. 운영 환경에서는 같은 서버 이미지로 `python -m finish_deletions`를 주기적으로 실행해 배포 중 중단된 요청도 마무리한다. 완료 표식에는 1일 만료를 설정한다. 기기의 HealthKit·Samsung Health 원본이나 외부 AI 사업자의 로그는 이 삭제 범위에 포함되지 않는다. [Apple 계정 삭제 지침](https://developer.apple.com/support/offering-account-deletion-in-your-app/)

App Store Connect에는 실제 운영자의 개인정보 처리방침과 지원 연락처, 데이터 사용 신고, 앱 아이콘과 스크린샷, 심사용 서비스 접근 방법이 필요하다. HealthKit 권한과 한국어 마이크·음성 처리는 서명한 iPhone에서 확인해야 한다. 실제 제휴 상담사와 연결할 때는 자격·일정·통화 부재 절차를 검증하고, AI 대화는 웰니스 용도와 위기 대응 한계를 설명한다. 상용 출시에서는 AI 사용량 한도, 파트너 접근 권한, 백업 보존 기간을 운영자가 정한다. [App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/) · [Apple SDK 요구사항](https://developer.apple.com/support/upcoming-requirements/)

## 휴대폰 번호 인증과 건강 앱 연결

첫 실행에서 휴대폰 번호를 확인한 다음 Android는 삼성 헬스나 헬스 커넥트의 읽기 항목을 하나 이상 선택한다. iPhone은 Apple 건강 권한 화면에서 항목을 선택한다. Apple은 읽기를 거절한 상태와 읽을 값이 없는 상태를 구별해 알려주지 않는다. 이미 익명으로 로그인한 사람은 같은 사용자 ID에 번호를 연결한다. 번호가 다른 계정과 충돌하면 기존 기록을 유지한다.

Cloud Shell에서 `python3 deploy/phone_setup.py`를 실행하면 연결된 Firebase 프로젝트의 SMS 설정과 iOS 앱 ID를 확인한다. 한국으로 문자 발송을 활성화하기로 정한 경우 `--enable-kr`를 사용한다. 기존 허용 국가를 유지한다. Android의 Firebase 앱 등록에는 배포 서명의 SHA-1과 SHA-256을 등록한다. iPhone은 등록된 `com.wellnesscoach.mobile`의 공개 앱 ID가 빌드 설정에 들어 있다. 앱 등록을 교체할 경우 같은 체크아웃에서 `python3 deploy/phone_setup.py --from-plist GoogleService-Info.plist`를 실행해도 된다. 실기기에서 SMS 수신 후 링크를 마치고 같은 계정으로 재로그인해 이전 문진을 확인한다.

서울 서버는 식사 사진을 기존 채팅 프로젝트의 Vertex AI에 전달한다. 음성은 같은 서버에서 1회용 연결 코드를 확인한 뒤 Vertex AI Gemini 3.8 Live로 중계한다. Cloud Run과 Firestore는 서울이며 음성 모델의 위치는 `WELLNESS_VERTEX_LIVE_LOCATION`에서 정한다. 앱은 해당 지역과 전송 항목을 설명한 다음 동의를 받는다. [Vertex AI 실시간 음성](https://docs.cloud.google.com/vertex-ai/generative-ai/docs/live-api)

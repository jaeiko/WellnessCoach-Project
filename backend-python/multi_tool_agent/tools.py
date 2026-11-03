from contextvars import ContextVar
from zoneinfo import ZoneInfo
import json
import os
import requests
import datetime
import json
import re

from google.auth.transport.requests import Request
from google.oauth2.credentials import Credentials
from google_auth_oauthlib.flow import InstalledAppFlow
from googleapiclient.discovery import build
from firebase_utils import initialize_firebase, get_user_profile
from googleapiclient.errors import HttpError
from typing import Optional
from google.generativeai.caching import CachedContent
import google.generativeai as genai
from firebase_admin import firestore
import dateparser
from typing import Optional

# 구글 캘린더 API가 허용할 권한 범위
SCOPES = ["https://www.googleapis.com/auth/calendar.events"]

KNOWLEDGE_CACHE = None


def _initialize_cache_if_needed():
    """
    캐시가 아직 로드되지 않은 경우에만 한 번만 로드하는 내부 함수입니다.
    """
    global KNOWLEDGE_CACHE
    if KNOWLEDGE_CACHE is None:
        CACHE_NAME = os.getenv("GEMINI_CACHE_NAME")
        if not CACHE_NAME:
            raise ValueError("GEMINI_CACHE_NAME이 .env 파일에 설정되지 않았습니다.")
        print(f"'{CACHE_NAME}' 캐시를 처음으로 로드합니다...")
        KNOWLEDGE_CACHE = CachedContent.get(name=CACHE_NAME)
        print("✅ 캐시 로드 완료!")


HEALTH_CONTEXT: ContextVar[dict] = ContextVar("health_context", default={})


def get_health_data() -> str:
    """Return only the current authenticated request's measured data, never samples."""
    return json.dumps(HEALTH_CONTEXT.get() or {"notice": "건강 기록이 제공되지 않았습니다. 수치를 추정하지 마세요."}, ensure_ascii=False)


# multi_tool_agent/tools.py

def Youtube(query: str) -> str:
    """
    주어진 검색어로 유튜브에서 관련성 높은 영상 1개를 검색하여 링크를 반환합니다.
    """
    print(f"TOOL CALLED: Youtube(query='{query}')")
    api_key = os.getenv("YOUTUBE_API_KEY")
    if not api_key:
        return "YouTube API 키가 설정되지 않았습니다."

    try:
        youtube_service = build('youtube', 'v3', developerKey=api_key)

        request = youtube_service.search().list(
            q=query,
            part='snippet',
            type='video',
            maxResults=5,
            relevanceLanguage='ko'
        )
        response = request.execute()

        if not response.get('items'):
            return f"'{query}'에 대한 유튜브 영상을 찾을 수 없습니다."

        results = []
        for item in response['items']:
            video_id = item['id']['videoId']
            video_title = item['snippet']['title']
            link = f"https://www.youtube.com/watch?v={video_id}"
            results.append(f"- {video_title}\n  (링크: {link})")

        return f"'{query}' 관련 영상: '{video_title}'\n링크: https://www.youtube.com/watch?v={video_id}"

    except Exception as e:
        return f"유튜브 검색 중 오류가 발생했습니다: {e}"


def convert_natural_time_to_iso(time_expression: str) -> str:
    """Convert an explicit Korean date/time, e.g. 오늘 저녁 7시 30분 or 25.08.25 20시.

    Ambiguous or invalid dates are rejected rather than replaced with the current date.
    """
    text = time_expression.strip()
    pattern = (r"(?:(?P<year>\d{2}|\d{4})[.\-](?P<month>\d{1,2})[.\-](?P<day>\d{1,2})|"
               r"(?P<relative>오늘|내일|모레|어제))\s*[T ]?\s*"
               r"(?P<period>오전|오후|아침|저녁|밤)?\s*(?P<hour>\d{1,2})"
               r"(?:시(?:\s*(?P<kminute>\d{1,2})분?)?|:(?P<minute>\d{2})(?::(?P<second>\d{2}))?)")
    match = re.fullmatch(pattern, text)
    if not match:
        return "오류: 날짜와 시간을 구체적으로 알려주세요. 예: 내일 오후 7시 30분"
    try:
        data = match.groupdict()
        now = datetime.datetime.now(ZoneInfo("Asia/Seoul"))
        if data["relative"]:
            date = now.date() + datetime.timedelta(days={"오늘": 0, "내일": 1, "모레": 2, "어제": -1}[data["relative"]])
        else:
            year = int(data["year"])
            if year < 100:
                year += 2000
            date = datetime.date(year, int(data["month"]), int(data["day"]))
        hour = int(data["hour"])
        if data["period"]:
            if not 1 <= hour <= 12:
                raise ValueError("Invalid 12-hour time")
            hour = hour % 12 + (12 if data["period"] in {"오후", "저녁", "밤"} else 0)
        result = datetime.datetime.combine(date, datetime.time(hour, int(data["minute"] or data["kminute"] or 0), int(data["second"] or 0)))
        return result.isoformat()
    except ValueError:
        return "오류: 유효한 날짜와 시간을 알려주세요."


def _get_calendar_credentials() -> Credentials | None:
    """
    Google Calendar API 인증을 처리하고, 유효한 Credentials 객체를 반환합니다.
    """
    creds = None
    if os.path.exists("token.json"):
        creds = Credentials.from_authorized_user_file("token.json", SCOPES)

    if not creds or not creds.valid:
        if creds and creds.expired and creds.refresh_token:
            try:
                creds.refresh(Request())
            except Exception as e:
                print(f"❌ 토큰 갱신 중 치명적인 오류 발생: {e}")
                os.remove("token.json")
                return None
        else:
            try:
                # 💥 모든 종류의 오류를 잡기 위해 try-except 블록 강화
                if not os.path.exists("credentials.json"):
                    raise FileNotFoundError(
                        "오류: credentials.json 파일을 찾을 수 없습니다. API 설정이 필요합니다.")

                flow = InstalledAppFlow.from_client_secrets_file(
                    "credentials.json", SCOPES)
                creds = flow.run_local_server(port=0)
            except Exception as e:
                # FileNotFoundError 외에 JSON 형식 오류, 키 값 오류 등 모든 것을 잡아냅니다.
                print(f"❌ 인증 흐름 생성 중 치명적인 오류 발생: {e}")
                return None

        with open("token.json", "w") as token:
            token.write(creds.to_json())

    return creds

# multi_tool_agent/tools.py


def google_calendar_create_single_event(title: str, start_time: str, end_time: str) -> str:
    """
    Create a single event in your Google Calendar with the given title and time.
    IMPORTANT: start_time and end_time must be in the format 'YYYY-MM-DDTHH:MM:SS'.
    If the user spoke in natural language like 'Tomorrow morning at 8am', it should be converted using the 'convert_natural_time_to_iso' tool first.
    Args:
        Title (str): Event title.
        start_time (str): Start time (in the format 'YYYY-MM-DDTHH:MM:SS'.
        end_time (str): End time (in the format 'YYYY-MM-DDTHH:MM:SS'.
    """
    print(f"TOOL CALLED: google_calendar_create_single_event(title='{title}')")
    creds = _get_calendar_credentials()
    if not creds:
        return "Google Calendar 인증에 실패했습니다."

    try:
        service = build("calendar", "v3", credentials=creds)
        event_body = {
            "summary": title,
            "description": "WellnessCoachAI를 통해 생성된 일정입니다.",
            "start": {"dateTime": start_time, "timeZone": "Asia/Seoul"},
            "end": {"dateTime": end_time, "timeZone": "Asia/Seoul"},
        }
        created_event = service.events().insert(
            calendarId="primary", body=event_body).execute()
        return f"✅ 구글 캘린더에 '{title}' 일정을 성공적으로 등록했습니다. 링크: {created_event.get('htmlLink', '')}"
    except Exception as e:
        return f"❌ 단일 일정 생성 중 오류 발생: {e}"


def google_calendar_create_recurring_event(title: str, start_time: str, end_time: str, recurrence_weeks: int) -> str:
    """
    Create weekly recurring events in your Google Calendar with the given title and time.
    IMPORTANT: start_time and end_time must be in the format 'YYYY-MM-DDTHH:MM:SS'.
    If the user spoke in natural language like 'every Monday at 9 o'clock', the 'convert_natural_time_to_iso' tool should be used first.
    Args:
        Title (str): Event title.
        start_time (str): Start time (in the format 'YYYY-MM-DDTHH:MM:SS'.
        end_time (str): End time (in the format 'YYYY-MM-DDTHH:MM:SS'.
        recurrent_weeks (int): Total number of weeks in which the event will be repeated.
    """
    print(
        f"TOOL CALLED: google_calendar_create_recurring_event(title='{title}', weeks={recurrence_weeks})")
    creds = _get_calendar_credentials()
    if not creds:
        return "Google Calendar 인증에 실패했습니다."

    try:
        service = build("calendar", "v3", credentials=creds)
        event_body = {
            "summary": title,
            "description": "WellnessCoachAI를 통해 생성된 일정입니다.",
            "start": {"dateTime": start_time, "timeZone": "Asia/Seoul"},
            "end": {"dateTime": end_time, "timeZone": "Asia/Seoul"},
            "recurrence": [f'RRULE:FREQ=WEEKLY;COUNT={recurrence_weeks}']
        }
        created_event = service.events().insert(
            calendarId="primary", body=event_body).execute()
        return f"✅ 구글 캘린더에 '{title}' 일정을 {recurrence_weeks}주 동안 반복되도록 등록했습니다. 링크: {created_event.get('htmlLink', '')}"
    except Exception as e:
        return f"❌ 반복 일정 생성 중 오류 발생: {e}"


def get_weather(location: str) -> str:
    """
    주어진 위치의 현재 날씨 정보를 가져옵니다.
    """
    print(f"TOOL CALLED: get_weather(location='{location}')")
    api_key = os.getenv("OPENWEATHER_API_KEY")
    if not api_key:
        return "OpenWeatherMap API 키가 설정되지 않았습니다."

    # OpenWeatherMap API URL
    url = f"https://api.openweathermap.org/data/2.5/weather?q={location}&appid={api_key}&lang=kr&units=metric"

    try:
        response = requests.get(url, timeout=10)
        response.raise_for_status()
        data = response.json()

        description = data['weather'][0]['description']
        temp = data['main']['temp']
        feels_like = data['main']['feels_like']

        return f"현재 {location}의 날씨는 '{description}'이며, 온도는 {temp}°C, 체감 온도는 {feels_like}°C 입니다."

    except Exception as e:
        return f"{location}의 날씨 정보를 가져오는 데 실패했습니다: {e}"


def search_naver_news(query: str) -> str:
    """
    Use the Naver News API to retrieve and summarize three recent news articles for a given query.
    """
    print(f"TOOL CALLED: search_naver_news(query='{query}')")

    client_id = os.getenv("NAVER_DEV_CLIENT_ID")
    client_secret = os.getenv("NAVER_DEV_CLIENT_SECRET")

    if not client_id or not client_secret:
        return "Naver Developers API 인증 정보가 설정되지 않았습니다."

    # 뉴스 검색 API 엔드포인트
    url = "https://openapi.naver.com/v1/search/news.json"

    headers = {
        "X-Naver-Client-Id": client_id,
        "X-Naver-Client-Secret": client_secret,
    }
    params = {
        "query": query,
        "display": 3,  # 3개 기사만 가져옴
        "sort": "sim"  # 관련도 순으로 정렬
    }

    try:
        response = requests.get(url, headers=headers, params=params, timeout=10)
        response.raise_for_status()
        data = response.json()

        if not data.get("items"):
            return f"'{query}'에 대한 뉴스 검색 결과가 없습니다."

        results = []
        for item in data["items"]:
            title = item.get("title", "").replace(
                "<b>", "").replace("</b>", "")
            link = item.get("link", "")
            description = item.get("description", "").replace(
                "<b>", "").replace("</b>", "")
            results.append(
                f"- 제목: {title}\n  (요약: {description}...)\n  (링크: {link})")

        return f"'{query}'에 대한 최신 뉴스 검색 결과입니다:\n\n" + "\n\n".join(results)

    except Exception as e:
        return f"Naver 뉴스 검색 중 오류가 발생했습니다: {e}"


def find_nearby_places(query: str) -> str:
    """
    Search the surrounding places based on the user's request. (e.g. 'Gangnam Station Neighborhood Park' and 'Sinsa-dong Restaurant')
    Use Naver Developers 'search' API.
    CRITICAL: For accurate results, the 'query' MUST contain a specific location name like a district ('-gu'), neighborhood ('-dong'), or subway station. If the user's request is vague like 'a park nearby', you MUST ask for a more specific location BEFORE using this tool.
    """
    print(f"TOOL CALLED: find_nearby_places(query='{query}')")

    # .env 파일에서 Naver Developers API 키를 불러옵니다.
    client_id = os.getenv("NAVER_DEV_CLIENT_ID")
    client_secret = os.getenv("NAVER_DEV_CLIENT_SECRET")

    if not client_id or not client_secret:
        return "Naver Developers API 인증 정보가 설정되지 않았습니다. .env 파일을 확인해주세요."

    # Naver 검색(지역) API 엔드포인트 URL
    url = "https://openapi.naver.com/v1/search/local.json"

    headers = {
        "X-Naver-Client-Id": client_id,
        "X-Naver-Client-Secret": client_secret,
    }
    params = {
        "query": query,
        "display": 5,  # 최대 5개의 결과를 가져옴
    }

    try:
        response = requests.get(url, headers=headers, params=params, timeout=10)
        response.raise_for_status()

        data = response.json()

        if not data.get("items"):
            return f"'{query}'에 대한 검색 결과가 없습니다."

        results = []
        for item in data["items"]:
            # API 응답에 포함된 HTML 태그(<b>, </b>)를 제거합니다.
            title = item.get("title", "").replace(
                "<b>", "").replace("</b>", "")
            address = item.get("address", "")
            results.append(f"- {title} ({address})")

        return f"'{query}'에 대한 주변 장소 검색 결과입니다:\n" + "\n".join(results)

    except requests.exceptions.HTTPError as http_err:
        print(
            f"--- NAVER API HTTP ERROR --- \n{http_err}\nResponse: {response.text}\n-----------------------")
        return f"장소 검색 중 서버 오류가 발생했습니다 (코드: {response.status_code}). API 키와 사용 권한을 다시 확인해주세요."
    except Exception as e:
        print(f"--- UNKNOWN ERROR --- \n{e}\n---------------------")
        return f"주변 장소 검색 중 알 수 없는 오류가 발생했습니다: {e}"


def ask_knowledge_base(question: str) -> str:
    """
    PDF 문서들이 캐싱된 지식 베이스에 특정 질문을 하여 답변을 얻습니다.
    분석 중 과학적 근거를 찾을 때 사용합니다.
    """
    print(f"TOOL CALLED: ask_knowledge_base(question='{question}')")
    try:
        # 함수가 호출될 때 캐시가 로드되었는지 확인하고, 안됐으면 로드합니다.
        _initialize_cache_if_needed()

        # 캐시를 사용하여 모델을 초기화합니다.
        model = genai.GenerativeModel.from_cached_content(
            cached_content=KNOWLEDGE_CACHE)

        response = model.generate_content(question)

        return response.text
    except Exception as e:
        return f"지식 베이스 조회 중 오류가 발생했습니다: {e}"

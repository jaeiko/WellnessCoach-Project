"""Public processor disclosure used by both mobile apps before sharing text."""
from hashlib import sha256
import json
import os
from urllib.parse import urlsplit


def disclosure(demo=False):
    if demo:
        provider = "데모 서버 (합성 응답)"
    elif os.getenv("WELLNESS_MODEL_PROVIDER", "gemini") == "gemini":
        provider = "Google Gemini"
    else:
        host = urlsplit(os.getenv("WELLNESS_MODEL_BASE_URL", "")).hostname
        provider = os.getenv("WELLNESS_AI_PROCESSOR") or host or os.getenv("WELLNESS_MODEL", "LiteLLM").split("/")[0]
    policy = os.getenv("WELLNESS_PRIVACY_URL", "")
    url = urlsplit(policy)
    info = {
        "provider": provider,
        "mediaProvider": "Google Gemini" if not demo else "",
        "media": "통화를 시작하면 마이크 음성이, 식사 사진을 고르면 그 사진이 Google Gemini로 전송됩니다." if not demo else "",
        "geminiCache": not demo and bool(os.getenv("GEMINI_CACHE_NAME")),
        "policyUrl": policy if url.scheme == "https" and url.hostname else "",
    }
    if not demo:
        from coach_media import uses_vertex
        if uses_vertex():
            region = os.getenv("WELLNESS_VERTEX_LIVE_LOCATION") or "asia-south1"
            region_name = {"asia-south1":"인도 뭄바이", "us-central1":"미국 아이오와", "us":"미국", "eu":"유럽연합"}.get(region, region)
            info["mediaProvider"] = "Google Cloud Vertex AI"
            info["media"] = (f"통화 음성은 서울 서버를 거쳐 Google Cloud의 {region_name} 음성 API로 전송돼요. 국내에서만 처리되는 통화는 아니에요. "
                             "고른 식사 사진은 Google Cloud의 Gemini로 보내요. 웰코 서버에는 음성 원본과 사진을 저장하지 않아요.")
    info["version"] = sha256(("sharing-v1:" + json.dumps(info, sort_keys=True)).encode()).hexdigest()
    return info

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
        "geminiCache": not demo and bool(os.getenv("GEMINI_CACHE_NAME")),
        "policyUrl": policy if url.scheme == "https" and url.hostname else "",
    }
    info["version"] = sha256(("sharing-v1:" + json.dumps(info, sort_keys=True)).encode()).hexdigest()
    return info

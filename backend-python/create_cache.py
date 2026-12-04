"""Create the optional Gemini PDF cache using the currently supported SDK."""
import os
from pathlib import Path
from dotenv import load_dotenv
from google import genai
from google.genai import types

if __name__ == "__main__":
    load_dotenv(Path(__file__).parent / "multi_tool_agent" / ".env")
    model = os.getenv("GEMINI_MODEL", "gemini-3.8-flash")
    with genai.Client(api_key=os.getenv("GOOGLE_API_KEY") or os.getenv("GOOGLE_AI_API_KEY")) as client:
        files = [client.files.upload(file=path) for path in sorted((Path(__file__).parent / "docs").glob("*.pdf"))]
        cache = client.caches.create(model=model, config=types.CreateCachedContentConfig(
            display_name="wellness_knowledge_base", contents=files))
        print("GEMINI_CACHE_NAME=" + cache.name)

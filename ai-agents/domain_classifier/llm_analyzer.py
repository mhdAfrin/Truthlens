import json
from google import genai
from google.genai import types
from config import GOOGLE_API_KEY, MODEL

client = genai.Client(api_key=GOOGLE_API_KEY)

SCHEMA = {
    "type": "object",
    "properties": {
        "is_sri_lanka_related": {"type": "boolean"},
        "topic": {"type": "string"},
        "search_query": {"type": "string"},
        "reason": {"type": "string"},
    },
    "required": ["is_sri_lanka_related", "topic", "search_query", "reason"],
}

INSTRUCTIONS = (
    "You classify news articles for TruthLens, a Sri Lankan news verification system. "
    "Decide if the article is about Sri Lanka (its government, economy, elections, "
    "people, places or institutions). Give a short topic, a short web search query "
    "(max 12 words) to find related information, and a one-sentence reason."
)

def analyze(article: str) -> dict:
    response = client.models.generate_content(
        model=MODEL,
        contents=article[:8000],
        config=types.GenerateContentConfig(
            system_instruction=INSTRUCTIONS,
            temperature=0,
            response_mime_type="application/json",
            response_schema=SCHEMA,
        ),
    )
    return json.loads(response.text)
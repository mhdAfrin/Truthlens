import json
from gemini_call import call_with_retry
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
    response = call_with_retry(lambda: client.models.generate_content(
        model=MODEL,
        contents=article[:8000],
        config=types.GenerateContentConfig(
            system_instruction=INSTRUCTIONS,
            temperature=0,
            response_mime_type="application/json",
            response_schema=SCHEMA,
        ),
    ))
    return json.loads(response.text)
from config import TRUSTED_DOMAINS

COVERAGE_SCHEMA = {
    "type": "object",
    "properties": {
        "covering_sites": {"type": "array", "items": {"type": "string"}},
        "reason": {"type": "string"},
    },
    "required": ["covering_sites", "reason"],
}

def coverage_check(topic: str, article: str) -> dict:
    prompt = (
        f"Trusted Sri Lankan sources: {', '.join(TRUSTED_DOMAINS)}.\n"
        f"Article topic: {topic}\nArticle: {article[:2000]}\n"
        "Which of these sites would normally publish information on this topic? "
        "Only return sites from the list. Return an empty list if none fit."
    )
    response = call_with_retry(lambda: client.models.generate_content(
        model=MODEL,
        contents=prompt,
        config=types.GenerateContentConfig(
            temperature=0,
            response_mime_type="application/json",
            response_schema=COVERAGE_SCHEMA,
        ),
    ))
    data = json.loads(response.text)
    # Keep only real sites from the trusted list
    data["covering_sites"] = [s for s in data["covering_sites"] if s in TRUSTED_DOMAINS]
    return data
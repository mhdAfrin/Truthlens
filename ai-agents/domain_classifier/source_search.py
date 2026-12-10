from gemini_call import call_with_retry
from google import genai
from google.genai import types
from config import GOOGLE_API_KEY, MODEL, TRUSTED_DOMAINS

client = genai.Client(api_key=GOOGLE_API_KEY)

def _allowed(domain: str) -> bool:
    domain = (domain or "").lower().removeprefix("www.")
    return any(domain == d or domain.endswith("." + d) for d in TRUSTED_DOMAINS)

def search_trusted(query: str) -> list[dict]:
    sites = " OR ".join(f"site:{d}" for d in TRUSTED_DOMAINS)
    prompt = (
        f"Search the web for: {query}\n"
        f"Only use these websites: {sites}\n"
        "Briefly summarise what these sources say."
    )
    response = call_with_retry(lambda: client.models.generate_content(
        model=MODEL,
        contents=prompt,
        config=types.GenerateContentConfig(
            tools=[types.Tool(google_search=types.GoogleSearch())],
            temperature=0,
        ),
    ))

    hits, seen = [], set()
    meta = response.candidates[0].grounding_metadata if response.candidates else None
    for chunk in (meta.grounding_chunks or []) if meta else []:
        web = chunk.web
        if not web:
            continue
        # For grounded results, the title holds the source's domain, e.g. "cbsl.gov.lk"
        domain = (web.title or "").strip()
        if _allowed(domain) and web.uri not in seen:
            seen.add(web.uri)
            hits.append({"title": domain, "url": web.uri})
    return hits
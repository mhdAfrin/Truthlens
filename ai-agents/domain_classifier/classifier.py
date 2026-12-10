from llm_analyzer import analyze
from source_search import search_trusted

def classify(article: str) -> dict:
    if not article or not article.strip():
        return {"decision": "OUT_OF_SCOPE", "reason": "Empty article."}

    analysis = analyze(article)                    # Steps 2–3
    sources = []
    if analysis["is_sri_lanka_related"]:
        sources = search_trusted(analysis["search_query"])   # Steps 4–5

    in_scope = analysis["is_sri_lanka_related"] and len(sources) > 0   # Step 6
    if in_scope:
        reason = f"About Sri Lanka ({analysis['topic']}) and found in {len(sources)} trusted source(s)."
    elif analysis["is_sri_lanka_related"]:
        reason = "About Sri Lanka, but no related information was found in the trusted sources."
    else:
        reason = analysis["reason"]

    return {
        "decision": "IN_SCOPE" if in_scope else "OUT_OF_SCOPE",
        "topic": analysis["topic"],
        "reason": reason,
        "search_query": analysis["search_query"],
        "sources": sources,
    }
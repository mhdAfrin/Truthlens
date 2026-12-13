from google.genai import errors
from config import USE_SEARCH
from llm_analyzer import analyze, coverage_check
from source_search import search_trusted

# Quick rule check: words that strongly suggest a Sri Lankan article
SRI_LANKA_TERMS = [
    "sri lanka", "sri lankan", "colombo", "kandy", "galle", "jaffna",
    "central bank of sri lanka", "cbsl", "parliament of sri lanka",
    "election commission", "rupee", "lkr", "ceylon",
]

def rule_score(article: str) -> int:
    text = article.lower()
    return sum(term in text for term in SRI_LANKA_TERMS)

def result(decision, reason, method, topic="", query="", sources=None):
    return {"decision": decision, "reason": reason, "method": method,
            "topic": topic, "search_query": query, "sources": sources or []}

def classify(article: str) -> dict:
    if not article or len(article.strip()) < 20:
        return result("OUT_OF_SCOPE", "Text is empty or too short to classify.", "RULES")

    hits = rule_score(article)

    # 1. AI analysis
    try:
        analysis = analyze(article)
    except errors.APIError as e:
        if hits >= 2:
            return result("UNCERTAIN", f"AI unavailable ({e.code}). Rules suggest Sri Lanka, but this was not confirmed.", "RULES")
        return result("UNCERTAIN", f"AI unavailable ({e.code}). Could not classify.", "RULES")

    related = analysis["is_sri_lanka_related"]
    topic = analysis["topic"]
    query = analysis["search_query"]
    note = ""

    # 2. Compare the rule check with the AI
    if related and hits == 0:
        note = "AI says Sri Lanka-related, but no Sri Lankan terms were found."
    elif not related and hits >= 2:
        return result("UNCERTAIN", "Sri Lankan terms were found, but the AI says it is not about Sri Lanka.", "HYBRID", topic, query)

    if not related:
        return result("OUT_OF_SCOPE", analysis["reason"], "HYBRID", topic, query)

    # 3. Check the trusted sources (live search, or the AI coverage check)
    sources, method = [], "HYBRID"
    if USE_SEARCH:
        try:
            sources = search_trusted(query)
        except errors.APIError:
            sources = None
    if not USE_SEARCH or sources is None:
        method = "HYBRID-NO-SEARCH"
        try:
            cov = coverage_check(topic, article)
        except errors.APIError as e:
            return result("UNCERTAIN", f"About Sri Lanka, but coverage check failed ({e.code}).", method, topic, query)
        sources = [{"title": s, "url": f"https://{s}"} for s in cov["covering_sites"]]

    # 4. Scope decision
    label = "found in" if method == "HYBRID" else "normally covered by"
    needed = 2 if method == "HYBRID" else 1
    if len(sources) >= needed:
        return result("IN_SCOPE", f"About Sri Lanka ({topic}); {label} {len(sources)} trusted source(s). {note}".strip(), method, topic, query, sources)
    if sources:
        return result("PARTIALLY_IN_SCOPE", f"About Sri Lanka ({topic}), but only 1 trusted source covers it. {note}".strip(), method, topic, query, sources)
    return result("PARTIALLY_IN_SCOPE", f"About Sri Lanka ({topic}), but no trusted source covers it. {note}".strip(), method, topic, query)
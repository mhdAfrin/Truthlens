import os
from dotenv import load_dotenv

load_dotenv()

GOOGLE_API_KEY = os.getenv("GOOGLE_API_KEY", "")
MODEL = "gemini-3.5-flash-lite"

# The six trusted sources. Change this list after your team decides.
TRUSTED_DOMAINS = [
    "parliament.lk",
    "documents.gov.lk",
    "news.lk",
    "elections.gov.lk",
    "cbsl.gov.lk",
    "statistics.gov.lk",
]
USE_SEARCH = False
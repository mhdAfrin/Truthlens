import time
from google.genai import errors

def call_with_retry(fn, attempts=4, wait=8):
    """Retry Gemini calls on 429 (rate limit) and 503 (overloaded)."""
    for i in range(attempts):
        try:
            return fn()
        except errors.APIError as e:
            if e.code in (429, 503) and i < attempts - 1:
                delay = wait * (2 ** i)          # 8s, 16s, 32s
                print(f"   Gemini {e.code}, retrying in {delay}s...")
                time.sleep(delay)
            else:
                raise
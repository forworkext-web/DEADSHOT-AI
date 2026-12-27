import hashlib
import hmac
import os
import time
from fastapi import HTTPException, Request

MAX_CLOCK_SKEW_SECONDS = 300

def verify_headers(request: Request) -> None:
    secret = os.environ.get("DEADSHOT_WORKER_SECRET", "")
    timestamp = request.headers.get("X-Deadshot-Timestamp", "")
    signature = request.headers.get("X-Deadshot-Signature", "")
    length = request.headers.get("content-length", "0")
    if len(secret) < 32:
        raise HTTPException(status_code=503, detail="Worker authentication is not configured.")
    try:
        issued = int(timestamp)
        content_length = int(length)
    except (TypeError, ValueError):
        raise HTTPException(status_code=401, detail="Missing or invalid signed request headers.")
    if content_length < 0 or content_length > 2 * 1024 * 1024 * 1024 + 1024 * 1024:
        raise HTTPException(status_code=413, detail="Request body exceeds the worker limit.")
    if abs(int(time.time()) - issued) > MAX_CLOCK_SKEW_SECONDS:
        raise HTTPException(status_code=401, detail="Request timestamp expired.")
    message = f"{timestamp}.{request.method.upper()}.{request.url.path}.{content_length}".encode()
    expected = hmac.new(secret.encode(), message, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(expected, signature):
        raise HTTPException(status_code=401, detail="Request signature rejected.")

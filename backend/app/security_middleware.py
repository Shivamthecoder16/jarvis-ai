"""Public API safety guardrails: sliding-window rate limiting and standard security headers."""

from __future__ import annotations

import threading
import time
from collections import deque
from typing import Any

from fastapi import Request
from fastapi.responses import JSONResponse
from starlette.middleware.base import BaseHTTPMiddleware

# (bucket_name, max_requests, window_seconds)
RATE_LIMIT_RULES: dict[str, tuple[int, int]] = {
    "chat": (30, 60),
    "agent": (30, 60),
    "auth": (15, 60),
    "pairing": (10, 60),
    "general": (120, 60),
}


def classify_bucket(path: str) -> str | None:
    if path in ("/api/health", "/health", "/") or not path.startswith("/api/"):
        return None
    if path.startswith(("/api/chat", "/api/vision/", "/api/media/")):
        return "chat"
    if path.startswith("/api/agent/") or (path.startswith("/api/devices/") and path.endswith("/command")):
        return "agent"
    if path.startswith(("/api/auth/login", "/api/auth/register", "/api/auth/reset-password")):
        return "auth"
    if path.startswith(("/api/devices/pair", "/api/devices/pairing-code")):
        return "pairing"
    return "general"


class SlidingWindowRateLimiter:
    """In-memory per-client sliding-window rate limiter safe for single-instance Cloud Run."""

    def __init__(self, rules: dict[str, tuple[int, int]] | None = None) -> None:
        self.rules = rules or dict(RATE_LIMIT_RULES)
        self._lock = threading.Lock()
        self._hits: dict[tuple[str, str], deque[float]] = {}

    def check(self, bucket: str, client_key: str) -> tuple[bool, int, int]:
        """Return (allowed, remaining, retry_after_seconds)."""
        limit, window = self.rules.get(bucket, self.rules["general"])
        now = time.monotonic()
        cutoff = now - window
        key = (bucket, client_key or "unknown")
        with self._lock:
            dq = self._hits.setdefault(key, deque())
            while dq and dq[0] <= cutoff:
                dq.popleft()
            if len(dq) >= limit:
                retry_after = max(1, int(window - (now - dq[0])))
                return False, 0, retry_after
            dq.append(now)
            # Opportunistic cleanup to keep memory bounded
            if len(self._hits) > 2000:
                stale = [k for k, v in self._hits.items() if not v or v[-1] <= cutoff]
                for k in stale[:500]:
                    self._hits.pop(k, None)
            return True, max(0, limit - len(dq)), 0


def _client_ip(request: Request) -> str:
    xff = request.headers.get("x-forwarded-for", "")
    if xff:
        first = xff.split(",")[0].strip()
        if first:
            return first[:64]
    if request.client and request.client.host:
        return str(request.client.host)[:64]
    return "unknown"


class PublicSecurityMiddleware(BaseHTTPMiddleware):
    """Applies per-bucket rate limits and safe HTTP security headers to all public responses."""

    def __init__(self, app: Any, limiter: SlidingWindowRateLimiter | None = None) -> None:
        super().__init__(app)
        self.limiter = limiter or SlidingWindowRateLimiter()

    async def dispatch(self, request: Request, call_next: Any) -> Any:
        bucket = classify_bucket(request.url.path)
        remaining: int | None = None
        if bucket is not None:
            client = _client_ip(request)
            allowed, remaining, retry_after = self.limiter.check(bucket, client)
            if not allowed:
                return JSONResponse(
                    status_code=429,
                    content={
                        "detail": f"Rate limit exceeded for '{bucket}' endpoints. Please retry in {retry_after}s.",
                        "bucket": bucket,
                        "retry_after_seconds": retry_after,
                    },
                    headers={
                        "Retry-After": str(retry_after),
                        "X-RateLimit-Bucket": bucket,
                        "X-RateLimit-Remaining": "0",
                        "X-Content-Type-Options": "nosniff",
                        "X-Frame-Options": "DENY",
                        "Referrer-Policy": "strict-origin-when-cross-origin",
                    },
                )

        response = await call_next(request)
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("X-Frame-Options", "DENY")
        response.headers.setdefault("Referrer-Policy", "strict-origin-when-cross-origin")
        response.headers.setdefault("Permissions-Policy", "camera=(), geolocation=()")
        if bucket is not None and remaining is not None:
            response.headers["X-RateLimit-Bucket"] = bucket
            response.headers["X-RateLimit-Remaining"] = str(remaining)
        return response

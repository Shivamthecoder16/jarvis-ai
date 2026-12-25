"""Public API safety guardrails: sliding-window rate limiting, daily free AI quota, and security headers."""

from __future__ import annotations

import os
import threading
import time
from collections import deque
from datetime import datetime, timezone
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

DEFAULT_DAILY_FREE_LIMIT = int(os.environ.get("JARVIS_DAILY_FREE_LIMIT", "25") or "25")


def classify_bucket(path: str) -> str | None:
    if path in ("/api/health", "/api/ping", "/health", "/", "/api/quota") or not path.startswith("/api/"):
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


class DailyFreeQuotaTracker:
    """Tracks daily free AI messages per client IP (UTC day). BYOK users bypass this cap."""

    def __init__(self, daily_limit: int = DEFAULT_DAILY_FREE_LIMIT) -> None:
        self.daily_limit = max(1, int(daily_limit))
        self._lock = threading.Lock()
        self._counts: dict[tuple[str, str], int] = {}

    def _today(self) -> str:
        return datetime.now(timezone.utc).strftime("%Y-%m-%d")

    def status(self, client_key: str) -> dict[str, Any]:
        day = self._today()
        with self._lock:
            used = self._counts.get((day, client_key or "unknown"), 0)
        return {
            "date_utc": day,
            "limit": self.daily_limit,
            "used": used,
            "remaining": max(0, self.daily_limit - used),
        }

    def consume(self, client_key: str) -> tuple[bool, int]:
        """Consume 1 free message. Returns (allowed, remaining_after)."""
        day = self._today()
        key = (day, client_key or "unknown")
        with self._lock:
            # Prune previous days to keep memory bounded
            if len(self._counts) > 2000:
                stale = [k for k in self._counts if k[0] != day]
                for k in stale:
                    self._counts.pop(k, None)
            used = self._counts.get(key, 0)
            if used >= self.daily_limit:
                return False, 0
            used += 1
            self._counts[key] = used
            return True, max(0, self.daily_limit - used)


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
            if len(self._hits) > 2000:
                stale = [k for k, v in self._hits.items() if not v or v[-1] <= cutoff]
                for k in stale[:500]:
                    self._hits.pop(k, None)
            return True, max(0, limit - len(dq)), 0


def client_ip_from_request(request: Request) -> str:
    xff = request.headers.get("x-forwarded-for", "")
    if xff:
        first = xff.split(",")[0].strip()
        if first:
            return first[:64]
    if request.client and request.client.host:
        return str(request.client.host)[:64]
    return "unknown"


class PublicSecurityMiddleware(BaseHTTPMiddleware):
    """Applies per-bucket rate limits, daily free AI quota, and safe HTTP security headers."""

    def __init__(
        self,
        app: Any,
        limiter: SlidingWindowRateLimiter | None = None,
        daily_quota: DailyFreeQuotaTracker | None = None,
    ) -> None:
        super().__init__(app)
        self.limiter = limiter or SlidingWindowRateLimiter()
        self.daily_quota = daily_quota or DailyFreeQuotaTracker()

    async def dispatch(self, request: Request, call_next: Any) -> Any:
        bucket = classify_bucket(request.url.path)
        remaining: int | None = None
        quota_remaining: int | None = None
        client = client_ip_from_request(request)

        if bucket is not None:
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

        # Enforce daily free AI message cap on chat requests unless user supplied their own key
        has_byok = bool((request.headers.get("x-gemini-api-key") or "").strip())
        is_chat_post = request.method == "POST" and request.url.path in ("/api/chat", "/api/chat/stream", "/api/agent/step", "/api/vision/analyze")
        if is_chat_post and not has_byok:
            q_ok, quota_remaining = self.daily_quota.consume(client)
            if not q_ok:
                limit = self.daily_quota.daily_limit
                return JSONResponse(
                    status_code=429,
                    content={
                        "detail": (
                            f"You've used all {limit} free AI messages for today! "
                            "Come back tomorrow, or add your own API key in API Keys for unlimited chat."
                        ),
                        "quota_exceeded": True,
                        "daily_limit": limit,
                        "remaining": 0,
                    },
                    headers={
                        "X-Daily-Quota-Limit": str(limit),
                        "X-Daily-Quota-Remaining": "0",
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
        if quota_remaining is not None:
            response.headers["X-Daily-Quota-Limit"] = str(self.daily_quota.daily_limit)
            response.headers["X-Daily-Quota-Remaining"] = str(quota_remaining)
        return response

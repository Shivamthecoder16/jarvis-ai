"""Thread-safe sliding-window rate limiter protecting free-tier AI & image quotas."""

from __future__ import annotations

import os
import threading
import time
from collections import deque


class SlidingWindowRateLimiter:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._buckets: dict[str, deque[float]] = {}

    def allow(self, key: str, limit: int, window_seconds: int) -> tuple[bool, int]:
        """Returns (allowed, retry_after_seconds)."""
        if limit <= 0:
            return True, 0
        now = time.monotonic()
        cutoff = now - window_seconds
        with self._lock:
            q = self._buckets.get(key)
            if q is None:
                q = deque()
                self._buckets[key] = q
            while q and q[0] <= cutoff:
                q.popleft()
            if len(q) >= limit:
                retry_after = max(1, int(window_seconds - (now - q[0])))
                return False, retry_after
            q.append(now)
            # Periodic cleanup to avoid unbounded memory growth
            if len(self._buckets) > 4096:
                stale = [k for k, dq in self._buckets.items() if not dq or dq[-1] <= cutoff]
                for k in stale[:1024]:
                    self._buckets.pop(k, None)
            return True, 0


rate_limiter = SlidingWindowRateLimiter()


def check_ai_rate_limit(client_key: str, kind: str = "chat") -> tuple[bool, int]:
    """Configurable per-user/IP rate limits via env vars (defaults generous for normal use)."""
    if kind == "image":
        limit = int(os.getenv("RATE_LIMIT_IMAGE_PER_HOUR", "20"))
        window = 3600
    else:
        limit = int(os.getenv("RATE_LIMIT_CHAT_PER_MINUTE", "30"))
        window = 60
    return rate_limiter.allow(f"{kind}:{client_key}", limit=limit, window_seconds=window)

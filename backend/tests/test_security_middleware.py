"""Tests for public API rate limiting buckets and sliding-window enforcement."""

from __future__ import annotations

import unittest

from app.main import create_app
from app.security_middleware import SlidingWindowRateLimiter, classify_bucket


class TestPublicSecurityMiddleware(unittest.TestCase):
    def test_bucket_classification(self) -> None:
        self.assertIsNone(classify_bucket("/api/health"))
        self.assertIsNone(classify_bucket("/"))
        self.assertEqual(classify_bucket("/api/chat"), "chat")
        self.assertEqual(classify_bucket("/api/chat/stream"), "chat")
        self.assertEqual(classify_bucket("/api/agent/goals"), "agent")
        self.assertEqual(classify_bucket("/api/devices/dev_1/command"), "agent")
        self.assertEqual(classify_bucket("/api/auth/login"), "auth")
        self.assertEqual(classify_bucket("/api/devices/pair"), "pairing")
        self.assertEqual(classify_bucket("/api/models"), "general")

    def test_sliding_window_blocks_over_limit_and_isolates_clients(self) -> None:
        limiter = SlidingWindowRateLimiter(rules={"chat": (2, 60), "general": (5, 60)})
        ok1, rem1, _ = limiter.check("chat", "client-a")
        ok2, rem2, _ = limiter.check("chat", "client-a")
        ok3, rem3, retry = limiter.check("chat", "client-a")
        self.assertTrue(ok1)
        self.assertEqual(rem1, 1)
        self.assertTrue(ok2)
        self.assertEqual(rem2, 0)
        self.assertFalse(ok3)
        self.assertGreaterEqual(retry, 1)

        # Different client is unaffected
        other_ok, other_rem, _ = limiter.check("chat", "client-b")
        self.assertTrue(other_ok)
        self.assertEqual(other_rem, 1)

    def test_app_exposes_rate_limiter_on_state(self) -> None:
        app = create_app(db_path=":memory:")
        self.assertTrue(hasattr(app.state, "rate_limiter"))


if __name__ == "__main__":
    unittest.main()

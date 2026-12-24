"""Tests for public API rate limiting, daily free AI quota, and /api/quota endpoint."""

from __future__ import annotations

import unittest

from app.main import create_app
from app.security_middleware import DailyFreeQuotaTracker, SlidingWindowRateLimiter, classify_bucket


class TestPublicSecurityMiddleware(unittest.TestCase):
    def test_bucket_classification(self) -> None:
        self.assertIsNone(classify_bucket("/api/health"))
        self.assertIsNone(classify_bucket("/api/quota"))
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

        other_ok, other_rem, _ = limiter.check("chat", "client-b")
        self.assertTrue(other_ok)
        self.assertEqual(other_rem, 1)

    def test_daily_free_quota_enforces_limit_per_client(self) -> None:
        quota = DailyFreeQuotaTracker(daily_limit=2)
        self.assertEqual(quota.status("u1")["remaining"], 2)

        ok1, r1 = quota.consume("u1")
        ok2, r2 = quota.consume("u1")
        ok3, r3 = quota.consume("u1")
        self.assertTrue(ok1)
        self.assertEqual(r1, 1)
        self.assertTrue(ok2)
        self.assertEqual(r2, 0)
        self.assertFalse(ok3)
        self.assertEqual(r3, 0)

        # Separate client keeps full daily quota
        other_ok, other_rem = quota.consume("u2")
        self.assertTrue(other_ok)
        self.assertEqual(other_rem, 1)

    def test_app_exposes_rate_limiter_daily_quota_and_endpoint(self) -> None:
        app = create_app(db_path=":memory:")
        self.assertTrue(hasattr(app.state, "rate_limiter"))
        self.assertTrue(hasattr(app.state, "daily_quota"))
        self.assertIn("/api/quota", app.openapi()["paths"])


if __name__ == "__main__":
    unittest.main()

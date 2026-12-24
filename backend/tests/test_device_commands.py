"""Tests for Android companion device command routing and safety policy checks."""

from __future__ import annotations

import asyncio
import unittest

from fastapi import HTTPException

from app.agent.safety_policy import SafetyPolicy
from app.main import create_app


class _FakeRequest:
    def __init__(self, body: dict):
        self._body = body

    async def json(self):
        return self._body


def _iter_routes(routes):
    for r in routes:
        if hasattr(r, "original_router"):
            yield from _iter_routes(r.original_router.routes)
        else:
            yield r


class TestDeviceCommands(unittest.TestCase):
    def setUp(self) -> None:
        self.app = create_app(db_path=":memory:")
        self.cmd_fn = None
        for r in _iter_routes(self.app.routes):
            if getattr(r, "path", None) == "/api/devices/{device_id}/command":
                self.cmd_fn = r.endpoint

    def test_command_endpoint_exists(self) -> None:
        self.assertIsNotNone(self.cmd_fn)
        self.assertIn("/api/devices/{device_id}/command", self.app.openapi()["paths"])

    def test_safety_policy_allows_safe_apps_and_blocks_banking(self) -> None:
        pol = SafetyPolicy()
        ok = pol.check_step("device_command:launch_app", "launch_app", {"package": "com.android.chrome"})
        self.assertTrue(ok.allowed)

        blocked_pkg = pol.check_step(
            "device_command:launch_app",
            "launch_app",
            {"package": "com.google.android.apps.nbu.paisa.user"},
        )
        self.assertFalse(blocked_pkg.allowed)

        blocked_pkg_name = pol.check_step(
            "device_command:launch_app",
            "launch_app",
            {"package_name": "com.phonepe.app"},
        )
        self.assertFalse(blocked_pkg_name.allowed)

    def test_command_rejects_unknown_device(self) -> None:
        with self.assertRaises(HTTPException) as ctx:
            asyncio.run(
                self.cmd_fn(
                    "nonexistent-device",
                    _FakeRequest({"type": "launch_app", "payload": {"package": "com.android.chrome"}}),
                )
            )
        self.assertEqual(ctx.exception.status_code, 404)


if __name__ == "__main__":
    unittest.main()

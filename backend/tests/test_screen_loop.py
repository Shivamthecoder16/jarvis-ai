"""Tests for ScreenLoopPlanner, /api/ping, /api/storage/status, and /api/agent/step."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.agent.providers import LLMResponse
from app.agent.screen_loop import ScreenLoopPlanner
from app.config import Settings
from app.main import create_app


class _FakeGeminiProvider:
    is_simulated = False
    name = "gemini"
    model = "gemini-test"

    def __init__(self, content: str) -> None:
        self._content = content

    def generate(self, messages, tools=None, system_prompt=""):
        return LLMResponse(
            content=self._content,
            provider="gemini",
            model="gemini-test",
            is_simulated=False,
        )


class TestScreenLoopPlanner(unittest.TestCase):
    def setUp(self) -> None:
        self.cfg = Settings(provider="demo", gemini_api_key="")
        self.planner = ScreenLoopPlanner(self.cfg)

    def test_blocks_banking_package(self) -> None:
        res = self.planner.plan_next_step(
            goal="Check balance",
            current_package="com.phonepe.app",
            ui_elements=[],
        )
        self.assertEqual(res["action"], "fail")
        self.assertTrue(res.get("blocked_by_safety"))

    def test_blocks_otp_screen_text(self) -> None:
        res = self.planner.plan_next_step(
            goal="Read code",
            current_package="com.example.app",
            ui_elements=[{"index": 0, "text": "Enter OTP sent to your phone", "clickable": False}],
        )
        self.assertEqual(res["action"], "fail")
        self.assertTrue(res.get("blocked_by_safety"))

    def test_blocks_password_field(self) -> None:
        res = self.planner.plan_next_step(
            goal="Log in",
            current_package="com.example.app",
            ui_elements=[{"index": 0, "text": "Password", "is_password": True}],
        )
        self.assertEqual(res["action"], "fail")
        self.assertTrue(res.get("blocked_by_safety"))

    def test_demo_mode_honestly_refuses(self) -> None:
        res = self.planner.plan_next_step(
            goal="Open YouTube and search music",
            current_package="com.google.android.youtube",
            ui_elements=[{"index": 0, "text": "Search", "clickable": True}],
        )
        self.assertEqual(res["action"], "fail")
        self.assertTrue(res.get("is_simulated"))

    def test_risky_tap_auto_upgrades_to_ask_confirm(self) -> None:
        fake = _FakeGeminiProvider(json.dumps({
            "action": "tap",
            "element_index": 0,
            "text": "Send message",
            "reason": "Send the drafted reply",
            "expect": "Message sent",
        }))
        with patch("app.agent.screen_loop.resolve_provider", return_value=fake):
            res = self.planner.plan_next_step(
                goal="Message Mom hello",
                current_package="com.whatsapp",
                ui_elements=[{"index": 0, "text": "Send", "clickable": True}],
            )
        self.assertEqual(res["action"], "ask_confirm")
        self.assertIn("proposed_action", res)

    def test_safe_tap_returns_action(self) -> None:
        fake = _FakeGeminiProvider(json.dumps({
            "action": "tap",
            "element_index": 1,
            "text": "Search",
            "reason": "Open search box",
            "expect": "Keyboard appears",
        }))
        with patch("app.agent.screen_loop.resolve_provider", return_value=fake):
            res = self.planner.plan_next_step(
                goal="Search lo-fi music",
                current_package="com.google.android.youtube",
                ui_elements=[
                    {"index": 0, "text": "Home", "clickable": True},
                    {"index": 1, "text": "Search", "clickable": True},
                ],
            )
        self.assertEqual(res["action"], "tap")
        self.assertEqual(res["element_index"], 1)
        self.assertFalse(res["is_simulated"])

    def test_max_steps_enforced(self) -> None:
        res = self.planner.plan_next_step(goal="Loop forever", step_index=8, max_steps=8)
        self.assertEqual(res["action"], "fail")
        self.assertIn("maximum", res["reason"].lower())

    def test_app_ping_and_storage_routes(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            app = create_app(app_settings=self.cfg, db_path=str(Path(td) / "test.db"))
            routes = {getattr(r, "path", None): r for r in app.routes}
            self.assertIn("/api/ping", routes)
            self.assertIn("/api/storage/status", routes)
            self.assertIn("/api/agent/step", routes)
            self.assertEqual(routes["/api/ping"].endpoint(), {"status": "ok", "pong": True})
            st = routes["/api/storage/status"].endpoint()
            self.assertIsInstance(st, dict)
            self.assertTrue(len(st) > 0)


if __name__ == "__main__":
    unittest.main()

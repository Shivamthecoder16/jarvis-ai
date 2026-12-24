"""Tests for universal Android device-control tools registered in ToolRegistry."""

from __future__ import annotations

import unittest

from app.main import create_app

EXPECTED_TOOLS = {
    "launch_app",
    "open_settings",
    "list_apps",
    "android_check_app",
    "android_open_url",
    "android_inspect_screen",
    "android_tap_element",
    "android_type_text",
    "android_scroll",
    "android_navigate",
}


class TestUniversalAndroidTools(unittest.TestCase):
    def setUp(self) -> None:
        self.app = create_app(db_path=":memory:")
        self.registry = self.app.state.registry

    def test_all_universal_tools_registered_and_exported(self) -> None:
        registered = {t["name"] for t in self.registry.list_tools()}
        for name in EXPECTED_TOOLS:
            self.assertIn(name, registered)

        for provider in ("gemini", "openai", "anthropic"):
            exported = self.registry.export_tools_for_provider(provider)
            exported_names = {
                (e.get("name") or (e.get("function") or {}).get("name"))
                for e in exported
            }
            for name in EXPECTED_TOOLS:
                self.assertIn(name, exported_names)

    def test_mutating_ui_actions_require_medium_risk_preview(self) -> None:
        tap = self.registry.get("android_tap_element")
        typ = self.registry.get("android_type_text")
        self.assertEqual(tap.risk_level, "MEDIUM")
        self.assertTrue(tap.requires_preview)
        self.assertEqual(typ.risk_level, "MEDIUM")
        self.assertTrue(typ.requires_preview)

    def test_offline_universal_tools_never_fake_success(self) -> None:
        for tool_name, args in (
            ("android_check_app", {"query": "YouTube"}),
            ("android_open_url", {"url": "https://example.com"}),
            ("android_inspect_screen", {}),
            ("android_tap_element", {"target": "Search"}),
            ("android_type_text", {"text": "hello"}),
            ("android_scroll", {"direction": "down"}),
            ("android_navigate", {"action": "home"}),
        ):
            res = self.registry.execute(tool_name, args)
            self.assertFalse(res["ok"], f"{tool_name} must fail honestly when offline")
            self.assertEqual(res["status"], "device_offline")


if __name__ == "__main__":
    unittest.main()

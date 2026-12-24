"""End-to-end tests for real launch_app tool registration, planner routing, WS correlation, and diagnostics."""

from __future__ import annotations

import asyncio
import unittest

from app.main import create_app


class _FakeWebSocket:
    def __init__(self, hub, reply_payload: dict):
        self.hub = hub
        self.reply_payload = reply_payload
        self.sent: list[dict] = []

    async def send_json(self, data: dict) -> None:
        self.sent.append(data)
        cmd_id = data.get("command_id") or data.get("id")
        if cmd_id:
            result = dict(self.reply_payload)
            result["command_id"] = cmd_id
            self.hub.resolve_command_result(cmd_id, result)


class TestLaunchAppPipeline(unittest.TestCase):
    def setUp(self) -> None:
        self.app = create_app(db_path=":memory:")
        self.registry = self.app.state.registry
        self.agent = self.app.state.agent_engine
        self.dm = self.app.state.device_manager

    def test_android_tools_registered_and_exported_to_llms(self) -> None:
        names = {t["name"] for t in self.registry.list_tools()}
        self.assertIn("launch_app", names)
        self.assertIn("open_settings", names)
        self.assertIn("list_apps", names)

        for provider in ("gemini", "openai", "anthropic"):
            exported = self.registry.export_tools_for_provider(provider)
            exported_names = {
                (e.get("name") or (e.get("function") or {}).get("name"))
                for e in exported
            }
            self.assertIn("launch_app", exported_names)

    def test_planner_routes_open_commands_to_real_tools(self) -> None:
        s1 = self.agent.decompose_goal("Open Settings")
        self.assertEqual(s1[0]["tool_name"], "open_settings")

        s2 = self.agent.decompose_goal("Open Chrome")
        self.assertEqual(s2[0]["tool_name"], "launch_app")
        self.assertEqual(s2[0]["args"]["package_name"], "com.android.chrome")

        s3 = self.agent.decompose_goal("Open WhatsApp")
        self.assertEqual(s3[0]["tool_name"], "launch_app")
        self.assertEqual(s3[0]["args"]["package_name"], "com.whatsapp")

    def test_launch_app_offline_is_honest_never_fakes_success(self) -> None:
        res = self.registry.execute(
            "launch_app",
            {"package_name": "com.android.chrome", "app_name": "Chrome", "command_id": "cmd_off_1"},
        )
        self.assertFalse(res["ok"])
        self.assertEqual(res["status"], "device_offline")
        self.assertEqual(res["command_id"], "cmd_off_1")

    def test_dispatch_and_wait_correlates_real_command_result(self) -> None:
        async def _run():
            ws = _FakeWebSocket(
                self.dm.hub,
                {
                    "type": "command_result",
                    "status": "launched",
                    "ok": True,
                    "app_name": "Settings",
                    "package_name": "com.android.settings",
                    "executed_at": "2026-12-24T05:45:00Z",
                    "message": "Opened Android Settings (main).",
                },
            )
            self.dm.hub.set_connected("dev_test_pad", ws)
            res = await self.dm.hub.dispatch_and_wait(
                "dev_test_pad",
                "launch_app",
                {"package_name": "com.android.settings", "app_name": "Settings"},
                command_id="cmd_live_1",
                timeout=3.0,
            )
            return ws, res

        ws, res = asyncio.run(_run())
        self.assertEqual(len(ws.sent), 1)
        self.assertEqual(ws.sent[0]["type"], "launch_app")
        self.assertEqual(res["command_id"], "cmd_live_1")
        self.assertEqual(res["status"], "launched")
        self.assertTrue(res["ok"])
        self.assertEqual(res["app_name"], "Settings")

        diag = self.dm.hub.get_diagnostics()
        stages = [e["stage"] for e in diag]
        self.assertIn("command_sent", stages)
        self.assertIn("android_execution_result", stages)

    def test_safety_policy_blocks_banking_package_launch(self) -> None:
        res = self.registry.execute(
            "launch_app",
            {"package_name": "com.google.android.apps.nbu.paisa.user", "command_id": "cmd_blk_1"},
        )
        self.assertFalse(res["ok"])
        self.assertEqual(res["status"], "blocked")


if __name__ == "__main__":
    unittest.main()

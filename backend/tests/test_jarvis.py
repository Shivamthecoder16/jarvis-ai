"""Comprehensive automated test suite for JARVIS AI backend.

Covers:
1. All 6 initial tools (calculator, datetime, notes, tasks, web_research, file_analysis)
2. Three-tier permission controls (LOW auto, MEDIUM preview+approve, HIGH explicit confirm)
3. Complete tool invocation audit logging
4. SQLite memory persistence across database reloads
5. Error recovery retry & safe halt behavior
"""

from __future__ import annotations

import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.agent.execution import ExecutionEngine
from app.agent.memory import MemoryManager
from app.agent.permissions import PermissionManager
from app.agent.planner import TaskPlanner
from app.agent.reasoning import ReasoningEngine
from app.agent.recovery import ErrorRecoverySystem
from app.config import Settings
from app.database import Database
from app.tools import build_default_registry
from app.tools.calculator import evaluate_expression
from app.tools.datetime_tool import get_datetime_info
from app.tools.file_analysis import analyze_file_content
from app.tools.notes import NotesService
from app.tools.tasks import TasksService
from app.tools.web_research import run_web_research


def _build_stack(db_path: str):
    cfg = Settings(provider="demo", openai_api_key="", gemini_api_key="", db_path=db_path)
    db = Database(db_path)
    notes = NotesService(db)
    tasks = TasksService(db)
    memory = MemoryManager(db)
    registry = build_default_registry(db, notes, tasks, memory)
    permissions = PermissionManager(db)
    recovery = ErrorRecoverySystem(max_retries=2)
    planner = TaskPlanner()
    executor = ExecutionEngine(db, registry, permissions, recovery)
    reasoning = ReasoningEngine(cfg, db, memory, planner, executor)
    return db, notes, tasks, memory, registry, permissions, recovery, executor, reasoning


class TestTools(unittest.TestCase):
    def test_calculator_safe_eval(self) -> None:
        self.assertEqual(evaluate_expression({"expression": "(25 * 4) + sqrt(144)"})["result"], 112)
        self.assertEqual(evaluate_expression({"expression": "2^10"})["result"], 1024)
        with self.assertRaises(ValueError):
            evaluate_expression({"expression": "10 / 0"})
        with self.assertRaises(ValueError):
            evaluate_expression({"expression": "__import__('os').system('ls')"})

    def test_datetime_tool(self) -> None:
        info = get_datetime_info({"timezone": "IST", "offset_days": 1, "target_date": "2030-01-01"})
        self.assertEqual(info["timezone"], "IST")
        self.assertEqual(info["offset_days"], 1)
        self.assertIn("days_until_target", info)

    def test_file_analysis_formats(self) -> None:
        md = analyze_file_content("notes.md", "# Title\nHello world from JARVIS assistant.")
        self.assertEqual(md["structure"]["heading_count"], 1)
        self.assertEqual(md["word_count"], 6)

        csv_res = analyze_file_content("data.csv", "name,score\nAlice,95\nBob,88")
        self.assertEqual(csv_res["structure"]["row_count"], 2)
        self.assertEqual(csv_res["structure"]["columns"], ["name", "score"])

        js_res = analyze_file_content("app.json", '{"a": 1, "b": [2, 3]}')
        self.assertEqual(js_res["structure"]["key_count"], 2)

        py_res = analyze_file_content("demo.py", "class Agent:\n    def run(self):\n        pass\n")
        self.assertIn("run", py_res["structure"]["functions_detected"])
        self.assertIn("Agent", py_res["structure"]["classes_detected"])

        with self.assertRaises(ValueError):
            analyze_file_content("malware.exe", "binary")

    def test_web_research_honest_fallback(self) -> None:
        res = run_web_research({"query": "Python FastAPI"})
        self.assertIn("is_simulated", res)
        self.assertTrue(res["results"] or res["summary"])
        if res["is_simulated"]:
            self.assertEqual(res["source"], "simulated_offline_fallback")


class TestPermissionsAndLogging(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = os.path.join(self.tmpdir.name, "jarvis_test.db")
        (
            self.db,
            self.notes,
            self.tasks,
            self.memory,
            self.registry,
            self.permissions,
            self.recovery,
            self.executor,
            self.reasoning,
        ) = _build_stack(self.db_path)

    def tearDown(self) -> None:
        self.tmpdir.cleanup()

    def test_low_risk_auto_executes_and_logs(self) -> None:
        res = self.reasoning.handle_user_message("Calculate (15 * 6) + 10")
        self.assertEqual(res["status"], "completed")
        self.assertTrue(res["is_simulated"])
        self.assertEqual(len(res["pending_approvals"]), 0)
        timeline = self.executor.get_timeline()
        self.assertEqual(timeline[0]["tool_name"], "calculator")
        self.assertEqual(timeline[0]["status"], "succeeded")
        self.assertEqual(timeline[0]["result"]["result"], 100)

    def test_medium_risk_requires_approval(self) -> None:
        res = self.reasoning.handle_user_message("Create a note titled Sprint: Finish JARVIS tests")
        self.assertEqual(res["status"], "awaiting_approval")
        self.assertEqual(len(res["pending_approvals"]), 1)
        # Note must NOT exist before approval
        self.assertEqual(self.notes.list_notes()["count"], 0)

        apr_id = res["pending_approvals"][0]["id"]
        done = self.executor.resolve_approval(apr_id, "approve")
        self.assertEqual(done["status"], "executed")
        self.assertEqual(self.notes.list_notes()["count"], 1)

    def test_high_risk_requires_explicit_confirmation(self) -> None:
        note = self.notes.create_note("Temp Note", "Sensitive content")
        res = self.reasoning.handle_user_message(f"Delete note {note['id']}")
        self.assertEqual(res["status"], "awaiting_approval")
        apr = res["pending_approvals"][0]
        self.assertEqual(apr["risk_level"], "HIGH")

        # Attempting to approve WITHOUT explicit high-risk confirmation MUST fail
        with self.assertRaises(PermissionError):
            self.executor.resolve_approval(apr["id"], "approve", confirm_high_risk=False)
        self.assertEqual(self.notes.list_notes()["count"], 1)

        # Approving WITH explicit confirmation succeeds
        done = self.executor.resolve_approval(apr["id"], "approve", confirm_high_risk=True)
        self.assertEqual(done["status"], "executed")
        self.assertEqual(self.notes.list_notes()["count"], 0)

    def test_reject_approval_does_not_execute(self) -> None:
        res = self.reasoning.handle_user_message("Remind me to deploy prod (high priority)")
        apr = res["pending_approvals"][0]
        rejected = self.executor.resolve_approval(apr["id"], "reject", note="Not now")
        self.assertEqual(rejected["status"], "rejected")
        self.assertEqual(self.tasks.list_tasks()["count"], 0)


class TestMemoryPersistenceAndRecovery(unittest.TestCase):
    def test_memory_persists_across_instances(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "persist.db")
            _, notes, tasks, memory, *_ = _build_stack(db_path)
            pref = memory.save_memory("preference", "theme", "dark cyan")
            note = notes.create_note("Architecture", "Modular SQLite backend")
            task = tasks.create_task("Write tests", priority="high")
            tasks.complete_task(task["id"])

            # Re-open fresh instance pointing at the same SQLite file
            _, notes2, tasks2, memory2, *_ = _build_stack(db_path)
            overview = memory2.get_overview()
            self.assertEqual(overview["preferences"][0]["value"], "dark cyan")
            self.assertEqual(overview["notes"][0]["title"], "Architecture")
            self.assertEqual(overview["completed_tasks"][0]["id"], task["id"])

            # Update & delete
            updated = memory2.update_memory(pref["id"], value="cyan obsidian")
            self.assertEqual(updated["value"], "cyan obsidian")
            notes2.delete_note(note["id"])
            self.assertEqual(notes2.list_notes()["count"], 0)
            tasks2.delete_task(task["id"])
            self.assertEqual(tasks2.list_tasks()["count"], 0)

    def test_error_recovery_retries_transient(self) -> None:
        recovery = ErrorRecoverySystem(max_retries=2)
        calls = {"n": 0}

        def flaky():
            calls["n"] += 1
            if calls["n"] < 2:
                raise ConnectionError("temporary blip")
            return {"ok": True}

        ok, res, err, retries, note = recovery.execute_with_recovery(flaky, "flaky_tool")
        self.assertTrue(ok)
        self.assertEqual(res, {"ok": True})
        self.assertIsNone(err)
        self.assertEqual(retries, 1)
        self.assertIn("Recovered on retry #1", note or "")

        ok2, _, err2, retries2, note2 = recovery.execute_with_recovery(
            lambda: (_ for _ in ()).throw(ValueError("bad input")), "val_tool"
        )
        self.assertFalse(ok2)
        self.assertEqual(retries2, 0)
        self.assertIn("ValueError", err2 or "")
        self.assertIn("validation error", (note2 or "").lower())


if __name__ == "__main__":
    unittest.main(verbosity=2)

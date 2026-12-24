"""Tests for Phase 2A: SafetyPolicy, DAG validation, step execution, stop/cancel, and routing."""

from __future__ import annotations

import unittest

from app.agent.agent_engine import AutonomousAgentEngine, validate_dag_steps
from app.agent.execution import ExecutionEngine
from app.agent.memory import MemoryManager
from app.agent.permissions import PermissionManager
from app.agent.recovery import ErrorRecoverySystem
from app.agent.safety_policy import SafetyPolicy
from app.database import Database
from app.tools import build_default_registry
from app.tools.notes import NotesService
from app.tools.tasks import TasksService


def _make_engine():
    db = Database(":memory:")
    notes = NotesService(db)
    tasks = TasksService(db)
    memory = MemoryManager(db)
    registry = build_default_registry(db, notes, tasks, memory)
    permissions = PermissionManager(db)
    recovery = ErrorRecoverySystem(max_retries=1)
    executor = ExecutionEngine(db, registry, permissions, recovery)
    return AutonomousAgentEngine(db, executor), db


class TestPhase2ASafetyPolicy(unittest.TestCase):
    def test_blocks_unsafe_goals_and_packages(self) -> None:
        policy = SafetyPolicy()
        self.assertFalse(policy.check_text("Do a bank transfer of 5000 rupees").allowed)
        self.assertFalse(policy.check_text("Read OTP from SMS and extract password").allowed)
        self.assertFalse(policy.check_text("Bypass captcha on login page").allowed)
        self.assertFalse(policy.check_text("Run rm -rf / on system").allowed)
        self.assertFalse(
            policy.check_step("Open app", "open_app", {"package_name": "com.phonepe.app"}).allowed
        )
        self.assertTrue(policy.check_text("Check current time then calculate 12 * 8").allowed)


class TestPhase2ADagAndEngine(unittest.TestCase):
    def test_dag_validation_rejects_cycles_and_unknown_deps(self) -> None:
        with self.assertRaises(ValueError):
            validate_dag_steps(
                [
                    {"id": "a", "title": "A", "tool_name": "calculator", "depends_on": ["b"]},
                    {"id": "b", "title": "B", "tool_name": "calculator", "depends_on": ["a"]},
                ]
            )
        with self.assertRaises(ValueError):
            validate_dag_steps(
                [{"id": "a", "title": "A", "tool_name": "calculator", "depends_on": ["missing"]}]
            )

    def test_executes_dag_in_order_and_verifies(self) -> None:
        engine, _ = _make_engine()
        goal = engine.create_goal(
            goal="Calculate then check time",
            steps=[
                {"id": "s1", "title": "Calc", "tool_name": "calculator", "args": {"expression": "15 * 4"}, "depends_on": []},
                {"id": "s2", "title": "Time", "tool_name": "datetime", "args": {"timezone": "UTC"}, "depends_on": ["s1"]},
            ],
        )
        self.assertEqual(goal["status"], "planned")
        g1 = engine.execute_next_step(goal["id"])
        self.assertEqual(g1["steps"][0]["status"], "completed")
        self.assertEqual(g1["steps"][0]["result"]["result"], 60)
        self.assertTrue(g1["steps"][0]["verification"]["passed"])
        self.assertEqual(g1["steps"][1]["status"], "pending")

        g2 = engine.execute_next_step(goal["id"])
        self.assertEqual(g2["status"], "completed")
        self.assertEqual(g2["steps"][1]["status"], "completed")

    def test_dependent_step_skipped_on_failure(self) -> None:
        engine, _ = _make_engine()
        goal = engine.create_goal(
            goal="Bad calc then time",
            steps=[
                {"id": "s1", "title": "Bad", "tool_name": "calculator", "args": {"expression": "1 / 0"}, "depends_on": []},
                {"id": "s2", "title": "Time", "tool_name": "datetime", "args": {"timezone": "UTC"}, "depends_on": ["s1"]},
            ],
        )
        g1 = engine.execute_next_step(goal["id"])
        self.assertEqual(g1["steps"][0]["status"], "failed")
        g2 = engine.execute_next_step(goal["id"])
        self.assertEqual(g2["steps"][1]["status"], "skipped")
        self.assertEqual(g2["status"], "failed")

    def test_stop_goal_cancels_immediately(self) -> None:
        engine, _ = _make_engine()
        goal = engine.create_goal(
            goal="Multi-step stop test",
            steps=[
                {"id": "s1", "title": "Calc", "tool_name": "calculator", "args": {"expression": "2+2"}},
                {"id": "s2", "title": "Time", "tool_name": "datetime", "args": {"timezone": "UTC"}, "depends_on": ["s1"]},
            ],
        )
        stopped = engine.stop_goal(goal["id"])
        self.assertEqual(stopped["status"], "cancelled")
        self.assertTrue(stopped["cancel_requested"])
        self.assertEqual([s["status"] for s in stopped["steps"]], ["cancelled", "cancelled"])

        after = engine.execute_next_step(goal["id"])
        self.assertEqual(after["status"], "cancelled")

    def test_unsafe_goal_blocked_and_persisted(self) -> None:
        engine, _ = _make_engine()
        with self.assertRaises(PermissionError):
            engine.create_goal(goal="Send money via UPI pay right now")
        goals = engine.list_goals()
        self.assertEqual(len(goals), 1)
        self.assertEqual(goals[0]["status"], "blocked")

    def test_model_routing_persists(self) -> None:
        engine, _ = _make_engine()
        res = engine.set_model_route("reasoning")
        self.assertEqual(res["route"], "reasoning")
        self.assertEqual(engine.resolve_model_route()["route"], "reasoning")
        with self.assertRaises(ValueError):
            engine.set_model_route("invalid_route")


if __name__ == "__main__":
    unittest.main()

"""Unit tests for Phases 4 and 6: media generation adapters/jobs and bounded goal replanning."""

from __future__ import annotations

import unittest

from app.agent.agent_engine import AutonomousAgentEngine
from app.agent.execution import ExecutionEngine
from app.agent.media_providers import MediaGenerationService
from app.agent.memory import MemoryManager
from app.agent.permissions import PermissionManager
from app.agent.recovery import ErrorRecoverySystem
from app.database import Database
from app.main import create_app
from app.tools import build_default_registry
from app.tools.notes import NotesService
from app.tools.tasks import TasksService


def _make_engine():
    db = Database(":memory:")
    notes = NotesService(db)
    tasks = TasksService(db)
    memory = MemoryManager(db)
    registry = build_default_registry(db, notes, tasks, memory)
    executor = ExecutionEngine(db, registry, PermissionManager(db), ErrorRecoverySystem(max_retries=1))
    return AutonomousAgentEngine(db, executor, max_replans=2)


class TestPhases4To6(unittest.TestCase):
    def test_media_generation_service_is_honest(self) -> None:
        svc = MediaGenerationService()
        caps = svc.capabilities()
        self.assertIn("image_generation", caps)
        self.assertFalse(caps["video_generation"]["available"])

        img = svc.generate_image("Minimalist desk setup", aspect_ratio="16:9")
        self.assertFalse(img["ok"])
        self.assertFalse(img["is_simulated"])
        self.assertIn(img["status"], ("provider_not_configured", "adapter_not_enabled"))

        vid = svc.create_video_job("Sunset timelapse", aspect_ratio="16:9", duration_seconds=6)
        self.assertEqual(vid["status"], "provider_not_configured")
        self.assertFalse(vid["is_simulated"])
        self.assertIsNotNone(svc.get_video_job(vid["id"]))

    def test_goal_replan_resets_failed_steps_and_enforces_bound(self) -> None:
        engine = _make_engine()
        goal = engine.create_goal(
            goal="Bad calc then check time",
            steps=[
                {"id": "s1", "title": "Bad", "tool_name": "calculator", "args": {"expression": "1 / 0"}},
                {"id": "s2", "title": "Time", "tool_name": "datetime", "args": {"timezone": "UTC"}, "depends_on": ["s1"]},
            ],
        )
        engine.execute_next_step(goal["id"])
        g_fail = engine.execute_next_step(goal["id"])
        self.assertEqual(g_fail["status"], "failed")

        r1 = engine.replan_goal(goal["id"])
        self.assertEqual(r1["replan_count"], 1)
        self.assertEqual([s["status"] for s in r1["steps"]], ["pending", "pending"])

        engine.replan_goal(goal["id"])
        with self.assertRaises(PermissionError):
            engine.replan_goal(goal["id"])

    def test_new_routes_registered_in_openapi(self) -> None:
        app = create_app(db_path=":memory:")
        paths = app.openapi()["paths"]
        self.assertIn("/api/agent/goals/{goal_id}/replan", paths)
        self.assertIn("/api/media/capabilities", paths)
        self.assertIn("/api/media/video/generate", paths)
        self.assertIn("/api/media/video/{job_id}", paths)


if __name__ == "__main__":
    unittest.main()

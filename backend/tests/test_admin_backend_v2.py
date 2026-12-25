"""Tests for Backend 2.0 Admin Panel RBAC, migrations, model registry, usage tracking, and health."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

from fastapi import HTTPException

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.config import Settings
from app.main import create_app


def _iter_routes(routes):
    for r in routes:
        if hasattr(r, "original_router"):
            yield from _iter_routes(r.original_router.routes)
        else:
            yield r


def _find_route(app, path: str, method: str = "GET"):
    for r in _iter_routes(app.routes):
        if getattr(r, "path", None) == path and method in (getattr(r, "methods", None) or set()):
            return r.endpoint
    raise AssertionError(f"Route {method} {path} not found")


class TestAdminBackendV2(unittest.TestCase):
    def setUp(self) -> None:
        self.td = tempfile.TemporaryDirectory()
        self.db_path = str(Path(self.td.name) / "jarvis_v2.db")
        self.cfg = Settings(provider="demo", gemini_api_key="sk-secret-must-never-leak")
        self.app = create_app(app_settings=self.cfg, db_path=self.db_path)
        self.multi_user = self.app.state.multi_user
        self.admin_service = self.app.state.admin_service

        # Register two users
        self.admin_reg = self.multi_user.register("admin@test.local", "AdminPass!123", "Admin")
        self.user_reg = self.multi_user.register("user@test.local", "UserPass!123", "Regular User")
        self.admin_token = self.admin_reg["session"]["access_token"]
        self.user_token = self.user_reg["session"]["access_token"]
        self.admin_id = self.admin_reg["user"]["id"]
        self.user_id = self.user_reg["user"]["id"]

    def tearDown(self) -> None:
        self.td.cleanup()

    def test_unauthenticated_and_non_admin_blocked(self) -> None:
        overview_ep = _find_route(self.app, "/api/admin/overview", "GET")
        with self.assertRaises(HTTPException) as ctx1:
            overview_ep(authorization=None)
        self.assertEqual(ctx1.exception.status_code, 401)

        with self.assertRaises(HTTPException) as ctx2:
            overview_ep(authorization=f"Bearer {self.user_token}")
        self.assertEqual(ctx2.exception.status_code, 403)

    def test_bootstrap_locks_after_first_admin(self) -> None:
        bs_status = _find_route(self.app, "/api/admin/bootstrap-status", "GET")
        bs_post = _find_route(self.app, "/api/admin/bootstrap", "POST")

        self.assertFalse(bs_status()["admin_exists"])
        res = bs_post(payload={}, authorization=f"Bearer {self.admin_token}")
        self.assertTrue(res["ok"])
        self.assertEqual(res["role"], "admin")
        self.assertTrue(bs_status()["admin_exists"])

        # Second bootstrap attempt MUST fail (no superuser backdoor)
        with self.assertRaises(HTTPException) as ctx:
            bs_post(payload={}, authorization=f"Bearer {self.user_token}")
        self.assertEqual(ctx.exception.status_code, 403)

    def test_overview_models_tools_health_audit_and_secret_masking(self) -> None:
        self.admin_service.bootstrap_first_admin(self.admin_id, "admin@test.local")
        auth = f"Bearer {self.admin_token}"

        # Seed usage record
        self.app.state.db.log_usage("POST", "/api/chat/stream", 200, 145.5, user_id=self.user_id)
        self.app.state.db.log_usage("POST", "/api/chat/stream", 500, 210.0, user_id=self.user_id)

        ov = _find_route(self.app, "/api/admin/overview", "GET")(authorization=auth)
        self.assertEqual(ov["total_accounts"], 2)
        self.assertEqual(ov["total_ai_requests"], 2)
        self.assertEqual(ov["api_errors"], 1)

        # Model registry never leaks real API key
        models_res = _find_route(self.app, "/api/admin/models", "GET")(authorization=auth)
        self.assertGreaterEqual(len(models_res["models"]), 1)
        self.assertNotIn("sk-secret-must-never-leak", str(models_res))

        # CRUD model config
        created = _find_route(self.app, "/api/admin/models", "POST")(
            payload={"provider": "gemini", "model_id": "gemini-test-model", "display_name": "Test Model"},
            authorization=auth,
        )
        pk = created["id"]
        _find_route(self.app, "/api/admin/models/{model_pk}", "DELETE")(model_pk=pk, authorization=auth)

        # Cannot suspend self
        with self.assertRaises(HTTPException) as ctx_self:
            _find_route(self.app, "/api/admin/users/{user_id}/status", "PATCH")(
                user_id=self.admin_id, payload={"status": "suspended"}, authorization=auth
            )
        self.assertEqual(ctx_self.exception.status_code, 400)

        # Can suspend regular user & revokes session
        upd = _find_route(self.app, "/api/admin/users/{user_id}/status", "PATCH")(
            user_id=self.user_id, payload={"status": "suspended"}, authorization=auth
        )
        self.assertEqual(upd["status"], "suspended")

        # Tools, usage, health, audit logs all return real data
        tools = _find_route(self.app, "/api/admin/tools", "GET")(authorization=auth)
        self.assertGreater(len(tools["tools"]), 0)

        usage = _find_route(self.app, "/api/admin/usage", "GET")(authorization=auth)
        self.assertEqual(usage["total_requests"], 2)

        health = _find_route(self.app, "/api/admin/health", "GET")(authorization=auth)
        self.assertEqual(health["database"]["status"], "ok")
        self.assertNotIn("sk-secret-must-never-leak", str(health))

        audit = _find_route(self.app, "/api/admin/audit-logs", "GET")(action="", authorization=auth)
        self.assertGreater(len(audit["logs"]), 0)

        # Admin HTML route exists
        admin_page = _find_route(self.app, "/admin", "GET")
        self.assertTrue(str(admin_page().path).endswith("admin.html"))


if __name__ == "__main__":
    unittest.main()

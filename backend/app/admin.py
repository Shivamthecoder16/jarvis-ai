"""Backend 2.0 Admin Service and RBAC-protected /api/admin/* router.

Security invariants:
- No universal superuser backdoor.
- Every /api/admin/* route (except bootstrap-status and one-time bootstrap when 0 admins exist)
  requires a valid session token belonging to a user with users.role == 'admin'.
- Never returns API keys, password hashes, session tokens, or private user conversation bodies.
- Never silently executes commands on users' devices from admin monitoring endpoints.
"""

from __future__ import annotations

import json
import os
import time
import uuid
from typing import Any

from fastapi import APIRouter, Header, HTTPException, Query

from app.auth import MultiUserService
from app.config import Settings
from app.database import Database, utc_now_iso

_PROCESS_START_MONOTONIC = time.monotonic()
_PROCESS_START_ISO = utc_now_iso()

_SAFE_SETTINGS_KEYS = {
    "active_provider",
    "voice_enabled",
    "auto_speak",
    "timezone",
    "registration_enabled",
    "daily_free_limit",
}


class AdminService:
    """Business logic for JARVIS Backend 2.0 Admin Panel (all backed by real DB queries)."""

    def __init__(
        self,
        db: Database,
        cfg: Settings,
        multi_user: MultiUserService,
        device_manager: Any,
        registry: Any,
    ) -> None:
        self.db = db
        self.cfg = cfg
        self.multi_user = multi_user
        self.device_manager = device_manager
        self.registry = registry

    def _safe_count(self, conn: Any, sql: str, params: tuple[Any, ...] = ()) -> int:
        try:
            row = conn.execute(sql, params).fetchone()
            return int(row["c"]) if row else 0
        except Exception:
            return 0

    def has_any_admin(self) -> bool:
        with self.db.connect() as conn:
            return self._safe_count(conn, "SELECT COUNT(*) AS c FROM users WHERE role = 'admin' AND status = 'active'") > 0

    def get_user_role(self, user_id: str) -> str:
        with self.db.connect() as conn:
            try:
                row = conn.execute("SELECT role FROM users WHERE id = ?", (user_id,)).fetchone()
                return str(row["role"]) if row and row["role"] else "user"
            except Exception:
                return "user"

    def bootstrap_first_admin(self, user_id: str, email: str, provided_token: str = "") -> dict[str, Any]:
        if self.has_any_admin():
            raise PermissionError("An active admin account already exists. Bootstrap is locked.")
        required_token = os.environ.get("ADMIN_BOOTSTRAP_TOKEN", "").strip()
        if required_token and provided_token.strip() != required_token:
            raise PermissionError("Invalid bootstrap token.")
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute("UPDATE users SET role = 'admin', updated_at = ? WHERE id = ?", (now, user_id))
        self.multi_user.log_activity(
            owner_user_id=user_id,
            actor_type="admin",
            actor_id=user_id,
            action="admin.bootstrap",
            resource_type="user",
            resource_id=user_id,
            metadata={"email": email},
        )
        return {"ok": True, "user_id": user_id, "role": "admin"}

    def get_overview(self) -> dict[str, Any]:
        with self.db.connect() as conn:
            total_users = self._safe_count(conn, "SELECT COUNT(*) AS c FROM users WHERE status != 'deleted'")
            active_users = self._safe_count(conn, "SELECT COUNT(*) AS c FROM users WHERE status = 'active'")
            legacy_devices = self._safe_count(conn, "SELECT COUNT(*) AS c FROM devices WHERE status = 'active'")
            user_devices = self._safe_count(conn, "SELECT COUNT(*) AS c FROM user_devices WHERE status = 'active'")
            total_ai_requests = self._safe_count(
                conn,
                "SELECT COUNT(*) AS c FROM usage_records WHERE route LIKE '/api/chat%' OR route LIKE '/api/agent%'",
            )
            api_errors = self._safe_count(conn, "SELECT COUNT(*) AS c FROM usage_records WHERE is_error = 1")
            total_requests = self._safe_count(conn, "SELECT COUNT(*) AS c FROM usage_records")
            tasks_completed = self._safe_count(
                conn, "SELECT COUNT(*) AS c FROM agent_goals WHERE status = 'completed'"
            )
            tasks_failed = self._safe_count(
                conn, "SELECT COUNT(*) AS c FROM agent_goals WHERE status IN ('failed', 'blocked')"
            )
            tasks_active = self._safe_count(
                conn, "SELECT COUNT(*) AS c FROM agent_goals WHERE status IN ('planned', 'running', 'waiting_approval')"
            )
            pending_approvals = self._safe_count(
                conn, "SELECT COUNT(*) AS c FROM approvals WHERE status = 'pending'"
            )
            avg_row = None
            try:
                avg_row = conn.execute("SELECT AVG(latency_ms) AS avg_ms FROM usage_records").fetchone()
            except Exception:
                avg_row = None
            avg_latency_ms = round(float(avg_row["avg_ms"]), 1) if (avg_row and avg_row["avg_ms"] is not None) else 0.0

        online_ids = []
        if self.device_manager is not None and hasattr(self.device_manager, "hub"):
            online_ids = list(self.device_manager.hub.get_online_device_ids())

        uptime_seconds = int(time.monotonic() - _PROCESS_START_MONOTONIC)
        return {
            "total_accounts": total_users,
            "active_accounts": active_users,
            "paired_devices": legacy_devices + user_devices,
            "online_devices": len(online_ids),
            "total_ai_requests": total_ai_requests,
            "total_api_requests": total_requests,
            "api_errors": api_errors,
            "error_rate_pct": round((api_errors / total_requests) * 100.0, 2) if total_requests else 0.0,
            "avg_latency_ms": avg_latency_ms,
            "agent_tasks_completed": tasks_completed,
            "agent_tasks_failed": tasks_failed,
            "agent_tasks_active": tasks_active,
            "pending_approvals": pending_approvals,
            "uptime_seconds": uptime_seconds,
            "started_at": _PROCESS_START_ISO,
            "health": "healthy",
        }

    def list_users(self, query: str = "", limit: int = 100) -> list[dict[str, Any]]:
        q = f"%{query.strip().lower()}%"
        with self.db.connect() as conn:
            if query.strip():
                rows = conn.execute(
                    """
                    SELECT id, email, display_name, email_verified, status, role, created_at, updated_at
                    FROM users
                    WHERE LOWER(email) LIKE ? OR LOWER(display_name) LIKE ?
                    ORDER BY created_at DESC LIMIT ?
                    """,
                    (q, q, limit),
                ).fetchall()
            else:
                rows = conn.execute(
                    """
                    SELECT id, email, display_name, email_verified, status, role, created_at, updated_at
                    FROM users ORDER BY created_at DESC LIMIT ?
                    """,
                    (limit,),
                ).fetchall()
            out: list[dict[str, Any]] = []
            for r in rows:
                uid = r["id"]
                dev_count = self._safe_count(
                    conn, "SELECT COUNT(*) AS c FROM user_devices WHERE owner_user_id = ? AND status = 'active'", (uid,)
                )
                out.append({
                    "id": uid,
                    "email": r["email"],
                    "display_name": r["display_name"],
                    "role": r["role"] or "user",
                    "status": r["status"],
                    "email_verified": bool(r["email_verified"]),
                    "device_count": dev_count,
                    "created_at": r["created_at"],
                    "updated_at": r["updated_at"],
                })
            return out

    def set_user_status(self, admin_id: str, target_user_id: str, status: str) -> dict[str, Any]:
        if status not in ("active", "suspended"):
            raise ValueError("Status must be 'active' or 'suspended'.")
        if admin_id == target_user_id and status != "active":
            raise ValueError("You cannot suspend your own admin account.")
        now = utc_now_iso()
        with self.db.connect() as conn:
            row = conn.execute("SELECT id, email FROM users WHERE id = ?", (target_user_id,)).fetchone()
            if not row:
                raise KeyError("User not found.")
            conn.execute("UPDATE users SET status = ?, updated_at = ? WHERE id = ?", (status, now, target_user_id))
            if status == "suspended":
                conn.execute("UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL", (now, target_user_id))
        self.multi_user.log_activity(
            owner_user_id=admin_id,
            actor_type="admin",
            actor_id=admin_id,
            action=f"admin.user.{status}",
            resource_type="user",
            resource_id=target_user_id,
        )
        return {"ok": True, "user_id": target_user_id, "status": status}

    def set_user_role(self, admin_id: str, target_user_id: str, role: str) -> dict[str, Any]:
        allowed_roles = ("user", "tester", "manager")
        clean_role = (role or "").strip().lower()
        if clean_role == "admin":
            raise ValueError("Nobody can be promoted to admin. Allowed roles: user, tester, manager.")
        if clean_role not in allowed_roles:
            raise ValueError("Role must be one of: user, tester, manager.")
        now = utc_now_iso()
        with self.db.connect() as conn:
            row = conn.execute("SELECT id, email, role FROM users WHERE id = ?", (target_user_id,)).fetchone()
            if not row:
                raise KeyError("User not found.")
            current_role = str(row["role"] or "user").strip().lower()
            if current_role == "admin":
                raise ValueError("Admin account role cannot be modified.")
            conn.execute("UPDATE users SET role = ?, updated_at = ? WHERE id = ?", (clean_role, now, target_user_id))
        self.multi_user.log_activity(
            owner_user_id=admin_id,
            actor_type="admin",
            actor_id=admin_id,
            action=f"admin.user.role.{clean_role}",
            resource_type="user",
            resource_id=target_user_id,
            metadata={"previous_role": current_role, "new_role": clean_role},
        )
        return {"ok": True, "user_id": target_user_id, "role": clean_role}

    def list_devices(self) -> list[dict[str, Any]]:
        online_set = set()
        if self.device_manager is not None and hasattr(self.device_manager, "hub"):
            online_set = set(self.device_manager.hub.get_online_device_ids())
        items: list[dict[str, Any]] = []
        with self.db.connect() as conn:
            try:
                for r in conn.execute(
                    "SELECT id, owner_user_id, name, platform, model, android_version, status, last_active_at, created_at FROM user_devices ORDER BY last_active_at DESC LIMIT 200"
                ).fetchall():
                    items.append({
                        "id": r["id"],
                        "owner_user_id": r["owner_user_id"],
                        "name": r["name"],
                        "platform": r["platform"],
                        "model": r["model"],
                        "android_version": r["android_version"],
                        "status": r["status"],
                        "online": r["id"] in online_set,
                        "last_active_at": r["last_active_at"],
                        "source": "user_devices",
                    })
            except Exception:
                pass
            try:
                for r in conn.execute(
                    "SELECT id, name, platform, model, os_version, status, last_seen_at, created_at FROM devices ORDER BY last_seen_at DESC LIMIT 200"
                ).fetchall():
                    items.append({
                        "id": r["id"],
                        "owner_user_id": "",
                        "name": r["name"],
                        "platform": r["platform"],
                        "model": r["model"],
                        "android_version": r["os_version"],
                        "status": r["status"],
                        "online": r["id"] in online_set,
                        "last_active_at": r["last_seen_at"],
                        "source": "devices",
                    })
            except Exception:
                pass
        return items

    def revoke_device(self, admin_id: str, device_id: str) -> dict[str, Any]:
        now = utc_now_iso()
        updated = False
        with self.db.connect() as conn:
            cur1 = conn.execute("UPDATE user_devices SET status = 'revoked', revoked_at = ? WHERE id = ?", (now, device_id))
            cur2 = conn.execute("UPDATE device_tokens SET revoked_at = ? WHERE device_id = ? AND revoked_at IS NULL", (now, device_id))
            if (cur1.rowcount or 0) > 0 or (cur2.rowcount or 0) > 0:
                updated = True
            try:
                cur3 = conn.execute("UPDATE devices SET status = 'revoked' WHERE id = ?", (device_id,))
                if (cur3.rowcount or 0) > 0:
                    updated = True
            except Exception:
                pass
        if not updated:
            raise KeyError("Device not found.")
        self.multi_user.log_activity(
            owner_user_id=admin_id,
            actor_type="admin",
            actor_id=admin_id,
            action="admin.device.revoked",
            resource_type="device",
            resource_id=device_id,
        )
        return {"ok": True, "device_id": device_id, "status": "revoked"}

    def list_models(self) -> list[dict[str, Any]]:
        has_gemini_key = bool((self.cfg.gemini_api_key or "").strip())
        has_openai_key = bool((os.environ.get("OPENAI_API_KEY") or "").strip())
        has_anthropic_key = bool((os.environ.get("ANTHROPIC_API_KEY") or "").strip())
        key_state = {
            "gemini": "configured (server key masked)" if has_gemini_key else "missing key",
            "openai": "configured (server key masked)" if has_openai_key else "missing key",
            "anthropic": "configured (server key masked)" if has_anthropic_key else "missing key",
            "demo": "local simulated fallback",
        }
        with self.db.connect() as conn:
            rows = conn.execute(
                "SELECT id, provider, model_id, display_name, capabilities_json, is_default, is_enabled, verified_status, last_verified_at, updated_at FROM model_configs ORDER BY is_default DESC, display_name ASC"
            ).fetchall()
            out = []
            for r in rows:
                try:
                    caps = json.loads(r["capabilities_json"] or "[]")
                except Exception:
                    caps = []
                prov = str(r["provider"]).lower()
                out.append({
                    "id": r["id"],
                    "provider": prov,
                    "model_id": r["model_id"],
                    "display_name": r["display_name"],
                    "capabilities": caps,
                    "is_default": bool(r["is_default"]),
                    "is_enabled": bool(r["is_enabled"]),
                    "verified_status": r["verified_status"],
                    "credential_status": key_state.get(prov, "not configured"),
                    "last_verified_at": r["last_verified_at"],
                    "updated_at": r["updated_at"],
                })
            return out

    def upsert_model(self, admin_id: str, payload: dict[str, Any], model_pk: str | None = None) -> dict[str, Any]:
        provider = str(payload.get("provider", "")).strip().lower()
        model_id = str(payload.get("model_id", "")).strip()
        display_name = str(payload.get("display_name", model_id)).strip()
        if not provider or not model_id:
            raise ValueError("Both 'provider' and 'model_id' are required.")
        caps = payload.get("capabilities", ["chat"])
        if not isinstance(caps, list):
            caps = ["chat"]
        is_default = 1 if payload.get("is_default") else 0
        is_enabled = 0 if payload.get("is_enabled") is False else 1
        pk = model_pk or f"mdl_{uuid.uuid4().hex[:10]}"
        now = utc_now_iso()
        with self.db.connect() as conn:
            if is_default:
                conn.execute("UPDATE model_configs SET is_default = 0")
            if model_pk:
                cur = conn.execute(
                    """
                    UPDATE model_configs
                    SET provider=?, model_id=?, display_name=?, capabilities_json=?, is_default=?, is_enabled=?, updated_at=?
                    WHERE id=?
                    """,
                    (provider, model_id, display_name, json.dumps(caps), is_default, is_enabled, now, model_pk),
                )
                if (cur.rowcount or 0) == 0:
                    raise KeyError("Model config not found.")
            else:
                conn.execute(
                    """
                    INSERT INTO model_configs
                    (id, provider, model_id, display_name, capabilities_json, is_default, is_enabled, verified_status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'unverified', ?, ?)
                    """,
                    (pk, provider, model_id, display_name, json.dumps(caps), is_default, is_enabled, now, now),
                )
        self.multi_user.log_activity(
            owner_user_id=admin_id,
            actor_type="admin",
            actor_id=admin_id,
            action="admin.model.saved",
            resource_type="model_config",
            resource_id=pk,
            metadata={"provider": provider, "model_id": model_id},
        )
        return {"ok": True, "id": pk}

    def delete_model(self, admin_id: str, model_pk: str) -> dict[str, Any]:
        with self.db.connect() as conn:
            cur = conn.execute("DELETE FROM model_configs WHERE id = ?", (model_pk,))
            if (cur.rowcount or 0) == 0:
                raise KeyError("Model config not found.")
        self.multi_user.log_activity(
            owner_user_id=admin_id,
            actor_type="admin",
            actor_id=admin_id,
            action="admin.model.deleted",
            resource_type="model_config",
            resource_id=model_pk,
        )
        return {"ok": True, "id": model_pk}

    def list_agent_tasks(self, limit: int = 100) -> list[dict[str, Any]]:
        out: list[dict[str, Any]] = []
        with self.db.connect() as conn:
            try:
                rows = conn.execute(
                    "SELECT id, goal, status, provider, model, summary, created_at, updated_at FROM agent_goals ORDER BY created_at DESC LIMIT ?",
                    (limit,),
                ).fetchall()
                for r in rows:
                    out.append({
                        "id": r["id"],
                        "goal": r["goal"],
                        "status": r["status"],
                        "provider": r["provider"],
                        "model": r["model"],
                        "summary": r["summary"],
                        "created_at": r["created_at"],
                        "updated_at": r["updated_at"],
                    })
            except Exception:
                pass
        return out

    def get_agent_task_detail(self, goal_id: str) -> dict[str, Any]:
        with self.db.connect() as conn:
            g = conn.execute("SELECT * FROM agent_goals WHERE id = ?", (goal_id,)).fetchone()
            if not g:
                raise KeyError("Agent task not found.")
            steps = conn.execute(
                "SELECT id, step_order, title, tool_name, status, result_json, error, started_at, finished_at FROM agent_steps WHERE goal_id = ? ORDER BY step_order ASC",
                (goal_id,),
            ).fetchall()
            return {
                "id": g["id"],
                "goal": g["goal"],
                "status": g["status"],
                "provider": g["provider"],
                "model": g["model"],
                "summary": g["summary"],
                "created_at": g["created_at"],
                "updated_at": g["updated_at"],
                "steps": [
                    {
                        "id": s["id"],
                        "step_order": s["step_order"],
                        "title": s["title"],
                        "tool_name": s["tool_name"],
                        "status": s["status"],
                        "error": s["error"],
                        "started_at": s["started_at"],
                        "finished_at": s["finished_at"],
                    }
                    for s in steps
                ],
            }

    def cancel_agent_task(self, admin_id: str, goal_id: str) -> dict[str, Any]:
        now = utc_now_iso()
        with self.db.connect() as conn:
            cur = conn.execute(
                "UPDATE agent_goals SET status = 'cancelled', updated_at = ? WHERE id = ? AND status IN ('planned','running','waiting_approval')",
                (now, goal_id),
            )
            if (cur.rowcount or 0) == 0:
                raise KeyError("Active agent task not found.")
        self.multi_user.log_activity(
            owner_user_id=admin_id,
            actor_type="admin",
            actor_id=admin_id,
            action="admin.agent.cancelled",
            resource_type="agent_goal",
            resource_id=goal_id,
        )
        return {"ok": True, "goal_id": goal_id, "status": "cancelled"}

    def list_tools_with_stats(self) -> list[dict[str, Any]]:
        counts: dict[str, dict[str, int]] = {}
        with self.db.connect() as conn:
            try:
                rows = conn.execute(
                    "SELECT tool_name, status, COUNT(*) AS c FROM tool_invocations GROUP BY tool_name, status"
                ).fetchall()
                for r in rows:
                    t = str(r["tool_name"])
                    st = str(r["status"]).lower()
                    bucket = counts.setdefault(t, {"total": 0, "errors": 0})
                    bucket["total"] += int(r["c"])
                    if st in ("error", "failed", "blocked"):
                        bucket["errors"] += int(r["c"])
            except Exception:
                pass
        tools_meta = self.registry.list_tools() if self.registry is not None else []
        out = []
        for t in tools_meta:
            name = t.get("name", "")
            stat = counts.get(name, {"total": 0, "errors": 0})
            out.append({
                "name": name,
                "category": t.get("category", "General"),
                "description": t.get("description", ""),
                "risk_level": t.get("risk_level", "LOW"),
                "enabled": bool(t.get("enabled", True)),
                "parameters": t.get("parameters", {}),
                "invocations": stat["total"],
                "errors": stat["errors"],
            })
        return out

    def list_approvals(self, limit: int = 100) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            try:
                rows = conn.execute(
                    "SELECT id, tool_name, risk_level, status, summary, created_at, decided_at FROM approvals ORDER BY created_at DESC LIMIT ?",
                    (limit,),
                ).fetchall()
                return [dict(r) for r in rows]
            except Exception:
                return []

    def get_usage_analytics(self, limit_routes: int = 15) -> dict[str, Any]:
        with self.db.connect() as conn:
            total = self._safe_count(conn, "SELECT COUNT(*) AS c FROM usage_records")
            errors = self._safe_count(conn, "SELECT COUNT(*) AS c FROM usage_records WHERE is_error = 1")
            by_route: list[dict[str, Any]] = []
            by_day: list[dict[str, Any]] = []
            try:
                for r in conn.execute(
                    """
                    SELECT route, COUNT(*) AS hits, SUM(is_error) AS errs, AVG(latency_ms) AS avg_ms
                    FROM usage_records
                    GROUP BY route
                    ORDER BY hits DESC
                    LIMIT ?
                    """,
                    (limit_routes,),
                ).fetchall():
                    by_route.append({
                        "route": r["route"],
                        "hits": int(r["hits"]),
                        "errors": int(r["errs"] or 0),
                        "avg_latency_ms": round(float(r["avg_ms"] or 0), 1),
                    })
                for r in conn.execute(
                    """
                    SELECT SUBSTR(created_at, 1, 10) AS day, COUNT(*) AS hits, SUM(is_error) AS errs
                    FROM usage_records
                    GROUP BY day
                    ORDER BY day DESC
                    LIMIT 14
                    """
                ).fetchall():
                    by_day.append({"day": r["day"], "hits": int(r["hits"]), "errors": int(r["errs"] or 0)})
            except Exception:
                pass
        return {
            "total_requests": total,
            "total_errors": errors,
            "error_rate_pct": round((errors / total) * 100.0, 2) if total else 0.0,
            "by_route": by_route,
            "by_day": list(reversed(by_day)),
        }

    def get_system_health(self) -> dict[str, Any]:
        t0 = time.monotonic()
        db_ok = False
        db_latency_ms = 0.0
        try:
            with self.db.connect() as conn:
                conn.execute("SELECT 1 AS ok").fetchone()
            db_ok = True
            db_latency_ms = round((time.monotonic() - t0) * 1000.0, 2)
        except Exception:
            db_ok = False

        online_devices = 0
        if self.device_manager is not None and hasattr(self.device_manager, "hub"):
            online_devices = len(self.device_manager.hub.get_online_device_ids())

        db_url = os.environ.get("DATABASE_URL", "").strip()
        is_pg = db_url.startswith(("postgres://", "postgresql://"))
        has_gemini_key = bool((self.cfg.gemini_api_key or "").strip())

        return {
            "fastapi": {"status": "ok", "uptime_seconds": int(time.monotonic() - _PROCESS_START_MONOTONIC)},
            "database": {
                "status": "ok" if db_ok else "error",
                "engine": "postgresql" if is_pg else "sqlite",
                "latency_ms": db_latency_ms,
                "persistent_cloud": is_pg,
            },
            "websocket_hub": {"status": "ok", "online_devices": online_devices},
            "ai_provider": {
                "provider": self.cfg.provider,
                "model": self.cfg.gemini_model,
                "server_key_configured": has_gemini_key,
                "status": "configured_unverified" if has_gemini_key else "demo_only",
            },
            "timestamp": utc_now_iso(),
        }

    def list_audit_logs(self, action_filter: str = "", limit: int = 100) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            try:
                if action_filter.strip():
                    like = f"%{action_filter.strip().lower()}%"
                    rows = conn.execute(
                        "SELECT id, owner_user_id, actor_type, actor_id, action, resource_type, resource_id, metadata_json, created_at FROM activity_logs WHERE LOWER(action) LIKE ? ORDER BY created_at DESC LIMIT ?",
                        (like, limit),
                    ).fetchall()
                else:
                    rows = conn.execute(
                        "SELECT id, owner_user_id, actor_type, actor_id, action, resource_type, resource_id, metadata_json, created_at FROM activity_logs ORDER BY created_at DESC LIMIT ?",
                        (limit,),
                    ).fetchall()
                out = []
                for r in rows:
                    try:
                        meta = json.loads(r["metadata_json"] or "{}")
                    except Exception:
                        meta = {}
                    out.append({
                        "id": r["id"],
                        "actor_type": r["actor_type"],
                        "actor_id": r["actor_id"],
                        "action": r["action"],
                        "resource_type": r["resource_type"],
                        "resource_id": r["resource_id"],
                        "metadata": meta,
                        "created_at": r["created_at"],
                    })
                return out
            except Exception:
                return []

    def get_platform_settings(self) -> dict[str, str]:
        return {k: self.db.get_setting(k, "") for k in sorted(_SAFE_SETTINGS_KEYS)}

    def update_platform_settings(self, admin_id: str, updates: dict[str, Any]) -> dict[str, str]:
        applied = {}
        for k, v in updates.items():
            if k in _SAFE_SETTINGS_KEYS:
                self.db.set_setting(k, str(v).strip())
                applied[k] = str(v).strip()
        if applied:
            self.multi_user.log_activity(
                owner_user_id=admin_id,
                actor_type="admin",
                actor_id=admin_id,
                action="admin.settings.updated",
                resource_type="settings",
                resource_id="platform",
                metadata={"keys": sorted(applied.keys())},
            )
        return self.get_platform_settings()


def build_admin_router(admin_service: AdminService, multi_user: MultiUserService) -> APIRouter:
    router = APIRouter(prefix="/api/admin", tags=["admin"])

    def _extract_bearer(authorization: str | None) -> str:
        if not authorization:
            return ""
        parts = authorization.strip().split(" ", 1)
        if len(parts) == 2 and parts[0].lower() == "bearer":
            return parts[1].strip()
        return authorization.strip()

    def _require_user(authorization: str | None) -> dict[str, Any]:
        token = _extract_bearer(authorization)
        try:
            sess = multi_user.authenticate_session(token)
            return sess["user"] if isinstance(sess, dict) and "user" in sess else sess
        except Exception as exc:
            raise HTTPException(status_code=401, detail=str(exc) or "Authentication required.") from exc

    def _require_admin(authorization: str | None) -> dict[str, Any]:
        user = _require_user(authorization)
        if admin_service.get_user_role(user["id"]) != "admin":
            raise HTTPException(status_code=403, detail="Admin access required.")
        return user

    @router.get("/bootstrap-status")
    def bootstrap_status() -> dict[str, Any]:
        return {
            "admin_exists": admin_service.has_any_admin(),
            "token_required": bool(os.environ.get("ADMIN_BOOTSTRAP_TOKEN", "").strip()),
        }

    @router.post("/bootstrap")
    def bootstrap_admin(payload: dict[str, Any] | None = None, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        user = _require_user(authorization)
        token = str((payload or {}).get("bootstrap_token", ""))
        try:
            return admin_service.bootstrap_first_admin(user["id"], user.get("email", ""), token)
        except PermissionError as exc:
            raise HTTPException(status_code=403, detail=str(exc)) from exc

    @router.get("/overview")
    def overview(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return admin_service.get_overview()

    @router.get("/users")
    def list_users(q: str = Query(default=""), authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"users": admin_service.list_users(query=q)}

    @router.patch("/users/{user_id}/status")
    def update_user_status(user_id: str, payload: dict[str, Any], authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        try:
            return admin_service.set_user_status(admin["id"], user_id, str(payload.get("status", "")).strip().lower())
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.patch("/users/{user_id}/role")
    def update_user_role(user_id: str, payload: dict[str, Any], authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        try:
            return admin_service.set_user_role(admin["id"], user_id, str(payload.get("role", "")).strip().lower())
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.get("/devices")
    def list_devices(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"devices": admin_service.list_devices()}

    @router.post("/devices/{device_id}/revoke")
    def revoke_device(device_id: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        try:
            return admin_service.revoke_device(admin["id"], device_id)
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.get("/models")
    def list_models(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"models": admin_service.list_models()}

    @router.post("/models")
    def create_model(payload: dict[str, Any], authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        try:
            return admin_service.upsert_model(admin["id"], payload)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @router.patch("/models/{model_pk}")
    def update_model(model_pk: str, payload: dict[str, Any], authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        try:
            return admin_service.upsert_model(admin["id"], payload, model_pk=model_pk)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.delete("/models/{model_pk}")
    def delete_model(model_pk: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        try:
            return admin_service.delete_model(admin["id"], model_pk)
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.get("/agents")
    def list_agents(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"tasks": admin_service.list_agent_tasks()}

    @router.get("/agents/{goal_id}")
    def get_agent(goal_id: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        try:
            return admin_service.get_agent_task_detail(goal_id)
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.post("/agents/{goal_id}/cancel")
    def cancel_agent(goal_id: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        try:
            return admin_service.cancel_agent_task(admin["id"], goal_id)
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.get("/tools")
    def list_tools(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"tools": admin_service.list_tools_with_stats()}

    @router.get("/approvals")
    def list_approvals(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"approvals": admin_service.list_approvals()}

    @router.get("/usage")
    def usage(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return admin_service.get_usage_analytics()

    @router.get("/health")
    def health(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return admin_service.get_system_health()

    @router.get("/audit-logs")
    def audit_logs(action: str = Query(default=""), authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"logs": admin_service.list_audit_logs(action_filter=action)}

    @router.get("/settings")
    def get_settings(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        _require_admin(authorization)
        return {"settings": admin_service.get_platform_settings()}

    @router.patch("/settings")
    def update_settings(payload: dict[str, Any], authorization: str | None = Header(default=None)) -> dict[str, Any]:
        admin = _require_admin(authorization)
        return {"settings": admin_service.update_platform_settings(admin["id"], payload)}

    return router

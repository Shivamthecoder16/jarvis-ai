"""Autonomous Agent Engine: dependency-aware DAG plans, step-by-step execution, stop & replan."""

from __future__ import annotations

import json
import re
import uuid
from collections import deque
from typing import Any

from app.agent.execution import ExecutionEngine
from app.agent.planner import PlannedStep
from app.agent.safety_policy import SafetyPolicy
from app.database import Database, utc_now_iso

VALID_ROUTES: dict[str, dict[str, str]] = {
    "auto": {"label": "Auto Route (active provider)", "tier": "balanced"},
    "fast": {"label": "Fast / Low-Latency", "tier": "fast"},
    "reasoning": {"label": "Deep Reasoning / Planning", "tier": "reasoning"},
    "local": {"label": "Local (Ollama)", "tier": "local"},
    "demo": {"label": "Demo (Simulated Planner)", "tier": "demo"},
}


def validate_dag_steps(steps: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Validate step IDs, dependencies, and acyclicity using Kahn's algorithm."""
    if not steps:
        raise ValueError("Task plan must contain at least one step.")
    normalized: list[dict[str, Any]] = []
    seen_ids: set[str] = set()
    for idx, raw in enumerate(steps):
        step_id = str(raw.get("id") or f"step_{idx + 1}").strip()
        if step_id in seen_ids:
            raise ValueError(f"Duplicate step id '{step_id}'.")
        seen_ids.add(step_id)
        deps = [str(d).strip() for d in (raw.get("depends_on") or []) if str(d).strip()]
        normalized.append(
            {
                "id": step_id,
                "title": str(raw.get("title") or f"Step {idx + 1}").strip()[:120],
                "tool_name": str(raw.get("tool_name") or "").strip(),
                "args": dict(raw.get("args") or {}),
                "depends_on": deps,
            }
        )

    for s in normalized:
        for dep in s["depends_on"]:
            if dep not in seen_ids:
                raise ValueError(f"Step '{s['id']}' depends on unknown step '{dep}'.")
            if dep == s["id"]:
                raise ValueError(f"Step '{s['id']}' cannot depend on itself.")

    indegree: dict[str, int] = {s["id"]: len(s["depends_on"]) for s in normalized}
    children: dict[str, list[str]] = {s["id"]: [] for s in normalized}
    for s in normalized:
        for dep in s["depends_on"]:
            children[dep].append(s["id"])

    q = deque([sid for sid, deg in indegree.items() if deg == 0])
    visited = 0
    while q:
        cur = q.popleft()
        visited += 1
        for nxt in children[cur]:
            indegree[nxt] -= 1
            if indegree[nxt] == 0:
                q.append(nxt)

    if visited != len(normalized):
        raise ValueError("Task plan contains a dependency cycle.")
    return normalized


class AutonomousAgentEngine:
    """Manages persistent multi-step goals with DAG dependencies, verification, stop, and replan."""

    def __init__(
        self,
        db: Database,
        executor: ExecutionEngine,
        safety_policy: SafetyPolicy | None = None,
        max_replans: int = 2,
    ) -> None:
        self.db = db
        self.executor = executor
        self.safety_policy = safety_policy or SafetyPolicy()
        self.max_replans = max_replans

    def resolve_model_route(self, route: str | None = None) -> dict[str, Any]:
        selected = (route or self.db.get_setting("model_route", "auto") or "auto").strip().lower()
        if selected not in VALID_ROUTES:
            selected = "auto"
        return {
            "route": selected,
            "meta": VALID_ROUTES[selected],
            "available_routes": VALID_ROUTES,
        }

    def set_model_route(self, route: str) -> dict[str, Any]:
        clean = route.strip().lower()
        if clean not in VALID_ROUTES:
            raise ValueError(f"Unsupported model route '{route}'. Valid: {', '.join(VALID_ROUTES)}")
        self.db.set_setting("model_route", clean)
        return self.resolve_model_route(clean)

    def decompose_goal(self, goal: str) -> list[dict[str, Any]]:
        """Transparent heuristic local planner for goals when no explicit DAG is supplied."""
        parts = [p.strip() for p in re.split(r"\b(?:then|and then|after that)\b|;", goal, flags=re.IGNORECASE) if p.strip()]
        if not parts:
            parts = [goal.strip()]
        steps: list[dict[str, Any]] = []
        prev_id: str | None = None

        for idx, clause in enumerate(parts[:8], start=1):
            sid = f"step_{idx}"
            low = clause.lower()
            deps = [prev_id] if prev_id else []
            if any(k in low for k in ("calculate", "compute", "math", "sqrt", "+", "*", "/")):
                expr_match = re.search(r"([0-9+\-*/().\s^a-z_]+)", clause)
                expr = expr_match.group(1).strip() if expr_match else clause
                steps.append({"id": sid, "title": f"Calculate: {clause[:50]}", "tool_name": "calculator", "args": {"expression": expr}, "depends_on": deps})
            elif any(k in low for k in ("time", "date", "today", "clock")):
                steps.append({"id": sid, "title": "Check current date & time", "tool_name": "datetime", "args": {"timezone": self.db.get_setting("timezone", "UTC")}, "depends_on": deps})
            elif any(k in low for k in ("note", "write down", "save note")):
                steps.append({"id": sid, "title": f"Create note: {clause[:50]}", "tool_name": "notes_create", "args": {"title": clause[:60], "content": clause}, "depends_on": deps})
            elif any(k in low for k in ("task", "remind", "todo")):
                steps.append({"id": sid, "title": f"Create task: {clause[:50]}", "tool_name": "tasks_create", "args": {"title": clause[:70], "priority": "medium"}, "depends_on": deps})
            elif any(k in low for k in ("research", "search", "find", "look up")):
                steps.append({"id": sid, "title": f"Research: {clause[:50]}", "tool_name": "web_research", "args": {"query": clause}, "depends_on": deps})
            elif any(k in low for k in ("remember", "preference", "prefer")):
                steps.append({"id": sid, "title": "Save memory preference", "tool_name": "memory_save", "args": {"category": "preference", "key": f"goal_{idx}", "value": clause}, "depends_on": deps})
            elif "settings" in low and any(v in low for v in ("open", "launch", "show", "go to")):
                page = "main"
                for candidate in ("wifi", "wi-fi", "bluetooth", "display", "sound", "battery", "accessibility", "apps"):
                    if candidate in low:
                        page = "wifi" if candidate == "wi-fi" else candidate
                        break
                steps.append({
                    "id": sid,
                    "title": f"Open Android Settings ({page})",
                    "tool_name": "open_settings",
                    "args": {"page": page},
                    "depends_on": deps,
                })
            elif any(k in low for k in ("list apps", "installed apps", "what apps")):
                steps.append({
                    "id": sid,
                    "title": "List installed launchable apps",
                    "tool_name": "list_apps",
                    "args": {},
                    "depends_on": deps,
                })
            elif re.search(r"\b(?:open|launch|start)\s+(.+)", low):
                m = re.search(r"\b(?:open|launch|start)\s+([a-z0-9._\-\s]+)", clause, flags=re.IGNORECASE)
                target = (m.group(1).strip().rstrip(".") if m else "").strip()
                known_pkgs = {
                    "settings": "com.android.settings",
                    "chrome": "com.android.chrome",
                    "google chrome": "com.android.chrome",
                    "whatsapp": "com.whatsapp",
                    "youtube": "com.google.android.youtube",
                    "gmail": "com.google.android.gm",
                    "maps": "com.google.android.apps.maps",
                    "play store": "com.android.vending",
                    "calculator": "com.google.android.calculator",
                    "camera": "com.android.camera",
                }
                t_low = target.lower()
                pkg = known_pkgs.get(t_low, target if "." in target and " " not in target else "")
                args: dict[str, Any] = {"package_name": pkg or t_low}
                if target:
                    args["app_name"] = target
                steps.append({
                    "id": sid,
                    "title": f"Launch app: {target or pkg}",
                    "tool_name": "launch_app",
                    "args": args,
                    "depends_on": deps,
                })
            else:
                steps.append({"id": sid, "title": "List notes for context", "tool_name": "notes_list", "args": {}, "depends_on": deps})
            prev_id = sid

        return steps

    def create_goal(
        self,
        goal: str,
        steps: list[dict[str, Any]] | None = None,
        model_route: str = "auto",
        max_steps: int = 10,
    ) -> dict[str, Any]:
        goal_text = (goal or "").strip()
        if not goal_text:
            raise ValueError("Goal description cannot be empty.")

        policy = self.safety_policy.check_text(goal_text)
        if not policy.allowed:
            goal_id = f"goal_{uuid.uuid4().hex[:10]}"
            now = utc_now_iso()
            with self.db.connect() as conn:
                conn.execute(
                    """
                    INSERT INTO agent_goals (
                        id, goal, status, max_steps, current_step_index, replan_count,
                        cancel_requested, model_route, summary, safety_note, created_at, updated_at
                    ) VALUES (?, ?, 'blocked', ?, 0, 0, 0, ?, ?, ?, ?, ?)
                    """,
                    (
                        goal_id, goal_text, max(1, min(int(max_steps), 20)),
                        self.resolve_model_route(model_route)["route"],
                        "Blocked before planning by hard safety policy.",
                        policy.reason, now, now,
                    ),
                )
            raise PermissionError(policy.reason or "Blocked by safety policy.")

        raw_steps = steps if steps is not None else self.decompose_goal(goal_text)
        validated = validate_dag_steps(raw_steps)
        bounded = max(1, min(int(max_steps), 20))
        if len(validated) > bounded:
            raise ValueError(f"Plan has {len(validated)} steps, exceeding max_steps={bounded}.")

        for s in validated:
            sp = self.safety_policy.check_step(s["title"], s["tool_name"], s["args"])
            if not sp.allowed:
                raise PermissionError(sp.reason or "Plan step blocked by safety policy.")

        goal_id = f"goal_{uuid.uuid4().hex[:10]}"
        now = utc_now_iso()
        route = self.resolve_model_route(model_route)["route"]
        planner_kind = "explicit_dag" if steps is not None else "heuristic_local"

        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO agent_goals (
                    id, goal, status, max_steps, current_step_index, replan_count,
                    cancel_requested, model_route, summary, safety_note, created_at, updated_at
                ) VALUES (?, ?, 'planned', ?, 0, 0, 0, ?, ?, NULL, ?, ?)
                """,
                (goal_id, goal_text, bounded, route, f"Planned {len(validated)} step(s) ({planner_kind}).", now, now),
            )
            for idx, s in enumerate(validated):
                conn.execute(
                    """
                    INSERT INTO agent_steps (
                        id, goal_id, step_order, title, tool_name, args_json, depends_on_json,
                        status, attempt_count, result_json, verification_json, error, approval_id,
                        created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, 'pending', 0, NULL, NULL, NULL, NULL, ?, ?)
                    """,
                    (
                        f"{goal_id}:{s['id']}",
                        goal_id,
                        idx,
                        s["title"],
                        s["tool_name"],
                        json.dumps(s["args"]),
                        json.dumps(s["depends_on"]),
                        now,
                        now,
                    ),
                )
        return self.get_goal(goal_id)  # type: ignore[return-value]

    def execute_next_step(self, goal_id: str) -> dict[str, Any]:
        goal = self.get_goal(goal_id)
        if not goal:
            raise ValueError(f"Goal '{goal_id}' not found.")

        if goal["cancel_requested"] or goal["status"] == "cancelled":
            self._set_goal_status(goal_id, "cancelled", "Stopped immediately by user.")
            return self.get_goal(goal_id)  # type: ignore[return-value]

        if goal["status"] in ("completed", "blocked"):
            return goal

        steps = goal["steps"]
        status_by_short_id = {s["short_id"]: s["status"] for s in steps}

        # Skip steps whose dependencies failed/skipped
        skipped_any = False
        for s in steps:
            if s["status"] == "pending":
                dep_statuses = [status_by_short_id.get(d, "missing") for d in s["depends_on"]]
                if any(st in ("failed", "skipped", "blocked", "cancelled") for st in dep_statuses):
                    self._update_step(s["id"], status="skipped", error="Dependency did not succeed.")
                    status_by_short_id[s["short_id"]] = "skipped"
                    skipped_any = True

        if skipped_any:
            goal = self.get_goal(goal_id)  # type: ignore[assignment]
            steps = goal["steps"]

        ready = [
            s for s in steps
            if s["status"] == "pending"
            and all(status_by_short_id.get(d) == "completed" for d in s["depends_on"])
        ]

        if not ready:
            all_statuses = [s["status"] for s in steps]
            if any(st == "awaiting_approval" for st in all_statuses):
                self._set_goal_status(goal_id, "awaiting_approval", "Paused waiting for user approval.")
            elif all(st == "completed" for st in all_statuses):
                self._set_goal_status(goal_id, "completed", f"All {len(steps)} step(s) completed and verified.")
            else:
                self._set_goal_status(goal_id, "failed", "No executable steps remaining.")
            return self.get_goal(goal_id)  # type: ignore[return-value]

        step = ready[0]
        step_args = step["args"]
        sp = self.safety_policy.check_step(step["title"], step["tool_name"], step_args)
        if not sp.allowed:
            self._update_step(step["id"], status="blocked", error=sp.reason)
            self._set_goal_status(goal_id, "blocked", sp.reason or "Step blocked by safety policy.")
            return self.get_goal(goal_id)  # type: ignore[return-value]

        self._set_goal_status(goal_id, "running", f"Executing: {step['title']}")
        tool_def = self.executor.registry.get(step["tool_name"])
        planned = PlannedStep(
            step_index=int(step["step_order"]) + 1,
            tool_name=step["tool_name"],
            args=step_args,
            rationale=f"DAG step '{step['title']}' for goal {goal_id}",
            risk_level=tool_def.risk_level if tool_def else "LOW",
            metadata={"goal_id": goal_id, "step_id": step["short_id"]},
        )
        run_id = self.executor.create_run(
            user_input=f"[Goal {goal_id}] {step['title']}",
            provider=f"agent:{goal['model_route']}",
            is_simulated=False,
            plan=[planned],
        )
        step_res, approval = self.executor.execute_single_step(run_id, planned)
        st = step_res.get("status", "failed")
        verification = step_res.get("verification")
        error_msg = step_res.get("error")
        attempt = int(step.get("attempt_count") or 0) + 1

        if st in ("succeeded", "executed"):
            self._update_step(
                step["id"],
                status="completed",
                attempt_count=attempt,
                result_json=json.dumps(step_res.get("result") or {}),
                verification_json=json.dumps(verification) if verification else None,
                error=None,
            )
            self.executor.finalize_run(run_id, "completed", f"Verified step '{step['title']}'.")
        elif st == "awaiting_approval":
            self._update_step(
                step["id"],
                status="awaiting_approval",
                attempt_count=attempt,
                approval_id=approval.get("id") if approval else None,
            )
            self.executor.finalize_run(run_id, "awaiting_approval", f"Queued approval for '{step['title']}'.")
            self._set_goal_status(goal_id, "awaiting_approval", f"Approval required before '{step['title']}'.")
            return self.get_goal(goal_id)  # type: ignore[return-value]
        else:
            self._update_step(
                step["id"],
                status="failed",
                attempt_count=attempt,
                error=str(error_msg or f"Step ended with status '{st}'"),
                verification_json=json.dumps(verification) if verification else None,
            )
            self.executor.finalize_run(run_id, "failed", str(error_msg or st))

        # Recompute aggregate goal state
        updated = self.get_goal(goal_id)
        all_st = [x["status"] for x in updated["steps"]]  # type: ignore[index]
        if all(x == "completed" for x in all_st):
            self._set_goal_status(goal_id, "completed", f"All {len(all_st)} step(s) completed and verified.")
        elif any(x == "pending" for x in all_st):
            self._set_goal_status(goal_id, "running", f"Completed {sum(x=='completed' for x in all_st)}/{len(all_st)} step(s).")
        elif any(x == "awaiting_approval" for x in all_st):
            self._set_goal_status(goal_id, "awaiting_approval", "Waiting for user approval.")
        else:
            self._set_goal_status(goal_id, "failed", "One or more steps failed.")

        return self.get_goal(goal_id)  # type: ignore[return-value]

    def stop_goal(self, goal_id: str) -> dict[str, Any]:
        goal = self.get_goal(goal_id)
        if not goal:
            raise ValueError(f"Goal '{goal_id}' not found.")
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                "UPDATE agent_goals SET cancel_requested = 1, status = 'cancelled', summary = ?, updated_at = ? WHERE id = ?",
                ("Stopped immediately by user.", now, goal_id),
            )
            for s in goal["steps"]:
                if s["status"] in ("pending", "running"):
                    conn.execute(
                        "UPDATE agent_steps SET status = 'cancelled', error = 'Cancelled by user.', updated_at = ? WHERE id = ?",
                        (now, s["id"]),
                    )
        return self.get_goal(goal_id)  # type: ignore[return-value]

    def replan_goal(self, goal_id: str) -> dict[str, Any]:
        """Phase 6: Bounded replanning resets failed/skipped steps for retry up to max_replans."""
        goal = self.get_goal(goal_id)
        if not goal:
            raise ValueError(f"Goal '{goal_id}' not found.")
        if goal["cancel_requested"] or goal["status"] == "cancelled":
            raise PermissionError("Cannot replan a cancelled goal.")
        if int(goal.get("replan_count") or 0) >= self.max_replans:
            raise PermissionError(f"Reached max_replans limit ({self.max_replans}).")

        now = utc_now_iso()
        reset_count = 0
        with self.db.connect() as conn:
            for s in goal["steps"]:
                if s["status"] in ("failed", "skipped"):
                    conn.execute(
                        "UPDATE agent_steps SET status = 'pending', error = NULL, updated_at = ? WHERE id = ?",
                        (now, s["id"]),
                    )
                    reset_count += 1
            new_count = int(goal.get("replan_count") or 0) + 1
            conn.execute(
                "UPDATE agent_goals SET status = 'planned', replan_count = ?, summary = ?, updated_at = ? WHERE id = ?",
                (new_count, f"Replanned ({reset_count} step(s) queued for retry; attempt {new_count}/{self.max_replans}).", now, goal_id),
            )
        return self.get_goal(goal_id)  # type: ignore[return-value]

    def stop_run(self, run_id: str) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute("SELECT id FROM runs WHERE id = ?", (run_id,)).fetchone()
            if not row:
                raise ValueError(f"Run '{run_id}' not found.")
            conn.execute(
                "UPDATE runs SET status = 'cancelled', summary = 'Stopped immediately by user.', updated_at = ? WHERE id = ?",
                (utc_now_iso(), run_id),
            )
        return {"id": run_id, "status": "cancelled", "stopped": True}

    def list_goals(self, limit: int = 30) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            rows = conn.execute(
                "SELECT * FROM agent_goals ORDER BY created_at DESC LIMIT ?",
                (limit,),
            ).fetchall()
        return [self._hydrate_goal(r) for r in rows]

    def get_goal(self, goal_id: str) -> dict[str, Any] | None:
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM agent_goals WHERE id = ?", (goal_id,)).fetchone()
        return self._hydrate_goal(row) if row else None

    def _hydrate_goal(self, row: Any) -> dict[str, Any]:
        goal_id = row["id"]
        with self.db.connect() as conn:
            step_rows = conn.execute(
                "SELECT * FROM agent_steps WHERE goal_id = ? ORDER BY step_order ASC",
                (goal_id,),
            ).fetchall()
        steps = []
        for sr in step_rows:
            sid = str(sr["id"])
            short_id = sid.split(":", 1)[1] if ":" in sid else sid
            steps.append(
                {
                    "id": sid,
                    "short_id": short_id,
                    "step_order": sr["step_order"],
                    "title": sr["title"],
                    "tool_name": sr["tool_name"],
                    "args": json.loads(sr["args_json"] or "{}"),
                    "depends_on": json.loads(sr["depends_on_json"] or "[]"),
                    "status": sr["status"],
                    "attempt_count": sr["attempt_count"],
                    "result": json.loads(sr["result_json"]) if sr["result_json"] else None,
                    "verification": json.loads(sr["verification_json"]) if sr["verification_json"] else None,
                    "error": sr["error"],
                    "approval_id": sr["approval_id"],
                }
            )
        return {
            "id": goal_id,
            "goal": row["goal"],
            "status": row["status"],
            "max_steps": row["max_steps"],
            "replan_count": row["replan_count"],
            "cancel_requested": bool(row["cancel_requested"]),
            "model_route": row["model_route"],
            "summary": row["summary"],
            "safety_note": row["safety_note"],
            "created_at": row["created_at"],
            "updated_at": row["updated_at"],
            "steps": steps,
        }

    def _set_goal_status(self, goal_id: str, status: str, summary: str) -> None:
        with self.db.connect() as conn:
            conn.execute(
                "UPDATE agent_goals SET status = ?, summary = ?, updated_at = ? WHERE id = ?",
                (status, summary, utc_now_iso(), goal_id),
            )

    def _update_step(
        self,
        step_id: str,
        status: str,
        attempt_count: int | None = None,
        result_json: str | None = None,
        verification_json: str | None = None,
        error: str | None = None,
        approval_id: str | None = None,
    ) -> None:
        now = utc_now_iso()
        with self.db.connect() as conn:
            if attempt_count is not None:
                conn.execute(
                    """
                    UPDATE agent_steps
                    SET status = ?, attempt_count = ?, result_json = ?, verification_json = ?,
                        error = ?, approval_id = ?, updated_at = ?
                    WHERE id = ?
                    """,
                    (status, attempt_count, result_json, verification_json, error, approval_id, now, step_id),
                )
            else:
                conn.execute(
                    "UPDATE agent_steps SET status = ?, error = ?, updated_at = ? WHERE id = ?",
                    (status, error, now, step_id),
                )

"""Execution Engine: runs plans/steps, enforces permissions, verifies outputs, logs every invocation."""

from __future__ import annotations

import json
import time
import uuid
from typing import Any

from app.agent.permissions import PermissionManager
from app.agent.planner import PlannedStep
from app.agent.recovery import ErrorRecoverySystem
from app.agent.verifier import ToolResultVerifier
from app.database import Database, utc_now_iso
from app.tools.registry import ToolRegistry


class ExecutionEngine:
    def __init__(
        self,
        db: Database,
        registry: ToolRegistry,
        permissions: PermissionManager,
        recovery: ErrorRecoverySystem,
        verifier: ToolResultVerifier | None = None,
    ) -> None:
        self.db = db
        self.registry = registry
        self.permissions = permissions
        self.recovery = recovery
        self.verifier = verifier or ToolResultVerifier()

    def create_run(
        self, user_input: str, provider: str, is_simulated: bool, plan: list[PlannedStep]
    ) -> str:
        run_id = f"run_{uuid.uuid4().hex[:10]}"
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO runs (id, user_input, provider, is_simulated, status, plan_json, summary, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'running', ?, '', ?, ?)
                """,
                (
                    run_id,
                    user_input,
                    provider,
                    1 if is_simulated else 0,
                    json.dumps([p.to_dict() for p in plan]),
                    now,
                    now,
                ),
            )
        return run_id

    def update_run_plan(self, run_id: str, plan: list[PlannedStep]) -> None:
        with self.db.connect() as conn:
            conn.execute(
                "UPDATE runs SET plan_json = ?, updated_at = ? WHERE id = ?",
                (json.dumps([p.to_dict() for p in plan]), utc_now_iso(), run_id),
            )

    def finalize_run(self, run_id: str, status: str, summary: str) -> None:
        with self.db.connect() as conn:
            conn.execute(
                "UPDATE runs SET status = ?, summary = ?, updated_at = ? WHERE id = ?",
                (status, summary, utc_now_iso(), run_id),
            )

    def _log_invocation(
        self,
        run_id: str | None,
        tool_name: str,
        risk_level: str,
        args: dict[str, Any],
        status: str,
        result: dict[str, Any] | None = None,
        error: str | None = None,
        retry_count: int = 0,
        duration_ms: int = 0,
        recovery_note: str | None = None,
    ) -> str:
        inv_id = f"inv_{uuid.uuid4().hex[:10]}"
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO tool_invocations (
                    id, run_id, tool_name, risk_level, args_json, status,
                    result_json, error, retry_count, duration_ms, recovery_note, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    inv_id,
                    run_id,
                    tool_name,
                    risk_level,
                    json.dumps(args),
                    status,
                    json.dumps(result) if result is not None else None,
                    error,
                    retry_count,
                    duration_ms,
                    recovery_note,
                    utc_now_iso(),
                ),
            )
        return inv_id

    @staticmethod
    def _combine_notes(recovery_note: str | None, verification_note: str | None) -> str | None:
        parts = [p for p in (recovery_note, f"[Verify] {verification_note}" if verification_note else None) if p]
        return " | ".join(parts) if parts else None

    def execute_single_step(self, run_id: str, step: PlannedStep) -> tuple[dict[str, Any], dict[str, Any] | None]:
        """
        Execute one PlannedStep with argument validation, 3-tier permission gating,
        error recovery, tool-result verification, and audit logging.
        Returns (step_result_dict, approval_dict_or_None).
        """
        tool = self.registry.get(step.tool_name)
        if not tool:
            inv_id = self._log_invocation(
                run_id, step.tool_name, "LOW", step.args, "failed", error=f"Unknown tool '{step.tool_name}'"
            )
            return (
                {"step": step.to_dict(), "invocation_id": inv_id, "status": "failed", "error": f"Unknown tool '{step.tool_name}'"},
                None,
            )

        if not self.registry.is_enabled(tool.name):
            inv_id = self._log_invocation(
                run_id, tool.name, tool.risk_level, step.args, "blocked", error=f"Tool '{tool.name}' is disabled."
            )
            return (
                {"step": step.to_dict(), "invocation_id": inv_id, "status": "blocked", "error": f"Tool '{tool.name}' is disabled."},
                None,
            )

        # Validate structured arguments before queuing or executing
        try:
            validated_args = self.registry.validate_args(tool.name, step.args)
        except ValueError as exc:
            inv_id = self._log_invocation(
                run_id,
                tool.name,
                tool.risk_level,
                step.args if isinstance(step.args, dict) else {"raw": step.args},
                "failed",
                error=f"Argument validation failed: {exc}",
                recovery_note="Rejected malformed tool arguments before execution.",
            )
            return (
                {
                    "step": step.to_dict(),
                    "invocation_id": inv_id,
                    "status": "failed",
                    "error": f"Argument validation failed: {exc}",
                    "recovery_note": "Rejected malformed tool arguments before execution.",
                },
                None,
            )

        step.args = validated_args
        step.risk_level = tool.risk_level

        if self.permissions.requires_approval(tool):
            inv_id = self._log_invocation(
                run_id, tool.name, tool.risk_level, validated_args, "awaiting_approval"
            )
            approval = self.permissions.queue_approval(run_id, inv_id, tool, validated_args)
            return (
                {
                    "step": step.to_dict(),
                    "invocation_id": inv_id,
                    "status": "awaiting_approval",
                    "approval": approval,
                },
                approval,
            )

        # LOW risk: execute automatically with error recovery + result verification
        start = time.perf_counter()
        ok, result, err, retries, recovery_note = self.recovery.execute_with_recovery(
            lambda t=tool, a=validated_args: self.registry.execute(t.name, a),
            tool.name,
        )
        duration_ms = int((time.perf_counter() - start) * 1000)

        verification = self.verifier.verify(tool.name, result) if ok else None
        status = "succeeded" if ok else "failed"
        combined_note = self._combine_notes(
            recovery_note, verification.note if verification else None
        )

        inv_id = self._log_invocation(
            run_id,
            tool.name,
            tool.risk_level,
            validated_args,
            status,
            result=result,
            error=err,
            retry_count=retries,
            duration_ms=duration_ms,
            recovery_note=combined_note,
        )
        return (
            {
                "step": step.to_dict(),
                "invocation_id": inv_id,
                "status": status,
                "result": result,
                "error": err,
                "retry_count": retries,
                "duration_ms": duration_ms,
                "recovery_note": combined_note,
                "verification": verification.to_dict() if verification else None,
            },
            None,
        )

    def execute_plan(self, run_id: str, plan: list[PlannedStep]) -> dict[str, Any]:
        step_results: list[dict[str, Any]] = []
        pending_approvals: list[dict[str, Any]] = []
        had_error = False

        for step in plan:
            step_res, approval = self.execute_single_step(run_id, step)
            step_results.append(step_res)
            if approval:
                pending_approvals.append(approval)
            elif step_res["status"] in ("failed", "blocked"):
                had_error = True

        if pending_approvals:
            overall_status = "awaiting_approval"
        elif had_error:
            overall_status = "completed_with_errors"
        else:
            overall_status = "completed"

        return {
            "status": overall_status,
            "step_results": step_results,
            "pending_approvals": pending_approvals,
        }

    def execute_direct_tool_with_policy(
        self,
        tool_name: str,
        args: dict[str, Any],
        confirm_high_risk: bool = False,
        run_id: str | None = None,
    ) -> dict[str, Any]:
        """Used by the Tools test runner endpoint so permission checks always apply."""
        tool = self.registry.get(tool_name)
        if not tool:
            raise ValueError(f"Unknown tool: {tool_name}")

        if not self.registry.is_enabled(tool_name):
            self._log_invocation(run_id, tool_name, tool.risk_level, args, "blocked", error="Tool is disabled.")
            raise RuntimeError(f"Tool '{tool_name}' is disabled.")

        if tool.risk_level == "HIGH" and not confirm_high_risk:
            inv_id = self._log_invocation(
                run_id,
                tool_name,
                tool.risk_level,
                args,
                "blocked",
                error="HIGH RISK action requires explicit confirmation.",
            )
            approval = self.permissions.queue_approval(run_id, inv_id, tool, args)
            return {
                "status": "awaiting_approval",
                "invocation_id": inv_id,
                "approval": approval,
                "message": "HIGH RISK action queued for explicit confirmation in Approvals.",
            }

        start = time.perf_counter()
        ok, result, err, retries, recovery_note = self.recovery.execute_with_recovery(
            lambda: self.registry.execute(tool_name, args),
            tool_name,
        )
        duration_ms = int((time.perf_counter() - start) * 1000)
        verification = self.verifier.verify(tool_name, result) if ok else None
        combined_note = self._combine_notes(
            recovery_note, verification.note if verification else None
        )
        inv_id = self._log_invocation(
            run_id,
            tool_name,
            tool.risk_level,
            args,
            "succeeded" if ok else "failed",
            result=result,
            error=err,
            retry_count=retries,
            duration_ms=duration_ms,
            recovery_note=combined_note,
        )
        if not ok:
            return {
                "status": "failed",
                "invocation_id": inv_id,
                "error": err,
                "retry_count": retries,
                "duration_ms": duration_ms,
                "recovery_note": combined_note,
            }
        return {
            "status": "succeeded",
            "invocation_id": inv_id,
            "result": result,
            "retry_count": retries,
            "duration_ms": duration_ms,
            "recovery_note": combined_note,
            "verification": verification.to_dict() if verification else None,
        }

    def resolve_approval(
        self,
        approval_id: str,
        decision: str,
        confirm_high_risk: bool = False,
        note: str = "",
    ) -> dict[str, Any]:
        approval = self.permissions.get_approval(approval_id)
        if not approval:
            raise ValueError(f"Approval '{approval_id}' not found.")
        if approval["status"] != "pending":
            raise ValueError(f"Approval '{approval_id}' is already {approval['status']}.")

        if decision == "reject":
            updated = self.permissions.update_approval_status(approval_id, "rejected", decision_note=note)
            self._log_invocation(
                approval["run_id"],
                approval["tool_name"],
                approval["risk_level"],
                approval["args"],
                "rejected",
                recovery_note=note or "Rejected by user.",
            )
            return updated

        # Approve path: enforce HIGH risk explicit confirmation
        self.permissions.validate_high_risk_confirmation(approval["risk_level"], confirm_high_risk)

        start = time.perf_counter()
        ok, result, err, retries, recovery_note = self.recovery.execute_with_recovery(
            lambda: self.registry.execute(approval["tool_name"], approval["args"]),
            approval["tool_name"],
        )
        duration_ms = int((time.perf_counter() - start) * 1000)
        verification = self.verifier.verify(approval["tool_name"], result) if ok else None
        combined_note = self._combine_notes(
            recovery_note, verification.note if verification else None
        )

        self._log_invocation(
            approval["run_id"],
            approval["tool_name"],
            approval["risk_level"],
            approval["args"],
            "succeeded" if ok else "failed",
            result=result,
            error=err,
            retry_count=retries,
            duration_ms=duration_ms,
            recovery_note=combined_note,
        )

        if ok:
            return self.permissions.update_approval_status(
                approval_id, "executed", decision_note=note, result=result
            )
        return self.permissions.update_approval_status(
            approval_id, "failed", decision_note=note or err or "", result={"error": err}
        )

    def get_timeline(self, limit: int = 80) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            rows = conn.execute(
                "SELECT * FROM tool_invocations ORDER BY created_at DESC LIMIT ?", (limit,)
            ).fetchall()
        return [
            {
                "id": r["id"],
                "run_id": r["run_id"],
                "tool_name": r["tool_name"],
                "risk_level": r["risk_level"],
                "args": json.loads(r["args_json"] or "{}"),
                "status": r["status"],
                "result": json.loads(r["result_json"]) if r["result_json"] else None,
                "error": r["error"],
                "retry_count": r["retry_count"],
                "duration_ms": r["duration_ms"],
                "recovery_note": r["recovery_note"],
                "created_at": r["created_at"],
            }
            for r in rows
        ]

    def list_runs(self, limit: int = 30) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM runs ORDER BY created_at DESC LIMIT ?", (limit,)).fetchall()
        return [
            {
                "id": r["id"],
                "user_input": r["user_input"],
                "provider": r["provider"],
                "is_simulated": bool(r["is_simulated"]),
                "status": r["status"],
                "plan": json.loads(r["plan_json"] or "[]"),
                "summary": r["summary"],
                "created_at": r["created_at"],
                "updated_at": r["updated_at"],
            }
            for r in rows
        ]

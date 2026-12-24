"""Permission Manager: enforces LOW / MEDIUM / HIGH autonomy tiers and approval workflow."""

from __future__ import annotations

import json
import uuid
from typing import Any

from app.database import Database, utc_now_iso
from app.tools.registry import ToolDefinition


class PermissionManager:
    """
    Three-tier autonomy model:
    - LOW: automatically execute reversible read/compute tasks.
    - MEDIUM: show preview and require approval before execution.
    - HIGH: require explicit confirmation flag (`confirm_high_risk=True`) before execution.
    """

    def __init__(self, db: Database) -> None:
        self.db = db

    def requires_approval(self, tool: ToolDefinition) -> bool:
        return tool.risk_level in ("MEDIUM", "HIGH")

    def build_preview(self, tool: ToolDefinition, args: dict[str, Any]) -> dict[str, Any]:
        return {
            "tool_name": tool.name,
            "risk_level": tool.risk_level,
            "is_destructive": tool.is_destructive or tool.risk_level == "HIGH",
            "summary": self._human_summary(tool.name, args),
            "arguments": args,
            "warning": (
                "HIGH RISK: This action is destructive or sensitive and requires explicit confirmation."
                if tool.risk_level == "HIGH"
                else "MEDIUM RISK: Review the preview below before approving execution."
            ),
        }

    def _human_summary(self, tool_name: str, args: dict[str, Any]) -> str:
        if tool_name == "notes_create":
            return f"Create note '{args.get('title', 'Untitled')}'"
        if tool_name == "notes_update":
            return f"Update note '{args.get('note_id', '?')}'"
        if tool_name == "notes_delete":
            return f"Permanently delete note '{args.get('note_id', '?')}'"
        if tool_name == "tasks_create":
            return f"Create task '{args.get('title', 'Untitled')}' (priority: {args.get('priority', 'medium')})"
        if tool_name == "tasks_update":
            return f"Update task '{args.get('task_id', '?')}'"
        if tool_name == "tasks_complete":
            return f"Mark task '{args.get('task_id', '?')}' as completed"
        if tool_name == "tasks_delete":
            return f"Permanently delete task '{args.get('task_id', '?')}'"
        if tool_name == "memory_save":
            return f"Save {args.get('category', 'preference')} '{args.get('key', '?')}'"
        if tool_name == "memory_delete":
            return f"Permanently delete memory '{args.get('memory_id', '?')}'"
        return f"Execute '{tool_name}'"

    def queue_approval(
        self,
        run_id: str | None,
        invocation_id: str,
        tool: ToolDefinition,
        args: dict[str, Any],
    ) -> dict[str, Any]:
        approval_id = f"apr_{uuid.uuid4().hex[:10]}"
        now = utc_now_iso()
        preview = self.build_preview(tool, args)
        title = preview["summary"]
        description = preview["warning"]
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO approvals (
                    id, run_id, invocation_id, tool_name, risk_level, title, description,
                    preview_json, args_json, status, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?)
                """,
                (
                    approval_id,
                    run_id,
                    invocation_id,
                    tool.name,
                    tool.risk_level,
                    title,
                    description,
                    json.dumps(preview),
                    json.dumps(args),
                    now,
                ),
            )
        return self.get_approval(approval_id)  # type: ignore[return-value]

    def get_approval(self, approval_id: str) -> dict[str, Any] | None:
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM approvals WHERE id = ?", (approval_id,)).fetchone()
        return self._row_to_dict(row) if row else None

    def list_approvals(self, status: str | None = None) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            if status:
                rows = conn.execute(
                    "SELECT * FROM approvals WHERE status = ? ORDER BY created_at DESC",
                    (status,),
                ).fetchall()
            else:
                rows = conn.execute("SELECT * FROM approvals ORDER BY created_at DESC").fetchall()
        return [self._row_to_dict(r) for r in rows]

    def update_approval_status(
        self,
        approval_id: str,
        status: str,
        decision_note: str = "",
        result: dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                """
                UPDATE approvals
                SET status = ?, decision_note = ?, result_json = ?, decided_at = ?
                WHERE id = ?
                """,
                (
                    status,
                    decision_note,
                    json.dumps(result) if result is not None else None,
                    now,
                    approval_id,
                ),
            )
        return self.get_approval(approval_id)  # type: ignore[return-value]

    def validate_high_risk_confirmation(self, risk_level: str, confirm_high_risk: bool) -> None:
        if risk_level == "HIGH" and not confirm_high_risk:
            raise PermissionError(
                "HIGH RISK action blocked: explicit confirmation (`confirm_high_risk=true`) is required."
            )

    @staticmethod
    def _row_to_dict(row: Any) -> dict[str, Any]:
        return {
            "id": row["id"],
            "run_id": row["run_id"],
            "invocation_id": row["invocation_id"],
            "tool_name": row["tool_name"],
            "risk_level": row["risk_level"],
            "title": row["title"],
            "description": row["description"],
            "preview": json.loads(row["preview_json"] or "{}"),
            "args": json.loads(row["args_json"] or "{}"),
            "status": row["status"],
            "decision_note": row["decision_note"],
            "result": json.loads(row["result_json"]) if row["result_json"] else None,
            "created_at": row["created_at"],
            "decided_at": row["decided_at"],
        }

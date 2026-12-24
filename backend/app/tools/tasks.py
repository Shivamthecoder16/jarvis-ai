"""Task Manager tool backed by SQLite."""

from __future__ import annotations

import uuid
from typing import Any

from app.database import Database, utc_now_iso


class TasksService:
    def __init__(self, db: Database) -> None:
        self.db = db

    def list_tasks(self, status: str | None = None) -> dict[str, Any]:
        with self.db.connect() as conn:
            if status in ("pending", "in_progress", "completed"):
                rows = conn.execute(
                    "SELECT * FROM tasks WHERE status = ? ORDER BY updated_at DESC", (status,)
                ).fetchall()
            else:
                rows = conn.execute("SELECT * FROM tasks ORDER BY updated_at DESC").fetchall()
        items = [dict(r) for r in rows]
        return {"count": len(items), "tasks": items, "filter_status": status}

    def create_task(
        self, title: str, description: str = "", priority: str = "medium", due_date: str | None = None
    ) -> dict[str, Any]:
        title = title.strip()
        if not title:
            raise ValueError("Task 'title' is required.")
        prio = priority.lower() if priority and priority.lower() in ("low", "medium", "high") else "medium"
        task_id = f"task_{uuid.uuid4().hex[:10]}"
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO tasks (id, title, description, priority, due_date, status, completed_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'pending', NULL, ?, ?)
                """,
                (task_id, title, description.strip(), prio, due_date, now, now),
            )
        return {
            "id": task_id,
            "title": title,
            "description": description.strip(),
            "priority": prio,
            "due_date": due_date,
            "status": "pending",
            "completed_at": None,
            "created_at": now,
            "updated_at": now,
        }

    def update_task(
        self,
        task_id: str,
        title: str | None = None,
        description: str | None = None,
        priority: str | None = None,
        due_date: str | None = None,
        status: str | None = None,
    ) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM tasks WHERE id = ?", (task_id,)).fetchone()
            if not row:
                raise ValueError(f"Task '{task_id}' not found.")
            new_title = title.strip() if title is not None else row["title"]
            new_desc = description.strip() if description is not None else row["description"]
            new_prio = priority.lower() if priority in ("low", "medium", "high") else row["priority"]
            new_due = due_date if due_date is not None else row["due_date"]
            new_status = status if status in ("pending", "in_progress", "completed") else row["status"]
            now = utc_now_iso()
            completed_at = row["completed_at"]
            if new_status == "completed" and not completed_at:
                completed_at = now
            elif new_status != "completed":
                completed_at = None
            conn.execute(
                """
                UPDATE tasks
                SET title = ?, description = ?, priority = ?, due_date = ?, status = ?, completed_at = ?, updated_at = ?
                WHERE id = ?
                """,
                (new_title, new_desc, new_prio, new_due, new_status, completed_at, now, task_id),
            )
        return {
            "id": task_id,
            "title": new_title,
            "description": new_desc,
            "priority": new_prio,
            "due_date": new_due,
            "status": new_status,
            "completed_at": completed_at,
            "created_at": row["created_at"],
            "updated_at": now,
        }

    def complete_task(self, task_id: str) -> dict[str, Any]:
        return self.update_task(task_id=task_id, status="completed")

    def delete_task(self, task_id: str) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute("SELECT id, title FROM tasks WHERE id = ?", (task_id,)).fetchone()
            if not row:
                raise ValueError(f"Task '{task_id}' not found.")
            conn.execute("DELETE FROM tasks WHERE id = ?", (task_id,))
        return {"deleted": True, "id": row["id"], "title": row["title"]}

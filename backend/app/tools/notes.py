"""Notes Manager tool backed by SQLite."""

from __future__ import annotations

import json
import uuid
from typing import Any

from app.database import Database, utc_now_iso


class NotesService:
    def __init__(self, db: Database) -> None:
        self.db = db

    def list_notes(self, query: str = "") -> dict[str, Any]:
        q = query.strip().lower()
        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM notes ORDER BY updated_at DESC").fetchall()
        items = []
        for r in rows:
            tags = json.loads(r["tags_json"] or "[]")
            if q and q not in r["title"].lower() and q not in r["content"].lower() and not any(q in t.lower() for t in tags):
                continue
            items.append(
                {
                    "id": r["id"],
                    "title": r["title"],
                    "content": r["content"],
                    "tags": tags,
                    "created_at": r["created_at"],
                    "updated_at": r["updated_at"],
                }
            )
        return {"count": len(items), "notes": items, "query": query}

    def create_note(self, title: str, content: str, tags: list[str] | None = None) -> dict[str, Any]:
        title = title.strip()
        content = content.strip()
        if not title or not content:
            raise ValueError("Both 'title' and 'content' are required to create a note.")
        note_id = f"note_{uuid.uuid4().hex[:10]}"
        now = utc_now_iso()
        clean_tags = [str(t).strip() for t in (tags or []) if str(t).strip()]
        with self.db.connect() as conn:
            conn.execute(
                "INSERT INTO notes (id, title, content, tags_json, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
                (note_id, title, content, json.dumps(clean_tags), now, now),
            )
        return {"id": note_id, "title": title, "content": content, "tags": clean_tags, "created_at": now, "updated_at": now}

    def update_note(
        self, note_id: str, title: str | None = None, content: str | None = None, tags: list[str] | None = None
    ) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM notes WHERE id = ?", (note_id,)).fetchone()
            if not row:
                raise ValueError(f"Note '{note_id}' not found.")
            new_title = title.strip() if title is not None else row["title"]
            new_content = content.strip() if content is not None else row["content"]
            new_tags = (
                [str(t).strip() for t in tags if str(t).strip()]
                if tags is not None
                else json.loads(row["tags_json"] or "[]")
            )
            now = utc_now_iso()
            conn.execute(
                "UPDATE notes SET title = ?, content = ?, tags_json = ?, updated_at = ? WHERE id = ?",
                (new_title, new_content, json.dumps(new_tags), now, note_id),
            )
        return {
            "id": note_id,
            "title": new_title,
            "content": new_content,
            "tags": new_tags,
            "created_at": row["created_at"],
            "updated_at": now,
        }

    def delete_note(self, note_id: str) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute("SELECT id, title FROM notes WHERE id = ?", (note_id,)).fetchone()
            if not row:
                raise ValueError(f"Note '{note_id}' not found.")
            conn.execute("DELETE FROM notes WHERE id = ?", (note_id,))
        return {"deleted": True, "id": row["id"], "title": row["title"]}

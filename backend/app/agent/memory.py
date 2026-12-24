"""Memory Manager: persistent CRUD for preferences, conversation summaries, notes, and completed tasks."""

from __future__ import annotations

import json
import uuid
from typing import Any

from app.database import Database, utc_now_iso


class MemoryManager:
    def __init__(self, db: Database) -> None:
        self.db = db

    def save_memory(
        self, category: str, key: str, value: str, source: str = "user"
    ) -> dict[str, Any]:
        if category not in ("preference", "summary"):
            raise ValueError("Memory category must be 'preference' or 'summary'.")
        clean_key = key.strip()
        clean_val = value.strip()
        if not clean_key or not clean_val:
            raise ValueError("Both 'key' and 'value' are required.")
        mem_id = f"mem_{uuid.uuid4().hex[:10]}"
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO memories (id, category, key, value, source, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (mem_id, category, clean_key, clean_val, source, now, now),
            )
        return {
            "id": mem_id,
            "category": category,
            "key": clean_key,
            "value": clean_val,
            "source": source,
            "created_at": now,
            "updated_at": now,
        }

    def list_memories(self, category: str | None = None) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            if category in ("preference", "summary"):
                rows = conn.execute(
                    "SELECT * FROM memories WHERE category = ? ORDER BY updated_at DESC",
                    (category,),
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT * FROM memories ORDER BY updated_at DESC"
                ).fetchall()
        return [dict(r) for r in rows]

    def update_memory(
        self, memory_id: str, key: str | None = None, value: str | None = None
    ) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM memories WHERE id = ?", (memory_id,)).fetchone()
            if not row:
                raise ValueError(f"Memory '{memory_id}' not found.")
            new_key = key.strip() if key is not None else row["key"]
            new_val = value.strip() if value is not None else row["value"]
            now = utc_now_iso()
            conn.execute(
                "UPDATE memories SET key = ?, value = ?, updated_at = ? WHERE id = ?",
                (new_key, new_val, now, memory_id),
            )
        return {
            "id": memory_id,
            "category": row["category"],
            "key": new_key,
            "value": new_val,
            "source": row["source"],
            "created_at": row["created_at"],
            "updated_at": now,
        }

    def delete_memory(self, memory_id: str) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute(
                "SELECT id, category, key FROM memories WHERE id = ?", (memory_id,)
            ).fetchone()
            if not row:
                raise ValueError(f"Memory '{memory_id}' not found.")
            conn.execute("DELETE FROM memories WHERE id = ?", (memory_id,))
        return {"deleted": True, "id": row["id"], "category": row["category"], "key": row["key"]}

    def get_overview(self) -> dict[str, Any]:
        with self.db.connect() as conn:
            pref_rows = conn.execute(
                "SELECT * FROM memories WHERE category = 'preference' ORDER BY updated_at DESC"
            ).fetchall()
            sum_rows = conn.execute(
                "SELECT * FROM memories WHERE category = 'summary' ORDER BY updated_at DESC"
            ).fetchall()
            note_rows = conn.execute(
                "SELECT * FROM notes ORDER BY updated_at DESC"
            ).fetchall()
            done_rows = conn.execute(
                "SELECT * FROM tasks WHERE status = 'completed' ORDER BY completed_at DESC"
            ).fetchall()

        notes = [
            {
                "id": r["id"],
                "title": r["title"],
                "content": r["content"],
                "tags": json.loads(r["tags_json"] or "[]"),
                "created_at": r["created_at"],
                "updated_at": r["updated_at"],
            }
            for r in note_rows
        ]
        return {
            "preferences": [dict(r) for r in pref_rows],
            "summaries": [dict(r) for r in sum_rows],
            "notes": notes,
            "completed_tasks": [dict(r) for r in done_rows],
        }

    def build_context_snippet(self, max_items: int = 8) -> str:
        overview = self.get_overview()
        lines: list[str] = []
        for pref in overview["preferences"][:max_items]:
            lines.append(f"- Preference [{pref['key']}]: {pref['value']}")
        for summary in overview["summaries"][:3]:
            lines.append(f"- Summary [{summary['key']}]: {summary['value']}")
        return "\n".join(lines) if lines else "No saved user preferences yet."

    def summarize_recent_messages(
        self,
        title: str = "Conversation Summary",
        limit: int = 12,
        max_chars: int = 900,
    ) -> dict[str, Any]:
        """Distill recent conversation history into an editable summary memory record (no external API needed)."""
        messages = self.db.list_messages(limit=limit)
        if not messages:
            raise ValueError("No conversation messages available to summarize.")
        snippets: list[str] = []
        for msg in messages:
            role = "User" if msg["role"] == "user" else "JARVIS" if msg["role"] == "assistant" else "System"
            clean = " ".join(str(msg.get("content", "")).split())
            if len(clean) > 140:
                clean = clean[:137] + "..."
            snippets.append(f"{role}: {clean}")
        summary_text = " | ".join(snippets)[:max_chars]
        return self.save_memory("summary", title.strip() or "Conversation Summary", summary_text, source="conversation")

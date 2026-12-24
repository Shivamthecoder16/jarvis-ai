"""Phase 2C: Pluggable persistent storage adapter & unified searchable memory/history.

Default remains local SQLite (with pure-Python JSON fallback on slim Cloud Run images).
Firestore adapter is defined cleanly as an opt-in interface and is NEVER activated automatically.
"""

from __future__ import annotations

import os
from abc import ABC, abstractmethod
from typing import Any

from app.database import Database


class StorageAdapter(ABC):
    """Abstract persistence backend interface for future Firestore/Cloud SQL migrations."""

    @property
    @abstractmethod
    def backend_name(self) -> str:
        ...

    @property
    @abstractmethod
    def is_ephemeral(self) -> bool:
        ...

    @abstractmethod
    def status(self) -> dict[str, Any]:
        ...


class LocalDatabaseAdapter(StorageAdapter):
    def __init__(self, db: Database) -> None:
        self.db = db

    @property
    def backend_name(self) -> str:
        return "json_fallback" if getattr(self.db, "_json_conn", None) is not None else "sqlite"

    @property
    def is_ephemeral(self) -> bool:
        return self.db.db_path.startswith("/tmp/") or self.db.db_path == ":memory:"

    def status(self) -> dict[str, Any]:
        return {
            "backend": self.backend_name,
            "path": self.db.db_path,
            "ephemeral": self.is_ephemeral,
            "firestore_configured": False,
        }


class FirestoreAdapterStub(StorageAdapter):
    """Opt-in Firestore persistence interface. Inactive unless JARVIS_STORAGE_BACKEND=firestore."""

    def __init__(self, project_id: str | None = None) -> None:
        self.project_id = (project_id or os.getenv("GOOGLE_CLOUD_PROJECT") or "").strip()

    @property
    def backend_name(self) -> str:
        return "firestore"

    @property
    def is_ephemeral(self) -> bool:
        return False

    def status(self) -> dict[str, Any]:
        return {
            "backend": "firestore",
            "project_id": self.project_id or "(not set)",
            "ephemeral": False,
            "active": False,
            "note": "Firestore adapter is configured as an opt-in interface only; SQLite remains active until explicitly enabled.",
        }


def resolve_storage_adapter(db: Database) -> StorageAdapter:
    requested = (os.getenv("JARVIS_STORAGE_BACKEND") or "local").strip().lower()
    if requested == "firestore":
        return FirestoreAdapterStub()
    return LocalDatabaseAdapter(db)


def search_memory_and_history(db: Database, query: str, limit: int = 25) -> dict[str, Any]:
    """Unified case-insensitive search across memories, notes, tasks, messages, and agent goals."""
    q = (query or "").strip().lower()
    cap = max(1, min(int(limit), 100))
    results: dict[str, list[dict[str, Any]]] = {
        "memories": [],
        "notes": [],
        "tasks": [],
        "messages": [],
        "goals": [],
    }
    if not q:
        return {"query": query, "total": 0, "results": results}

    with db.connect() as conn:
        for r in conn.execute("SELECT id, category, key, value, updated_at FROM memories ORDER BY updated_at DESC").fetchall():
            if q in str(r["key"]).lower() or q in str(r["value"]).lower():
                results["memories"].append(dict(r))
        for r in conn.execute("SELECT id, title, content, tags_json, updated_at FROM notes ORDER BY updated_at DESC").fetchall():
            if q in str(r["title"]).lower() or q in str(r["content"]).lower() or q in str(r["tags_json"]).lower():
                results["notes"].append(dict(r))
        for r in conn.execute("SELECT id, title, description, status, priority, updated_at FROM tasks ORDER BY updated_at DESC").fetchall():
            if q in str(r["title"]).lower() or q in str(r["description"]).lower():
                results["tasks"].append(dict(r))
        for r in conn.execute("SELECT id, role, content, mode, created_at FROM messages ORDER BY id DESC").fetchall():
            if q in str(r["content"]).lower():
                results["messages"].append(dict(r))
        for r in conn.execute("SELECT id, goal, status, summary, updated_at FROM agent_goals ORDER BY updated_at DESC").fetchall():
            if q in str(r["goal"]).lower() or q in str(r["summary"]).lower():
                results["goals"].append(dict(r))

    for k in results:
        results[k] = results[k][:cap]
    total = sum(len(v) for v in results.values())
    return {"query": query, "total": total, "results": results}

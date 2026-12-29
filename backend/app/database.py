"""SQLite database initialization and helpers with WAL mode."""

from __future__ import annotations

import json
try:
    import sqlite3
    _HAS_SQLITE = True
except ImportError:
    sqlite3 = None  # type: ignore[assignment]
    _HAS_SQLITE = False

from app.json_db import JsonConnection
import threading
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator

_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS messages (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    role TEXT NOT NULL CHECK(role IN ('user', 'assistant', 'system')),
    content TEXT NOT NULL,
    mode TEXT NOT NULL DEFAULT 'demo',
    metadata_json TEXT NOT NULL DEFAULT '{}',
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS runs (
    id TEXT PRIMARY KEY,
    user_input TEXT NOT NULL,
    provider TEXT NOT NULL,
    is_simulated INTEGER NOT NULL DEFAULT 1,
    status TEXT NOT NULL,
    plan_json TEXT NOT NULL DEFAULT '[]',
    summary TEXT NOT NULL DEFAULT '',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS tool_invocations (
    id TEXT PRIMARY KEY,
    run_id TEXT,
    tool_name TEXT NOT NULL,
    risk_level TEXT NOT NULL CHECK(risk_level IN ('LOW', 'MEDIUM', 'HIGH')),
    args_json TEXT NOT NULL DEFAULT '{}',
    status TEXT NOT NULL,
    result_json TEXT,
    error TEXT,
    retry_count INTEGER NOT NULL DEFAULT 0,
    duration_ms INTEGER NOT NULL DEFAULT 0,
    recovery_note TEXT,
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS approvals (
    id TEXT PRIMARY KEY,
    run_id TEXT,
    invocation_id TEXT NOT NULL,
    tool_name TEXT NOT NULL,
    risk_level TEXT NOT NULL CHECK(risk_level IN ('MEDIUM', 'HIGH')),
    title TEXT NOT NULL,
    description TEXT NOT NULL,
    preview_json TEXT NOT NULL DEFAULT '{}',
    args_json TEXT NOT NULL DEFAULT '{}',
    status TEXT NOT NULL CHECK(status IN ('pending', 'approved', 'rejected', 'executed', 'failed')),
    decision_note TEXT,
    result_json TEXT,
    created_at TEXT NOT NULL,
    decided_at TEXT
);

CREATE TABLE IF NOT EXISTS memories (
    id TEXT PRIMARY KEY,
    category TEXT NOT NULL CHECK(category IN ('preference', 'summary')),
    key TEXT NOT NULL,
    value TEXT NOT NULL,
    source TEXT NOT NULL DEFAULT 'user',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS notes (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    content TEXT NOT NULL,
    tags_json TEXT NOT NULL DEFAULT '[]',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS tasks (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    priority TEXT NOT NULL DEFAULT 'medium' CHECK(priority IN ('low', 'medium', 'high')),
    due_date TEXT,
    status TEXT NOT NULL DEFAULT 'pending' CHECK(status IN ('pending', 'in_progress', 'completed')),
    completed_at TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS settings (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS tool_configs (
    tool_name TEXT PRIMARY KEY,
    enabled INTEGER NOT NULL DEFAULT 1,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS pairing_codes (
    id TEXT PRIMARY KEY,
    code_hash TEXT NOT NULL,
    label TEXT NOT NULL DEFAULT 'Android Companion',
    created_at TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    used_at TEXT,
    used_by_device_id TEXT,
    revoked INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS devices (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    manufacturer TEXT NOT NULL DEFAULT '',
    model TEXT NOT NULL DEFAULT '',
    android_version TEXT NOT NULL DEFAULT '',
    app_version TEXT NOT NULL DEFAULT '1.0.0',
    token_hash TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'active' CHECK(status IN ('active', 'revoked')),
    created_at TEXT NOT NULL,
    last_seen_at TEXT NOT NULL,
    token_expires_at TEXT NOT NULL,
    revoked_at TEXT
);

CREATE TABLE IF NOT EXISTS agent_goals (
    id TEXT PRIMARY KEY,
    goal TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'planned',
    max_steps INTEGER NOT NULL DEFAULT 10,
    current_step_index INTEGER NOT NULL DEFAULT 0,
    replan_count INTEGER NOT NULL DEFAULT 0,
    cancel_requested INTEGER NOT NULL DEFAULT 0,
    model_route TEXT NOT NULL DEFAULT 'auto',
    summary TEXT NOT NULL DEFAULT '',
    safety_note TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS agent_steps (
    id TEXT PRIMARY KEY,
    goal_id TEXT NOT NULL,
    step_order INTEGER NOT NULL,
    title TEXT NOT NULL,
    tool_name TEXT NOT NULL,
    args_json TEXT NOT NULL DEFAULT '{}',
    depends_on_json TEXT NOT NULL DEFAULT '[]',
    status TEXT NOT NULL DEFAULT 'pending',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    result_json TEXT,
    verification_json TEXT,
    error TEXT,
    approval_id TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_invocations_created ON tool_invocations(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_approvals_status ON approvals(status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_memories_category ON memories(category, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_tasks_status ON tasks(status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_devices_status ON devices(status, last_seen_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_goals_created ON agent_goals(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_steps_goal ON agent_steps(goal_id, step_order ASC);

-- Multi-User Account & Personal Device Tables (additive, zero data loss)
CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    email TEXT NOT NULL UNIQUE,
    display_name TEXT NOT NULL DEFAULT '',
    password_hash TEXT NOT NULL,
    email_verified INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'active' CHECK(status IN ('active', 'suspended', 'deleted')),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS sessions (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    token_hash TEXT NOT NULL UNIQUE,
    user_agent TEXT NOT NULL DEFAULT '',
    ip_address TEXT NOT NULL DEFAULT '',
    created_at TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    revoked_at TEXT,
    FOREIGN KEY(user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS auth_tokens (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    purpose TEXT NOT NULL CHECK(purpose IN ('email_verify', 'password_reset')),
    token_hash TEXT NOT NULL UNIQUE,
    expires_at TEXT NOT NULL,
    used_at TEXT,
    created_at TEXT NOT NULL,
    FOREIGN KEY(user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS device_tokens (
    id TEXT PRIMARY KEY,
    device_id TEXT NOT NULL,
    owner_user_id TEXT NOT NULL,
    token_hash TEXT NOT NULL UNIQUE,
    created_at TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    revoked_at TEXT,
    rotated_from_id TEXT,
    FOREIGN KEY(owner_user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS conversations (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL,
    title TEXT NOT NULL DEFAULT 'New Conversation',
    messages_json TEXT NOT NULL DEFAULT '[]',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    FOREIGN KEY(owner_user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS api_credentials (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL,
    provider TEXT NOT NULL,
    label TEXT NOT NULL DEFAULT '',
    encrypted_secret TEXT NOT NULL,
    key_hint TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'configured',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    FOREIGN KEY(owner_user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS agent_tasks (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL,
    goal TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'planned',
    plan_json TEXT NOT NULL DEFAULT '[]',
    summary TEXT NOT NULL DEFAULT '',
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    FOREIGN KEY(owner_user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS activity_logs (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL,
    actor_type TEXT NOT NULL DEFAULT 'user',
    actor_id TEXT NOT NULL DEFAULT '',
    action TEXT NOT NULL,
    resource_type TEXT NOT NULL DEFAULT '',
    resource_id TEXT NOT NULL DEFAULT '',
    metadata_json TEXT NOT NULL DEFAULT '{}',
    created_at TEXT NOT NULL,
    FOREIGN KEY(owner_user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS user_devices (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL,
    name TEXT NOT NULL,
    platform TEXT NOT NULL DEFAULT 'android',
    manufacturer TEXT NOT NULL DEFAULT '',
    model TEXT NOT NULL DEFAULT '',
    android_version TEXT NOT NULL DEFAULT '',
    app_version TEXT NOT NULL DEFAULT '1.0.0',
    status TEXT NOT NULL DEFAULT 'active' CHECK(status IN ('active', 'revoked')),
    last_active_at TEXT NOT NULL,
    created_at TEXT NOT NULL,
    revoked_at TEXT,
    FOREIGN KEY(owner_user_id) REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id, revoked_at);
CREATE INDEX IF NOT EXISTS idx_device_tokens_owner ON device_tokens(owner_user_id, device_id);
CREATE INDEX IF NOT EXISTS idx_conversations_owner ON conversations(owner_user_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_api_credentials_owner ON api_credentials(owner_user_id, provider);
CREATE INDEX IF NOT EXISTS idx_agent_tasks_owner ON agent_tasks(owner_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_activity_logs_owner ON activity_logs(owner_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_devices_owner ON user_devices(owner_user_id, status);

-- Backend 2.0: Provider-Neutral Model Registry & Real Usage Analytics (additive)
CREATE TABLE IF NOT EXISTS model_configs (
    id TEXT PRIMARY KEY,
    provider TEXT NOT NULL,
    model_id TEXT NOT NULL,
    display_name TEXT NOT NULL,
    capabilities_json TEXT NOT NULL DEFAULT '["chat"]',
    is_default INTEGER NOT NULL DEFAULT 0,
    is_enabled INTEGER NOT NULL DEFAULT 1,
    verified_status TEXT NOT NULL DEFAULT 'unverified',
    last_verified_at TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS usage_records (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL DEFAULT '',
    method TEXT NOT NULL,
    route TEXT NOT NULL,
    provider TEXT NOT NULL DEFAULT '',
    model TEXT NOT NULL DEFAULT '',
    status_code INTEGER NOT NULL DEFAULT 200,
    latency_ms REAL NOT NULL DEFAULT 0,
    is_error INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_usage_records_created ON usage_records(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_usage_records_route ON usage_records(route, status_code);

-- Zero-cost Semantic RAG Knowledge Base (additive; works on SQLite and Neon PostgreSQL)
CREATE TABLE IF NOT EXISTS knowledge_documents (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL DEFAULT 'public',
    title TEXT NOT NULL,
    source_type TEXT NOT NULL DEFAULT 'text',
    chunk_count INTEGER NOT NULL DEFAULT 0,
    char_count INTEGER NOT NULL DEFAULT 0,
    embedding_model TEXT NOT NULL DEFAULT 'local-hash-ngram-128',
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS knowledge_chunks (
    id TEXT PRIMARY KEY,
    document_id TEXT NOT NULL,
    owner_user_id TEXT NOT NULL DEFAULT 'public',
    chunk_index INTEGER NOT NULL DEFAULT 0,
    content TEXT NOT NULL,
    embedding_json TEXT NOT NULL,
    embedding_model TEXT NOT NULL DEFAULT 'local-hash-ngram-128',
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_knowledge_docs_owner ON knowledge_documents(owner_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_knowledge_chunks_owner ON knowledge_chunks(owner_user_id, document_id);
"""


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


class Database:
    """Thread-safe SQLite database wrapper with optional live PostgreSQL (DATABASE_URL) support."""

    def __init__(self, db_path: str) -> None:
        import os
        from app.pg_driver import is_postgres_url

        self.db_path = db_path
        self._lock = threading.RLock()
        env_pg_url = os.environ.get("DATABASE_URL", "").strip()
        self._pg_url: str | None = (
            env_pg_url if (db_path != ":memory:" and is_postgres_url(env_pg_url)) else None
        )
        self._memory_conn: Any = None
        self._json_conn: JsonConnection | None = None
        if self._pg_url is not None:
            pass
        elif db_path != ":memory:":
            Path(db_path).parent.mkdir(parents=True, exist_ok=True)
        if self._pg_url is None:
            if not _HAS_SQLITE:
                json_path = ":memory:" if db_path == ":memory:" else db_path + ".json"
                self._json_conn = JsonConnection(json_path)
            elif db_path == ":memory:":
                self._memory_conn = sqlite3.connect(":memory:", check_same_thread=False)
                self._memory_conn.row_factory = sqlite3.Row
        self.init_schema()

    @contextmanager
    def connect(self) -> Iterator[Any]:
        with self._lock:
            if self._pg_url is not None:
                from app.pg_driver import PgConnectionWrapper
                conn = PgConnectionWrapper(self._pg_url)
                try:
                    yield conn
                    conn.commit()
                except Exception:
                    conn.rollback()
                    raise
                finally:
                    conn.close()
            elif self._json_conn is not None:
                try:
                    yield self._json_conn
                    self._json_conn.commit()
                except Exception:
                    self._json_conn.rollback()
                    raise
            elif self._memory_conn is not None:
                try:
                    yield self._memory_conn
                    self._memory_conn.commit()
                except Exception:
                    self._memory_conn.rollback()
                    raise
            else:
                conn = sqlite3.connect(self.db_path, timeout=15.0)
                conn.row_factory = sqlite3.Row
                conn.execute("PRAGMA journal_mode=WAL;")
                conn.execute("PRAGMA foreign_keys=ON;")
                try:
                    yield conn
                    conn.commit()
                except Exception:
                    conn.rollback()
                    raise
                finally:
                    conn.close()

    def init_schema(self) -> None:
        with self.connect() as conn:
            conn.executescript(_SCHEMA_SQL)
            now = utc_now_iso()
            defaults = {
                "active_provider": "demo",
                "voice_enabled": "true",
                "auto_speak": "false",
                "timezone": "UTC",
            }
            for key, value in defaults.items():
                conn.execute(
                    "INSERT OR IGNORE INTO settings (key, value, updated_at) VALUES (?, ?, ?)",
                    (key, value, now),
                )
            # Additive migration: ensure users.role column exists (preserving existing rows)
            try:
                if self._pg_url is not None:
                    conn.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS role TEXT NOT NULL DEFAULT 'user'")
                else:
                    cols = [r["name"] for r in conn.execute("PRAGMA table_info(users)").fetchall()]
                    if "role" not in cols:
                        conn.execute("ALTER TABLE users ADD COLUMN role TEXT NOT NULL DEFAULT 'user'")
            except Exception:
                pass
            # Seed honest default model registry rows if table is empty
            try:
                cnt = conn.execute("SELECT COUNT(*) AS c FROM model_configs").fetchone()
                if cnt and int(cnt["c"]) == 0:
                    seeds = [
                        ("mdl_gemini_flash_lite", "gemini", "gemini-3.5-flash-lite", "Gemini Flash-Lite", '["chat","tools","agent"]', 1, 1, "unverified"),
                        ("mdl_gemini_flash", "gemini", "gemini-2.5-flash", "Gemini 2.5 Flash", '["chat","tools","vision","agent"]', 0, 1, "unverified"),
                        ("mdl_demo_local", "demo", "jarvis-demo-planner-v1", "Demo Mode (Simulated)", '["simulated"]', 0, 1, "simulated"),
                    ]
                    for sid, prov, mid, dname, caps, is_def, is_en, vstat in seeds:
                        conn.execute(
                            """
                            INSERT OR IGNORE INTO model_configs
                            (id, provider, model_id, display_name, capabilities_json, is_default, is_enabled, verified_status, created_at, updated_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """,
                            (sid, prov, mid, dname, caps, is_def, is_en, vstat, now, now),
                        )
            except Exception:
                pass

    def log_usage(
        self,
        method: str,
        route: str,
        status_code: int,
        latency_ms: float,
        user_id: str = "",
        provider: str = "",
        model: str = "",
    ) -> None:
        import uuid
        rec_id = f"usg_{uuid.uuid4().hex[:14]}"
        now = utc_now_iso()
        is_err = 1 if int(status_code) >= 400 else 0
        try:
            with self.connect() as conn:
                conn.execute(
                    """
                    INSERT INTO usage_records
                    (id, user_id, method, route, provider, model, status_code, latency_ms, is_error, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (rec_id, user_id, method, route[:120], provider, model, int(status_code), round(float(latency_ms), 2), is_err, now),
                )
        except Exception:
            pass

    def get_setting(self, key: str, default: str = "") -> str:
        with self.connect() as conn:
            row = conn.execute("SELECT value FROM settings WHERE key = ?", (key,)).fetchone()
            return row["value"] if row else default

    def set_setting(self, key: str, value: str) -> None:
        with self.connect() as conn:
            conn.execute(
                """
                INSERT INTO settings (key, value, updated_at) VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
                """,
                (key, value, utc_now_iso()),
            )

    def get_all_settings(self) -> dict[str, str]:
        with self.connect() as conn:
            rows = conn.execute("SELECT key, value FROM settings").fetchall()
            return {r["key"]: r["value"] for r in rows}

    def is_tool_enabled(self, tool_name: str) -> bool:
        with self.connect() as conn:
            row = conn.execute(
                "SELECT enabled FROM tool_configs WHERE tool_name = ?", (tool_name,)
            ).fetchone()
            return bool(row["enabled"]) if row else True

    def set_tool_enabled(self, tool_name: str, enabled: bool) -> None:
        with self.connect() as conn:
            conn.execute(
                """
                INSERT INTO tool_configs (tool_name, enabled, updated_at) VALUES (?, ?, ?)
                ON CONFLICT(tool_name) DO UPDATE SET enabled = excluded.enabled, updated_at = excluded.updated_at
                """,
                (tool_name, 1 if enabled else 0, utc_now_iso()),
            )

    def log_message(
        self, role: str, content: str, mode: str = "demo", metadata: dict[str, Any] | None = None
    ) -> dict[str, Any]:
        now = utc_now_iso()
        meta_json = json.dumps(metadata or {})
        with self.connect() as conn:
            cur = conn.execute(
                "INSERT INTO messages (role, content, mode, metadata_json, created_at) VALUES (?, ?, ?, ?, ?)",
                (role, content, mode, meta_json, now),
            )
            msg_id = cur.lastrowid
        return {
            "id": msg_id,
            "role": role,
            "content": content,
            "mode": mode,
            "metadata": metadata or {},
            "created_at": now,
        }

    def list_messages(self, limit: int = 100) -> list[dict[str, Any]]:
        with self.connect() as conn:
            rows = conn.execute(
                "SELECT * FROM (SELECT * FROM messages ORDER BY id DESC LIMIT ?) AS recent_messages ORDER BY id ASC",
                (limit,),
            ).fetchall()
        return [
            {
                "id": r["id"],
                "role": r["role"],
                "content": r["content"],
                "mode": r["mode"],
                "metadata": json.loads(r["metadata_json"] or "{}"),
                "created_at": r["created_at"],
            }
            for r in rows
        ]

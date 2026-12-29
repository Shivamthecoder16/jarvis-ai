"""Phase M4: PostgreSQL production adapter metadata, DDL + RLS generator, and zero-loss SQLite backup helper.

SQLite (or JsonConnection fallback on slim images) remains the active default until
DATABASE_URL is explicitly configured with a postgres:// or postgresql:// URI and driver installed.
"""

from __future__ import annotations

import os
import shutil
import sqlite3
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

POSTGRES_MULTI_USER_DDL = """
CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    email TEXT NOT NULL UNIQUE,
    display_name TEXT NOT NULL DEFAULT '',
    password_hash TEXT NOT NULL,
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'suspended', 'deleted')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS sessions (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    user_agent TEXT NOT NULL DEFAULT '',
    ip_address TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS auth_tokens (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    purpose TEXT NOT NULL CHECK (purpose IN ('email_verify', 'password_reset')),
    token_hash TEXT NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS user_devices (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    platform TEXT NOT NULL DEFAULT 'android',
    manufacturer TEXT NOT NULL DEFAULT '',
    model TEXT NOT NULL DEFAULT '',
    android_version TEXT NOT NULL DEFAULT '',
    app_version TEXT NOT NULL DEFAULT '1.0.0',
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'revoked')),
    last_active_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    revoked_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS device_tokens (
    id TEXT PRIMARY KEY,
    device_id TEXT NOT NULL REFERENCES user_devices(id) ON DELETE CASCADE,
    owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    rotated_from_id TEXT
);

CREATE TABLE IF NOT EXISTS conversations (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title TEXT NOT NULL DEFAULT 'New Conversation',
    messages_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS api_credentials (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider TEXT NOT NULL,
    label TEXT NOT NULL DEFAULT '',
    encrypted_secret TEXT NOT NULL,
    key_hint TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'configured',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_tasks (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    goal TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'planned',
    plan_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    summary TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS activity_logs (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_type TEXT NOT NULL DEFAULT 'user',
    actor_id TEXT NOT NULL DEFAULT '',
    action TEXT NOT NULL,
    resource_type TEXT NOT NULL DEFAULT '',
    resource_id TEXT NOT NULL DEFAULT '',
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS knowledge_documents (
    id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL DEFAULT 'public',
    title TEXT NOT NULL,
    source_type TEXT NOT NULL DEFAULT 'text',
    chunk_count INTEGER NOT NULL DEFAULT 0,
    char_count INTEGER NOT NULL DEFAULT 0,
    embedding_model TEXT NOT NULL DEFAULT 'local-hash-ngram-128',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS knowledge_chunks (
    id TEXT PRIMARY KEY,
    document_id TEXT NOT NULL REFERENCES knowledge_documents(id) ON DELETE CASCADE,
    owner_user_id TEXT NOT NULL DEFAULT 'public',
    chunk_index INTEGER NOT NULL DEFAULT 0,
    content TEXT NOT NULL,
    embedding_json TEXT NOT NULL,
    embedding_model TEXT NOT NULL DEFAULT 'local-hash-ngram-128',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_pg_sessions_user ON sessions(user_id, revoked_at);
CREATE INDEX IF NOT EXISTS idx_pg_user_devices_owner ON user_devices(owner_user_id, status);
CREATE INDEX IF NOT EXISTS idx_pg_knowledge_docs_owner ON knowledge_documents(owner_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pg_knowledge_chunks_owner ON knowledge_chunks(owner_user_id, document_id);
CREATE INDEX IF NOT EXISTS idx_pg_device_tokens_owner ON device_tokens(owner_user_id, device_id);
CREATE INDEX IF NOT EXISTS idx_pg_conversations_owner ON conversations(owner_user_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_pg_api_credentials_owner ON api_credentials(owner_user_id, provider);
CREATE INDEX IF NOT EXISTS idx_pg_agent_tasks_owner ON agent_tasks(owner_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pg_activity_logs_owner ON activity_logs(owner_user_id, created_at DESC);
"""

POSTGRES_RLS_DDL = """
ALTER TABLE user_devices ENABLE ROW LEVEL SECURITY;
ALTER TABLE device_tokens ENABLE ROW LEVEL SECURITY;
ALTER TABLE conversations ENABLE ROW LEVEL SECURITY;
ALTER TABLE api_credentials ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_tasks ENABLE ROW LEVEL SECURITY;
ALTER TABLE activity_logs ENABLE ROW LEVEL SECURITY;

CREATE POLICY user_devices_owner_iso ON user_devices
    USING (owner_user_id = current_setting('app.current_user_id', true));
CREATE POLICY device_tokens_owner_iso ON device_tokens
    USING (owner_user_id = current_setting('app.current_user_id', true));
CREATE POLICY conversations_owner_iso ON conversations
    USING (owner_user_id = current_setting('app.current_user_id', true));
CREATE POLICY api_credentials_owner_iso ON api_credentials
    USING (owner_user_id = current_setting('app.current_user_id', true));
CREATE POLICY agent_tasks_owner_iso ON agent_tasks
    USING (owner_user_id = current_setting('app.current_user_id', true));
CREATE POLICY activity_logs_owner_iso ON activity_logs
    USING (owner_user_id = current_setting('app.current_user_id', true));
"""


def resolve_database_backend() -> dict[str, Any]:
    db_url = (os.getenv("DATABASE_URL") or "").strip()
    is_pg = db_url.startswith("postgres://") or db_url.startswith("postgresql://")
    has_driver = False
    if is_pg:
        for mod in ("psycopg", "psycopg2"):
            try:
                __import__(mod)
                has_driver = True
                break
            except ImportError:
                continue
    return {
        "database_url_configured": bool(is_pg),
        "postgres_driver_installed": has_driver,
        "active_backend": "postgresql" if (is_pg and has_driver) else "sqlite_or_json_fallback",
        "rls_ddl_ready": True,
        "note": (
            "PostgreSQL DDL & RLS policies are ready. Local SQLite/JSON remains active until "
            "DATABASE_URL and psycopg/psycopg2 are explicitly configured."
        ),
    }


def backup_sqlite_database(db_path: str | Path, backup_dir: str | Path | None = None) -> dict[str, Any]:
    """Creates a timestamped backup of a SQLite file and returns table row counts for migration verification."""
    src = Path(db_path).resolve()
    if not src.is_file():
        raise FileNotFoundError(f"Database file not found: {src}")
    ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    out_dir = Path(backup_dir).resolve() if backup_dir else src.parent
    out_dir.mkdir(parents=True, exist_ok=True)
    dst = out_dir / f"{src.name}.bak.{ts}"
    shutil.copy2(src, dst)

    counts: dict[str, int] = {}
    conn = sqlite3.connect(str(dst))
    try:
        tables = [
            r[0]
            for r in conn.execute(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
            ).fetchall()
        ]
        for t in sorted(tables):
            counts[t] = int(conn.execute(f'SELECT COUNT(*) FROM "{t}"').fetchone()[0])
    finally:
        conn.close()

    return {
        "source": str(src),
        "backup_path": str(dst),
        "size_bytes": dst.stat().st_size,
        "table_counts": counts,
        "created_at": ts,
    }

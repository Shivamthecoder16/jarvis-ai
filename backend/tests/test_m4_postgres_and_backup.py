"""Tests for Phase M4: PostgreSQL DDL/RLS readiness and zero-loss SQLite backup verification."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from app.database import Database
from app.postgres_adapter import (
    POSTGRES_MULTI_USER_DDL,
    POSTGRES_RLS_DDL,
    backup_sqlite_database,
    resolve_database_backend,
)


class TestPhaseM4PostgresAndBackup(unittest.TestCase):
    def test_postgres_ddl_and_rls_cover_all_multi_user_entities(self) -> None:
        for table in (
            "users",
            "sessions",
            "auth_tokens",
            "user_devices",
            "device_tokens",
            "conversations",
            "api_credentials",
            "agent_tasks",
            "activity_logs",
        ):
            self.assertIn(f"CREATE TABLE IF NOT EXISTS {table}", POSTGRES_MULTI_USER_DDL)
        self.assertIn("ENABLE ROW LEVEL SECURITY", POSTGRES_RLS_DDL)
        self.assertIn("current_setting('app.current_user_id', true)", POSTGRES_RLS_DDL)

    def test_resolve_database_backend_defaults_to_sqlite_or_json(self) -> None:
        status = resolve_database_backend()
        self.assertTrue(status["rls_ddl_ready"])
        self.assertIn(status["active_backend"], ("postgresql", "sqlite_or_json_fallback"))

    def test_sqlite_backup_preserves_counts(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            db_file = Path(tmp) / "jarvis_test.db"
            db = Database(str(db_file))
            if getattr(db, "_json_conn", None) is not None:
                self.skipTest("sqlite3 C extension unavailable in this runtime")
            db.log_message("user", "Backup verification message", mode="demo")
            result = backup_sqlite_database(db_file, Path(tmp) / "backups")
            self.assertTrue(Path(result["backup_path"]).is_file())
            self.assertGreater(result["size_bytes"], 0)
            self.assertEqual(result["table_counts"]["messages"], 1)
            self.assertIn("users", result["table_counts"])


if __name__ == "__main__":
    unittest.main()

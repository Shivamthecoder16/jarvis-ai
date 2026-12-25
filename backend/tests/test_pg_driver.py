"""Unit tests for PostgreSQL (Neon/Supabase) SQL translation and row compatibility."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.pg_driver import _PgRow, is_postgres_url, translate_sql_to_pg


class TestPgDriver(unittest.TestCase):
    def test_is_postgres_url(self) -> None:
        self.assertTrue(is_postgres_url("postgresql://user:pass@ep-cool.neon.tech/neondb?sslmode=require"))
        self.assertTrue(is_postgres_url("postgres://user:pass@host/db"))
        self.assertFalse(is_postgres_url("/tmp/jarvis.db"))
        self.assertFalse(is_postgres_url(""))

    def test_translate_placeholders_and_literals(self) -> None:
        sql = "SELECT * FROM users WHERE email = ? AND bio LIKE '%100?%' AND name = 'a?b'"
        pg = translate_sql_to_pg(sql)
        self.assertEqual(pg, "SELECT * FROM users WHERE email = %s AND bio LIKE '%%100?%%' AND name = 'a?b'")

    def test_translate_insert_or_ignore(self) -> None:
        sql = "INSERT OR IGNORE INTO settings (key, value) VALUES (?, ?)"
        pg = translate_sql_to_pg(sql)
        self.assertEqual(pg, "INSERT INTO settings (key, value) VALUES (%s, %s) ON CONFLICT DO NOTHING")

    def test_translate_autoincrement(self) -> None:
        sql = "CREATE TABLE t (id INTEGER PRIMARY KEY AUTOINCREMENT, x TEXT)"
        pg = translate_sql_to_pg(sql)
        self.assertIn("SERIAL PRIMARY KEY", pg)

    def test_pg_row_supports_dict_and_index(self) -> None:
        row = _PgRow(["id", "email"], ("u1", "a@b.com"))
        self.assertEqual(row["id"], "u1")
        self.assertEqual(row[1], "a@b.com")

    def test_executescript_runs_comment_prefixed_statements(self) -> None:
        from app.pg_driver import PgConnectionWrapper
        seen = []
        wrapper = PgConnectionWrapper.__new__(PgConnectionWrapper)
        wrapper.execute = lambda sql, params=(): seen.append(sql)  # type: ignore[method-assign]
        wrapper.executescript(
            "-- comment only;\n-- Multi-User Tables\nCREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY);\n-- Index\nCREATE INDEX idx_u ON users(id);"
        )
        self.assertEqual(len(seen), 2)
        self.assertTrue(seen[0].startswith("CREATE TABLE IF NOT EXISTS users"))
        self.assertTrue(seen[1].startswith("CREATE INDEX idx_u"))

    def test_insert_messages_populates_lastrowid(self) -> None:
        from app.pg_driver import PgConnectionWrapper
        executed = []

        class _FakeCur:
            description = []
            rowcount = 1
            def execute(self, sql, params=()):
                executed.append((sql, params))
            def fetchone(self):
                return (42,)

        class _FakeConn:
            def cursor(self):
                return _FakeCur()

        wrapper = PgConnectionWrapper.__new__(PgConnectionWrapper)
        wrapper._conn = _FakeConn()
        cur = wrapper.execute(
            "INSERT INTO messages (role, content, mode, metadata_json, created_at) VALUES (?, ?, ?, ?, ?)",
            ("user", "hi", "gemini", "{}", "2026-12-25T00:00:00Z"),
        )
        self.assertEqual(cur.lastrowid, 42)
        self.assertTrue(executed[0][0].endswith("RETURNING id"))


if __name__ == "__main__":
    unittest.main()

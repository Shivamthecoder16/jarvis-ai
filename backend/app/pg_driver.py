"""Lightweight PostgreSQL (psycopg v3) compatibility wrapper for Neon / Supabase / Render Postgres.

Allows JARVIS's existing Database layer to run seamlessly against PostgreSQL when
DATABASE_URL is configured (postgres:// or postgresql://), while keeping SQLite
as the default for local development and unit tests.
"""

from __future__ import annotations

import re
from typing import Any

try:
    import psycopg  # type: ignore[import-not-found]
    _HAS_PSYCOPG = True
except ImportError:
    psycopg = None  # type: ignore[assignment]
    _HAS_PSYCOPG = False


def is_postgres_url(url: str | None) -> bool:
    u = (url or "").strip().lower()
    return u.startswith("postgres://") or u.startswith("postgresql://")


def translate_sql_to_pg(sql: str) -> str:
    """Translate common SQLite SQL idioms & `?` placeholders to PostgreSQL safely."""
    out = sql
    out = re.sub(r"\bINTEGER\s+PRIMARY\s+KEY\s+AUTOINCREMENT\b", "SERIAL PRIMARY KEY", out, flags=re.IGNORECASE)

    # Convert INSERT OR IGNORE INTO ... VALUES (...) -> INSERT INTO ... ON CONFLICT DO NOTHING
    is_insert_ignore = bool(re.match(r"^\s*INSERT\s+OR\s+IGNORE\s+INTO\b", out, flags=re.IGNORECASE))
    if is_insert_ignore:
        out = re.sub(r"^\s*INSERT\s+OR\s+IGNORE\s+INTO\b", "INSERT INTO", out, flags=re.IGNORECASE)
        stripped = out.rstrip().rstrip(";")
        if "ON CONFLICT" not in stripped.upper():
            out = stripped + " ON CONFLICT DO NOTHING"

    # Replace `?` placeholders with `%s` outside single-quoted literals; escape literal `%`
    buf: list[str] = []
    in_single = False
    i = 0
    n = len(out)
    while i < n:
        ch = out[i]
        if ch == "'":
            buf.append(ch)
            if in_single and i + 1 < n and out[i + 1] == "'":
                buf.append("'")
                i += 2
                continue
            in_single = not in_single
        elif ch == "%" and not in_single:
            buf.append("%%")
        elif ch == "%" and in_single:
            buf.append("%%")
        elif ch == "?" and not in_single:
            buf.append("%s")
        else:
            buf.append(ch)
        i += 1
    return "".join(buf)


class _PgRow(dict):
    """Dict row that also supports integer positional indexing like sqlite3.Row."""

    def __init__(self, columns: list[str], values: tuple[Any, ...]) -> None:
        super().__init__(zip(columns, values))
        self._values = values

    def __getitem__(self, key: Any) -> Any:
        if isinstance(key, int):
            return self._values[key]
        return super().__getitem__(key)


class _PgCursorWrapper:
    def __init__(self, cursor: Any, lastrowid: Any = None) -> None:
        self._cur = cursor
        self._cols: list[str] = [d.name for d in (cursor.description or [])]
        self.lastrowid = lastrowid

    @property
    def rowcount(self) -> int:
        return int(getattr(self._cur, "rowcount", 0) or 0)

    def fetchone(self) -> _PgRow | None:
        row = self._cur.fetchone()
        if row is None:
            return None
        return _PgRow(self._cols, tuple(row))

    def fetchall(self) -> list[_PgRow]:
        rows = self._cur.fetchall() or []
        return [_PgRow(self._cols, tuple(r)) for r in rows]


class PgConnectionWrapper:
    """Thin wrapper matching the subset of sqlite3.Connection used by JARVIS."""

    def __init__(self, dsn: str) -> None:
        if not _HAS_PSYCOPG:
            raise RuntimeError("psycopg is not installed. Add psycopg[binary] to backend/requirements.txt.")
        self._conn = psycopg.connect(dsn, connect_timeout=15)

    def execute(self, sql: str, params: tuple[Any, ...] | list[Any] = ()) -> _PgCursorWrapper:
        clean = sql.strip()
        # Skip SQLite-only PRAGMAs gracefully
        if clean.upper().startswith("PRAGMA "):
            cur = self._conn.cursor()
            cur.execute("SELECT 1 WHERE FALSE")
            return _PgCursorWrapper(cur)
        pg_sql = translate_sql_to_pg(clean)
        needs_lastrowid = (
            re.match(r"^\s*INSERT\s+INTO\s+messages\b", pg_sql, flags=re.IGNORECASE) is not None
            and "RETURNING" not in pg_sql.upper()
        )
        if needs_lastrowid:
            pg_sql = pg_sql.rstrip().rstrip(";") + " RETURNING id"
        cur = self._conn.cursor()
        if params:
            cur.execute(pg_sql, tuple(params))
        else:
            cur.execute(pg_sql)
        lastrowid = None
        if needs_lastrowid:
            row = cur.fetchone()
            if row is not None:
                lastrowid = row[0]
        return _PgCursorWrapper(cur, lastrowid=lastrowid)

    def executescript(self, script: str) -> None:
        # Execute statements individually so IF NOT EXISTS DDL runs cleanly.
        # Strip comment lines BEFORE checking emptiness so comment-prefixed CREATE TABLE
        # statements (like `-- Multi-User ...\nCREATE TABLE IF NOT EXISTS users ...`) are executed.
        for stmt in script.split(";"):
            lines = [ln for ln in stmt.splitlines() if not ln.strip().startswith("--")]
            body = "\n".join(lines).strip()
            if not body:
                continue
            self.execute(body)

    def commit(self) -> None:
        self._conn.commit()

    def rollback(self) -> None:
        self._conn.rollback()

    def close(self) -> None:
        self._conn.close()

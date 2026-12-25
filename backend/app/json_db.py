"""Pure-Python JSON-file DB fallback used only when C `sqlite3` / `libsqlite3` is unavailable."""

from __future__ import annotations

import json
import re
import threading
from pathlib import Path
from typing import Any


class _Row(dict):
    def __getitem__(self, key: Any) -> Any:
        if isinstance(key, int):
            return list(self.values())[key]
        return self.get(key)


class _Cursor:
    def __init__(self, rows: list[_Row] | None = None, lastrowid: int | None = None) -> None:
        self._rows = rows or []
        self.lastrowid = lastrowid

    def fetchone(self) -> _Row | None:
        return self._rows[0] if self._rows else None

    def fetchall(self) -> list[_Row]:
        return list(self._rows)


class JsonConnection:
    """Minimal sqlite3-compatible connection backed by a JSON dict persisted to disk."""

    _TABLES = (
        "messages", "runs", "tool_invocations", "approvals",
        "memories", "notes", "tasks", "settings", "tool_configs",
        "pairing_codes", "devices", "agent_goals", "agent_steps",
        "users", "sessions", "auth_tokens", "device_tokens",
        "conversations", "api_credentials", "agent_tasks",
        "activity_logs", "user_devices",
    )
    _PK_MAP = {
        "messages": "id",
        "runs": "id",
        "tool_invocations": "id",
        "approvals": "id",
        "memories": "id",
        "notes": "id",
        "tasks": "id",
        "settings": "key",
        "tool_configs": "tool_name",
        "pairing_codes": "id",
        "devices": "id",
        "agent_goals": "id",
        "agent_steps": "id",
        "users": "id",
        "sessions": "id",
        "auth_tokens": "id",
        "device_tokens": "id",
        "conversations": "id",
        "api_credentials": "id",
        "agent_tasks": "id",
        "activity_logs": "id",
        "user_devices": "id",
    }

    def __init__(self, path: str) -> None:
        self.path = path
        self._lock = threading.RLock()
        self._data: dict[str, list[dict[str, Any]]] = {t: [] for t in self._TABLES}
        self._seq: dict[str, int] = {"messages": 0}
        self._load()

    def _load(self) -> None:
        if self.path == ":memory:":
            return
        p = Path(self.path)
        if p.is_file():
            try:
                raw = json.loads(p.read_text(encoding="utf-8"))
                if isinstance(raw, dict) and "tables" in raw:
                    for t in self._TABLES:
                        self._data[t] = list(raw["tables"].get(t, []))
                    self._seq = dict(raw.get("seq", {"messages": len(self._data["messages"])}))
            except Exception:
                pass

    def commit(self) -> None:
        if self.path == ":memory:":
            return
        with self._lock:
            p = Path(self.path)
            p.parent.mkdir(parents=True, exist_ok=True)
            tmp = p.with_suffix(".tmp")
            tmp.write_text(json.dumps({"tables": self._data, "seq": self._seq}, default=str), encoding="utf-8")
            tmp.replace(p)

    def rollback(self) -> None:
        pass

    def close(self) -> None:
        pass

    def executescript(self, _sql: str) -> None:
        for t in self._TABLES:
            self._data.setdefault(t, [])

    def execute(self, sql: str, params: tuple[Any, ...] | list[Any] = ()) -> _Cursor:
        s = " ".join(sql.strip().split())
        s_low = s.lower()
        params = list(params)

        if s_low.startswith("pragma "):
            return _Cursor()

        if s_low.startswith("insert or ignore into "):
            return self._handle_insert(s, params, mode="ignore")
        if s_low.startswith("insert into "):
            return self._handle_insert(s, params, mode="upsert" if "on conflict" in s_low else "normal")
        if s_low.startswith("update "):
            return self._handle_update(s, params)
        if s_low.startswith("delete from "):
            return self._handle_delete(s, params)
        if s_low.startswith("select "):
            return self._handle_select(s, params)
        return _Cursor()

    @staticmethod
    def _split_values(vals_str: str) -> list[str]:
        parts: list[str] = []
        buf: list[str] = []
        in_str = False
        for ch in vals_str:
            if ch == "'":
                in_str = not in_str
                buf.append(ch)
            elif ch == "," and not in_str:
                parts.append("".join(buf).strip())
                buf = []
            else:
                buf.append(ch)
        if buf:
            parts.append("".join(buf).strip())
        return parts

    def _handle_insert(self, s: str, params: list[Any], mode: str) -> _Cursor:
        m = re.match(r"INSERT(?:\s+OR\s+IGNORE)?\s+INTO\s+(\w+)\s*\(([^)]+)\)\s*VALUES\s*\((.+?)\)(?:\s+ON\s+CONFLICT.*)?$", s, re.IGNORECASE)
        if not m:
            return _Cursor()
        table = m.group(1)
        cols = [c.strip() for c in m.group(2).split(",")]
        raw_vals = self._split_values(m.group(3))
        row: dict[str, Any] = {}
        pi = 0
        for col, rv in zip(cols, raw_vals):
            if rv == "?":
                row[col] = params[pi]
                pi += 1
            elif rv.upper() == "NULL":
                row[col] = None
            elif rv.startswith("'") and rv.endswith("'"):
                row[col] = rv[1:-1]
            else:
                try:
                    row[col] = int(rv)
                except ValueError:
                    row[col] = rv

        rows = self._data.setdefault(table, [])
        pk = self._PK_MAP.get(table, "id")
        lastrowid = None

        if table == "messages" and "id" not in row:
            self._seq["messages"] = self._seq.get("messages", 0) + 1
            row["id"] = self._seq["messages"]
            lastrowid = row["id"]
            rows.append(row)
            return _Cursor(lastrowid=lastrowid)

        pk_val = row.get(pk)
        existing_idx = next((i for i, r in enumerate(rows) if r.get(pk) == pk_val), None)
        if existing_idx is not None:
            if mode == "ignore":
                return _Cursor()
            if mode == "upsert":
                rows[existing_idx].update(row)
                return _Cursor()
        rows.append(row)
        return _Cursor(lastrowid=lastrowid)

    def _handle_update(self, s: str, params: list[Any]) -> _Cursor:
        m = re.match(r"UPDATE\s+(\w+)\s+SET\s+(.+?)\s+WHERE\s+(\w+)\s*=\s*\?$", s, re.IGNORECASE)
        if not m:
            return _Cursor()
        table, set_clause, where_col = m.group(1), m.group(2), m.group(3)
        assignments = [a.strip() for a in set_clause.split(",")]
        updates: dict[str, Any] = {}
        pi = 0
        for a in assignments:
            col, expr = [x.strip() for x in a.split("=", 1)]
            if expr == "?":
                updates[col] = params[pi]
                pi += 1
            elif expr.upper() == "NULL":
                updates[col] = None
            elif expr.startswith("'") and expr.endswith("'"):
                updates[col] = expr[1:-1]
            else:
                try:
                    updates[col] = int(expr)
                except ValueError:
                    updates[col] = expr
        where_val = params[pi]
        for r in self._data.get(table, []):
            if r.get(where_col) == where_val:
                r.update(updates)
        return _Cursor()

    def _handle_delete(self, s: str, params: list[Any]) -> _Cursor:
        m = re.match(r"DELETE\s+FROM\s+(\w+)\s+WHERE\s+(\w+)\s*=\s*\?$", s, re.IGNORECASE)
        if not m:
            return _Cursor()
        table, where_col = m.group(1), m.group(2)
        where_val = params[0]
        self._data[table] = [r for r in self._data.get(table, []) if r.get(where_col) != where_val]
        return _Cursor()

    def _handle_select(self, s: str, params: list[Any]) -> _Cursor:
        # Handle nested messages query: SELECT * FROM (SELECT * FROM messages ORDER BY id DESC LIMIT ?) ORDER BY id ASC
        nested = re.match(r"SELECT \* FROM \(SELECT \* FROM (\w+) ORDER BY (\w+) DESC LIMIT \?\)(?:\s+AS\s+\w+)? ORDER BY (\w+) ASC", s, re.IGNORECASE)
        if nested:
            table, col1, col2 = nested.group(1), nested.group(2), nested.group(3)
            limit = int(params[0])
            rows = sorted(self._data.get(table, []), key=lambda r: r.get(col1, 0), reverse=True)[:limit]
            rows = sorted(rows, key=lambda r: r.get(col2, 0))
            return _Cursor([_Row(r) for r in rows])

        m = re.match(
            r"SELECT\s+(.+?)\s+FROM\s+(\w+)(?:\s+WHERE\s+(.+?))?(?:\s+ORDER\s+BY\s+(\w+)\s+(ASC|DESC))?(?:\s+LIMIT\s+\?)?$",
            s,
            re.IGNORECASE,
        )
        if not m:
            return _Cursor()
        sel_cols, table, where_clause, order_col, order_dir = m.groups()
        rows = list(self._data.get(table, []))
        pi = 0

        if where_clause:
            cond = re.match(r"(\w+)\s*=\s*(.+)$", where_clause.strip())
            if cond:
                wcol, wexpr = cond.group(1), cond.group(2).strip()
                if wexpr == "?":
                    wval = params[pi]
                    pi += 1
                elif wexpr.startswith("'") and wexpr.endswith("'"):
                    wval = wexpr[1:-1]
                else:
                    wval = wexpr
                rows = [r for r in rows if r.get(wcol) == wval]

        if order_col:
            rows = sorted(rows, key=lambda r: str(r.get(order_col) or ""), reverse=(order_dir.upper() == "DESC"))

        if s.lower().endswith("limit ?") and pi < len(params):
            rows = rows[: int(params[pi])]

        if sel_cols.strip() == "*":
            return _Cursor([_Row(r) for r in rows])
        cols = [c.strip() for c in sel_cols.split(",")]
        return _Cursor([_Row({c: r.get(c) for c in cols}) for r in rows])

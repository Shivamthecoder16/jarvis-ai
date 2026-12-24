"""Phase 3A: Safe File Agent & SSRF-protected Web Fetcher.

- File operations stay strictly inside a sandboxed directory (path traversal blocked).
- Overwriting or deleting existing documents requires explicit permission/approval.
- Web fetch blocks localhost, private/loopback/link-local IPs (SSRF protection) and honestly
  reports offline/network failures without fabricating webpage content.
"""

from __future__ import annotations

import html
import ipaddress
import re
import socket
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any


class SafeFileAgent:
    """Sandboxed document create/read/search helper."""

    def __init__(self, root_dir: str | Path) -> None:
        self.root_dir = Path(root_dir).resolve()
        self.root_dir.mkdir(parents=True, exist_ok=True)

    def _safe_path(self, rel_path: str) -> Path:
        raw = (rel_path or "").strip().lstrip("/")
        if not raw or ".." in Path(raw).parts:
            raise ValueError("Invalid or unsafe file path (path traversal blocked).")
        target = (self.root_dir / raw).resolve()
        try:
            target.relative_to(self.root_dir)
        except ValueError as exc:
            raise ValueError("File path escapes sandbox root.") from exc
        return target

    def create_document(self, rel_path: str, content: str, overwrite: bool = False) -> dict[str, Any]:
        target = self._safe_path(rel_path)
        if target.exists() and not overwrite:
            raise PermissionError(
                f"File '{rel_path}' already exists. Explicit overwrite approval is required."
            )
        target.parent.mkdir(parents=True, exist_ok=True)
        data = content or ""
        target.write_text(data, encoding="utf-8")
        return {
            "path": str(target.relative_to(self.root_dir)),
            "bytes": len(data.encode("utf-8")),
            "overwritten": bool(overwrite),
        }

    def read_document(self, rel_path: str, max_chars: int = 12000) -> dict[str, Any]:
        target = self._safe_path(rel_path)
        if not target.is_file():
            raise FileNotFoundError(f"Document '{rel_path}' not found.")
        text = target.read_text(encoding="utf-8", errors="replace")
        truncated = len(text) > max_chars
        return {
            "path": str(target.relative_to(self.root_dir)),
            "content": text[:max_chars],
            "total_chars": len(text),
            "truncated": truncated,
        }

    def search_documents(self, query: str, limit: int = 20) -> dict[str, Any]:
        q = (query or "").strip().lower()
        matches: list[dict[str, Any]] = []
        if not q:
            return {"query": query, "matches": []}
        for p in sorted(self.root_dir.rglob("*")):
            if not p.is_file():
                continue
            rel = str(p.relative_to(self.root_dir))
            try:
                content = p.read_text(encoding="utf-8", errors="replace")
            except Exception:
                continue
            if q in rel.lower() or q in content.lower():
                idx = content.lower().find(q)
                snippet = content[max(0, idx - 60): idx + 120].replace("\n", " ") if idx >= 0 else ""
                matches.append({"path": rel, "snippet": snippet})
                if len(matches) >= limit:
                    break
        return {"query": query, "matches": matches}


def _assert_safe_public_url(url: str) -> str:
    parsed = urllib.parse.urlparse((url or "").strip())
    if parsed.scheme not in ("https", "http"):
        raise ValueError("Only http:// and https:// URLs are allowed.")
    host = (parsed.hostname or "").strip().lower()
    if not host or host in ("localhost", "localhost.localdomain"):
        raise ValueError("Access to localhost/internal URLs is blocked.")
    try:
        ip = ipaddress.ip_address(host)
        if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_reserved:
            raise ValueError(f"Access to non-public IP '{host}' is blocked.")
    except ValueError as exc:
        if "blocked" in str(exc):
            raise
        # Hostname, resolve safely if possible
        try:
            resolved = socket.getaddrinfo(host, None)[0][4][0]
            ip = ipaddress.ip_address(resolved)
            if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_reserved:
                raise ValueError(f"Hostname '{host}' resolves to a non-public IP and is blocked.")
        except socket.gaierror:
            pass  # Let actual fetch report DNS/offline honestly
    return parsed.geturl()


def _strip_html(raw_html: str) -> str:
    cleaned = re.sub(r"<(script|style|noscript)[^>]*>.*?</\1>", " ", raw_html, flags=re.IGNORECASE | re.DOTALL)
    cleaned = re.sub(r"<[^>]+>", " ", cleaned)
    return re.sub(r"\s+", " ", html.unescape(cleaned)).strip()


def fetch_webpage_safe(url: str, timeout: float = 10.0, max_chars: int = 8000) -> dict[str, Any]:
    """Safely fetches a public webpage and extracts readable text. Honest error on offline."""
    safe_url = _assert_safe_public_url(url)
    req = urllib.request.Request(safe_url, headers={"User-Agent": "JARVIS-Agent/2.0"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read(256 * 1024).decode("utf-8", errors="replace")
            title_m = re.search(r"<title[^>]*>(.*?)</title>", raw, flags=re.IGNORECASE | re.DOTALL)
            title = html.unescape(title_m.group(1)).strip() if title_m else safe_url
            text = _strip_html(raw)
            return {
                "ok": True,
                "url": safe_url,
                "title": title,
                "text": text[:max_chars],
                "truncated": len(text) > max_chars,
                "is_simulated": False,
            }
    except (urllib.error.URLError, TimeoutError, OSError) as exc:
        return {
            "ok": False,
            "url": safe_url,
            "error": f"Network/fetch unavailable: {exc}",
            "is_simulated": False,
            "note": "No simulated webpage content was fabricated.",
        }

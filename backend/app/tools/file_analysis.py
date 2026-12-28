"""Safe file analysis tool for user-selected text, data, code, and PDF files (LOW risk)."""

from __future__ import annotations

import csv
import io
import json
import re
import zlib
from collections import Counter
from typing import Any

from app.config import settings

_ALLOWED_EXTENSIONS = {
    ".txt",
    ".md",
    ".json",
    ".csv",
    ".py",
    ".ts",
    ".tsx",
    ".js",
    ".jsx",
    ".log",
    ".yaml",
    ".yml",
    ".toml",
    ".ini",
    ".sql",
    ".html",
    ".css",
    ".pdf",
}

_STOP_WORDS = {
    "the", "and", "for", "that", "this", "with", "from", "are", "was", "were", "have",
    "has", "had", "not", "but", "you", "your", "can", "will", "into", "about", "there",
    "their", "they", "them", "been", "also", "more", "when", "what", "which", "would",
}


def extract_pdf_text_bytes(raw: bytes, max_chars: int = 30000) -> tuple[str, int]:
    """Extract text from PDF bytes using pypdf if installed, with a safe stdlib fallback.
    Returns (extracted_text, page_count_estimate).
    """
    if not raw or not raw.startswith(b"%PDF"):
        raise ValueError("Uploaded file is not a valid PDF.")

    # 1. Preferred: pypdf / PyPDF2 when available
    try:
        import pypdf  # type: ignore
        reader = pypdf.PdfReader(io.BytesIO(raw))
        pages = []
        for page in reader.pages[:40]:
            t = (page.extract_text() or "").strip()
            if t:
                pages.append(t)
        joined = "\n\n".join(pages)[:max_chars]
        if joined.strip():
            return joined, len(reader.pages)
    except Exception:
        pass

    # 2. Pure-stdlib fallback: inflate FlateDecode streams and extract literal strings in (...) Tj / TJ
    page_est = max(1, len(re.findall(rb"/Type\s*/Page\b", raw)))
    chunks: list[str] = []
    for match in re.finditer(rb"stream\r?\n(.*?)\r?\nendstream", raw, flags=re.S):
        stream_data = match.group(1)
        try:
            decoded = zlib.decompress(stream_data)
        except Exception:
            decoded = stream_data
        # Extract printable PDF text tokens
        for tok in re.findall(rb"\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*Tj", decoded):
            s = tok.replace(rb"\n", b"\n").replace(rb"\(", b"(").replace(rb"\)", b")")
            try:
                txt = s.decode("latin-1", errors="ignore").strip()
                if txt:
                    chunks.append(txt)
            except Exception:
                continue
        if sum(len(c) for c in chunks) >= max_chars:
            break

    extracted = re.sub(r"\s+", " ", " ".join(chunks)).strip()[:max_chars]
    if not extracted:
        raise ValueError(
            "Could not extract readable text from this PDF (it may be scanned images or encrypted)."
        )
    return extracted, page_est


def analyze_file_content(filename: str, content: str) -> dict[str, Any]:
    safe_name = (filename or "untitled.txt").split("/")[-1].split("\\")[-1].strip() or "untitled.txt"
    dot_idx = safe_name.rfind(".")
    ext = safe_name[dot_idx:].lower() if dot_idx != -1 else ".txt"

    if ext not in _ALLOWED_EXTENSIONS:
        raise ValueError(
            f"Unsupported file extension '{ext}'. Allowed types: {', '.join(sorted(_ALLOWED_EXTENSIONS))}"
        )

    encoded_size = len(content.encode("utf-8"))
    if encoded_size > settings.max_file_bytes:
        raise ValueError(
            f"File exceeds safe size limit ({settings.max_file_bytes} bytes)."
        )

    lines = content.splitlines()
    non_empty_lines = [ln for ln in lines if ln.strip()]
    words = re.findall(r"[A-Za-z0-9_']+", content)
    keywords = [w.lower() for w in words if len(w) >= 4 and w.lower() not in _STOP_WORDS]
    top_terms = [{"term": k, "count": c} for k, c in Counter(keywords).most_common(8)]

    structure: dict[str, Any] = {"type": ext.lstrip(".")}

    if ext == ".json":
        try:
            parsed = json.loads(content)
            if isinstance(parsed, dict):
                structure["json_kind"] = "object"
                structure["top_level_keys"] = list(parsed.keys())[:20]
                structure["key_count"] = len(parsed)
            elif isinstance(parsed, list):
                structure["json_kind"] = "array"
                structure["item_count"] = len(parsed)
            else:
                structure["json_kind"] = type(parsed).__name__
        except json.JSONDecodeError as exc:
            structure["json_valid"] = False
            structure["json_error"] = str(exc)
    elif ext == ".csv":
        try:
            reader = csv.reader(io.StringIO(content))
            rows = list(reader)
            structure["row_count"] = max(0, len(rows) - 1) if rows else 0
            structure["columns"] = rows[0][:25] if rows else []
        except Exception as exc:
            structure["csv_error"] = str(exc)
    elif ext == ".md":
        headings = [ln.strip() for ln in lines if ln.lstrip().startswith("#")]
        structure["heading_count"] = len(headings)
        structure["headings"] = headings[:15]
    elif ext in (".py", ".ts", ".tsx", ".js", ".jsx"):
        fn_matches = re.findall(r"\b(?:def|function)\s+([A-Za-z_][A-Za-z0-9_]*)", content)
        cls_matches = re.findall(r"\bclass\s+([A-Za-z_][A-Za-z0-9_]*)", content)
        structure["functions_detected"] = fn_matches[:20]
        structure["classes_detected"] = cls_matches[:15]

    preview = "\n".join(lines[:10])
    if len(lines) > 10:
        preview += f"\n... ({len(lines) - 10} more lines)"

    return {
        "filename": safe_name,
        "extension": ext,
        "size_bytes": encoded_size,
        "line_count": len(lines),
        "non_empty_lines": len(non_empty_lines),
        "word_count": len(words),
        "char_count": len(content),
        "top_terms": top_terms,
        "structure": structure,
        "preview": preview,
    }


def file_analysis_tool(args: dict[str, Any]) -> dict[str, Any]:
    filename = str(args.get("filename", "untitled.txt"))
    content = str(args.get("content", ""))
    if not content:
        raise ValueError("Missing 'content' to analyze. Please select or upload a file.")
    return analyze_file_content(filename, content)

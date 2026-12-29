"""Zero-cost Semantic RAG (Retrieval-Augmented Generation) for JARVIS AI.

Features:
- Paragraph-aware chunking with overlap.
- Free Gemini `text-embedding-004` embeddings when GEMINI_API_KEY is available,
  with a deterministic pure-Python normalized hashed-ngram fallback so indexing
  and retrieval always work offline at ₹0 cost.
- Works identically on SQLite (local/tests) and Neon PostgreSQL (`DATABASE_URL`),
  and opportunistically enables native `pgvector` when the extension is available.
- Account-isolated by `owner_user_id`.
"""

from __future__ import annotations

import hashlib
import json
import math
import re
import uuid
from typing import Any
from urllib import error as url_error
from urllib import request as url_request

from app.database import Database, utc_now_iso

_GEMINI_EMBED_URL = (
    "https://generativelanguage.googleapis.com/v1beta/models/"
    "text-embedding-004:embedContent?key={api_key}"
)
_LOCAL_EMBED_MODEL = "local-hash-ngram-128"
_GEMINI_EMBED_MODEL = "gemini:text-embedding-004"
_LOCAL_DIMS = 128
_TOKEN_RE = re.compile(r"[a-z0-9]+")


def chunk_text(text: str, chunk_size: int = 700, overlap: int = 120) -> list[str]:
    """Split text into overlapping chunks preferring paragraph/sentence breaks."""
    cleaned = (text or "").replace("\r\n", "\n").strip()
    if not cleaned:
        return []
    if len(cleaned) <= chunk_size:
        return [cleaned]

    chunks: list[str] = []
    start = 0
    total = len(cleaned)
    step_floor = max(chunk_size // 3, 100)

    while start < total:
        end = min(start + chunk_size, total)
        if end < total:
            # Prefer breaking at paragraph, newline, or sentence end.
            window = cleaned[start:end]
            cut = max(
                window.rfind("\n\n"),
                window.rfind("\n"),
                window.rfind(". "),
                window.rfind("? "),
                window.rfind("! "),
            )
            if cut >= step_floor:
                end = start + cut + 1
        piece = cleaned[start:end].strip()
        if piece:
            chunks.append(piece)
        if end >= total:
            break
        start = max(end - overlap, start + 1)

    return chunks


def _normalize(vec: list[float]) -> list[float]:
    norm = math.sqrt(sum(v * v for v in vec))
    if norm <= 1e-12:
        return vec
    return [v / norm for v in vec]


def local_embed(text: str, dims: int = _LOCAL_DIMS) -> list[float]:
    """Deterministic zero-dependency normalized hashed unigram+bigram embedding."""
    tokens = _TOKEN_RE.findall((text or "").lower())
    if not tokens:
        return [0.0] * dims

    vec = [0.0] * dims
    features: list[tuple[str, float]] = [(tok, 1.0) for tok in tokens]
    for i in range(len(tokens) - 1):
        features.append((f"{tokens[i]}_{tokens[i + 1]}", 0.7))

    for feat, weight in features:
        digest = hashlib.blake2b(feat.encode("utf-8"), digest_size=8).digest()
        h = int.from_bytes(digest, "big")
        idx = h % dims
        sign = 1.0 if ((h >> 8) & 1) == 0 else -1.0
        vec[idx] += sign * weight

    return _normalize(vec)


def gemini_embed(text: str, api_key: str, timeout: float = 12.0) -> list[float] | None:
    """Call Google's free-tier text-embedding-004 endpoint. Returns None on failure."""
    key = (api_key or "").strip()
    if not key or not (text or "").strip():
        return None
    payload = json.dumps(
        {
            "model": "models/text-embedding-004",
            "content": {"parts": [{"text": text[:6000]}]},
        }
    ).encode("utf-8")
    req = url_request.Request(
        _GEMINI_EMBED_URL.format(api_key=key),
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with url_request.urlopen(req, timeout=timeout) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        values = data.get("embedding", {}).get("values")
        if isinstance(values, list) and values:
            return _normalize([float(v) for v in values])
    except (url_error.URLError, url_error.HTTPError, TimeoutError, ValueError, KeyError):
        return None
    return None


def cosine_similarity(a: list[float], b: list[float]) -> float:
    if not a or not b or len(a) != len(b):
        return 0.0
    dot = sum(x * y for x, y in zip(a, b))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    if na <= 1e-12 or nb <= 1e-12:
        return 0.0
    return dot / (na * nb)


class RAGStore:
    """Account-scoped document indexing and semantic retrieval over SQLite or Neon Postgres."""

    def __init__(self, db: Database, gemini_api_key: str = "") -> None:
        self.db = db
        self.gemini_api_key = (gemini_api_key or "").strip()
        self.pgvector_enabled = False
        self._try_enable_pgvector()

    def _try_enable_pgvector(self) -> None:
        """Safely enable native pgvector extension on PostgreSQL when supported."""
        if not getattr(self.db, "_pg_url", None):
            return
        try:
            with self.db.connect() as conn:
                conn.execute("CREATE EXTENSION IF NOT EXISTS vector")
            self.pgvector_enabled = True
        except Exception:
            self.pgvector_enabled = False

    def _embed(self, text: str, prefer_gemini: bool = True) -> tuple[list[float], str]:
        if prefer_gemini and self.gemini_api_key:
            vec = gemini_embed(text, self.gemini_api_key)
            if vec is not None:
                return vec, _GEMINI_EMBED_MODEL
        return local_embed(text), _LOCAL_EMBED_MODEL

    def index_document(
        self,
        title: str,
        content: str,
        owner_user_id: str = "public",
        source_type: str = "text",
        chunk_size: int = 700,
        overlap: int = 120,
    ) -> dict[str, Any]:
        clean_title = (title or "Untitled Document").strip()[:160]
        clean_content = (content or "").strip()
        if not clean_content:
            raise ValueError("Document content is empty.")

        chunks = chunk_text(clean_content, chunk_size=chunk_size, overlap=overlap)
        if not chunks:
            raise ValueError("Could not split document into indexable chunks.")
        # Cap chunks per document to keep free-tier storage & latency snappy.
        chunks = chunks[:80]

        owner = (owner_user_id or "public").strip() or "public"
        doc_id = f"doc_{uuid.uuid4().hex[:12]}"
        now = utc_now_iso()

        # Probe embedding backend once per document so every chunk shares the same vector space.
        first_vec, model_name = self._embed(chunks[0], prefer_gemini=bool(self.gemini_api_key))
        use_gemini = model_name == _GEMINI_EMBED_MODEL

        vectors: list[list[float]] = [first_vec]
        for ch in chunks[1:]:
            if use_gemini:
                vec = gemini_embed(ch, self.gemini_api_key)
                if vec is None:
                    # Fall back consistently to local vectors if rate-limited mid-document.
                    model_name = _LOCAL_EMBED_MODEL
                    use_gemini = False
                    vectors = [local_embed(c) for c in chunks]
                    break
                vectors.append(vec)
            else:
                vectors.append(local_embed(ch))

        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO knowledge_documents
                    (id, owner_user_id, title, source_type, chunk_count, char_count, embedding_model, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (doc_id, owner, clean_title, (source_type or "text")[:24], len(chunks), len(clean_content), model_name, now),
            )
            for idx, (chunk, vec) in enumerate(zip(chunks, vectors)):
                chunk_id = f"chk_{uuid.uuid4().hex[:12]}"
                conn.execute(
                    """
                    INSERT INTO knowledge_chunks
                        (id, document_id, owner_user_id, chunk_index, content, embedding_json, embedding_model, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        chunk_id,
                        doc_id,
                        owner,
                        idx,
                        chunk,
                        json.dumps([round(x, 6) for x in vec]),
                        model_name,
                        now,
                    ),
                )

        return {
            "id": doc_id,
            "owner_user_id": owner,
            "title": clean_title,
            "source_type": source_type,
            "chunk_count": len(chunks),
            "char_count": len(clean_content),
            "embedding_model": model_name,
            "created_at": now,
        }

    def list_documents(self, owner_user_id: str = "public", limit: int = 100) -> list[dict[str, Any]]:
        owner = (owner_user_id or "public").strip() or "public"
        with self.db.connect() as conn:
            rows = conn.execute(
                """
                SELECT id, owner_user_id, title, source_type, chunk_count, char_count, embedding_model, created_at
                FROM knowledge_documents
                WHERE owner_user_id = ?
                ORDER BY created_at DESC
                LIMIT ?
                """,
                (owner, max(1, min(int(limit), 200))),
            ).fetchall()
        return [
            {
                "id": r["id"],
                "owner_user_id": r["owner_user_id"],
                "title": r["title"],
                "source_type": r["source_type"],
                "chunk_count": int(r["chunk_count"]),
                "char_count": int(r["char_count"]),
                "embedding_model": r["embedding_model"],
                "created_at": r["created_at"],
            }
            for r in rows
        ]

    def delete_document(self, doc_id: str, owner_user_id: str = "public") -> bool:
        owner = (owner_user_id or "public").strip() or "public"
        with self.db.connect() as conn:
            existing = conn.execute(
                "SELECT id FROM knowledge_documents WHERE id = ? AND owner_user_id = ?",
                (doc_id, owner),
            ).fetchone()
            if not existing:
                return False
            conn.execute("DELETE FROM knowledge_chunks WHERE document_id = ? AND owner_user_id = ?", (doc_id, owner))
            conn.execute("DELETE FROM knowledge_documents WHERE id = ? AND owner_user_id = ?", (doc_id, owner))
        return True

    def search(
        self,
        query: str,
        owner_user_id: str = "public",
        top_k: int = 4,
        min_score: float = 0.08,
    ) -> list[dict[str, Any]]:
        clean_query = (query or "").strip()
        if not clean_query:
            return []
        owner = (owner_user_id or "public").strip() or "public"

        with self.db.connect() as conn:
            rows = conn.execute(
                """
                SELECT c.id, c.document_id, c.chunk_index, c.content, c.embedding_json, c.embedding_model,
                       d.title, d.source_type
                FROM knowledge_chunks c
                JOIN knowledge_documents d ON d.id = c.document_id
                WHERE c.owner_user_id = ?
                ORDER BY c.created_at DESC
                LIMIT 500
                """,
                (owner,),
            ).fetchall()

        if not rows:
            return []

        # Compute query embeddings lazily per distinct embedding_model present in the user's store.
        query_vecs: dict[str, list[float]] = {}
        scored: list[dict[str, Any]] = []
        for r in rows:
            model_name = r["embedding_model"] or _LOCAL_EMBED_MODEL
            if model_name not in query_vecs:
                if model_name == _GEMINI_EMBED_MODEL and self.gemini_api_key:
                    gv = gemini_embed(clean_query, self.gemini_api_key)
                    query_vecs[model_name] = gv if gv is not None else []
                else:
                    query_vecs[model_name] = local_embed(clean_query)
            qvec = query_vecs[model_name]
            if not qvec:
                continue
            try:
                cvec = json.loads(r["embedding_json"])
            except (TypeError, ValueError):
                continue
            score = cosine_similarity(qvec, cvec)
            # Mild lexical boost so exact names/numbers always rank high even with fallback vectors.
            q_tokens = set(_TOKEN_RE.findall(clean_query.lower()))
            if q_tokens:
                c_tokens = set(_TOKEN_RE.findall((r["content"] or "").lower()))
                overlap_ratio = len(q_tokens & c_tokens) / len(q_tokens)
                score = min(1.0, score + 0.25 * overlap_ratio)
            if score >= min_score:
                scored.append(
                    {
                        "chunk_id": r["id"],
                        "document_id": r["document_id"],
                        "title": r["title"],
                        "source_type": r["source_type"],
                        "chunk_index": int(r["chunk_index"]),
                        "content": r["content"],
                        "score": round(score, 4),
                        "embedding_model": model_name,
                    }
                )

        scored.sort(key=lambda item: item["score"], reverse=True)
        return scored[: max(1, min(int(top_k), 12))]

    def build_context_snippet(
        self,
        query: str,
        owner_user_id: str = "public",
        top_k: int = 3,
        max_chars: int = 2400,
    ) -> str:
        hits = self.search(query, owner_user_id=owner_user_id, top_k=top_k, min_score=0.14)
        if not hits:
            return ""
        lines = ["Relevant Knowledge Base Context (cite document titles when used):"]
        used = 0
        for h in hits:
            snippet = h["content"].strip()
            block = f"\n[{h['title']} — chunk #{h['chunk_index'] + 1}, score {h['score']:.2f}]\n{snippet}\n"
            if used + len(block) > max_chars:
                break
            lines.append(block)
            used += len(block)
        return "".join(lines).strip() if used > 0 else ""

    def status(self, owner_user_id: str = "public") -> dict[str, Any]:
        owner = (owner_user_id or "public").strip() or "public"
        with self.db.connect() as conn:
            doc_row = conn.execute(
                "SELECT COUNT(*) AS cnt FROM knowledge_documents WHERE owner_user_id = ?",
                (owner,),
            ).fetchone()
            chk_row = conn.execute(
                "SELECT COUNT(*) AS cnt FROM knowledge_chunks WHERE owner_user_id = ?",
                (owner,),
            ).fetchone()
        return {
            "embedding_backend": _GEMINI_EMBED_MODEL if self.gemini_api_key else _LOCAL_EMBED_MODEL,
            "pgvector_enabled": self.pgvector_enabled,
            "database_mode": "postgresql" if getattr(self.db, "_pg_url", None) else "sqlite",
            "document_count": int(doc_row["cnt"]) if doc_row else 0,
            "chunk_count": int(chk_row["cnt"]) if chk_row else 0,
            "cost": "₹0 (free tier + local fallback)",
        }

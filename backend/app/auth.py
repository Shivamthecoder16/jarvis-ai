"""Multi-user authentication, session management, encrypted credentials, and data isolation.

All crypto uses Python 3.12 stdlib (scrypt, sha256, hmac, secrets) so it works identically
on local SQLite and Cloud Run --no-build deployments without native wheel dependencies.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
import secrets
import threading
import time
import uuid
from collections import deque
from datetime import datetime, timedelta, timezone
from typing import Any

from fastapi import APIRouter, Header, HTTPException, Request

from app.database import Database, utc_now_iso
from app.email_service import is_brevo_configured, send_otp_email


def _sha256(val: str) -> str:
    return hashlib.sha256(val.encode("utf-8")).hexdigest()


def _parse_iso(ts: str | None) -> datetime | None:
    if not ts:
        return None
    try:
        dt = datetime.fromisoformat(ts)
        return dt if dt.tzinfo else dt.replace(tzinfo=timezone.utc)
    except ValueError:
        return None


def _extract_bearer(authorization: str | None) -> str | None:
    if not authorization:
        return None
    parts = authorization.strip().split(" ", 1)
    if len(parts) == 2 and parts[0].lower() == "bearer":
        return parts[1].strip()
    return None


def hash_password(password: str) -> str:
    if not password or len(password) < 8:
        raise ValueError("Password must be at least 8 characters long.")
    salt = secrets.token_bytes(16)
    derived = hashlib.scrypt(password.encode("utf-8"), salt=salt, n=16384, r=8, p=1, dklen=32)
    return f"scrypt$16384$8$1${base64.b64encode(salt).decode()}${base64.b64encode(derived).decode()}"


def verify_password(password: str, stored_hash: str) -> bool:
    try:
        algo, n_s, r_s, p_s, salt_b64, hash_b64 = stored_hash.split("$", 5)
        if algo != "scrypt":
            return False
        salt = base64.b64decode(salt_b64)
        expected = base64.b64decode(hash_b64)
        actual = hashlib.scrypt(
            password.encode("utf-8"),
            salt=salt,
            n=int(n_s),
            r=int(r_s),
            p=int(p_s),
            dklen=len(expected),
        )
        return hmac.compare_digest(actual, expected)
    except Exception:
        return False


class CredentialCipher:
    """Encrypt-then-MAC stream cipher using stdlib HMAC-SHA256 for per-user API credentials."""

    def __init__(self, master_secret: str | None = None) -> None:
        raw = (master_secret or os.getenv("JARVIS_CREDENTIAL_KEY") or "").strip()
        self.ephemeral_key = not bool(raw)
        seed = raw.encode("utf-8") if raw else secrets.token_bytes(32)
        self._enc_key = hashlib.sha256(b"enc:" + seed).digest()
        self._mac_key = hashlib.sha256(b"mac:" + seed).digest()

    def _keystream(self, nonce: bytes, length: int) -> bytes:
        out = bytearray()
        counter = 0
        while len(out) < length:
            blk = hmac.new(self._enc_key, nonce + counter.to_bytes(4, "big"), hashlib.sha256).digest()
            out.extend(blk)
            counter += 1
        return bytes(out[:length])

    def encrypt(self, plaintext: str) -> str:
        data = plaintext.encode("utf-8")
        nonce = secrets.token_bytes(16)
        stream = self._keystream(nonce, len(data))
        ct = bytes(a ^ b for a, b in zip(data, stream))
        mac = hmac.new(self._mac_key, b"v1" + nonce + ct, hashlib.sha256).digest()
        blob = b"v1" + nonce + mac + ct
        return base64.urlsafe_b64encode(blob).decode("ascii")

    def decrypt(self, token: str) -> str:
        blob = base64.urlsafe_b64decode(token.encode("ascii"))
        if len(blob) < 50 or blob[:2] != b"v1":
            raise ValueError("Invalid encrypted credential envelope.")
        nonce = blob[2:18]
        mac = blob[18:50]
        ct = blob[50:]
        expected = hmac.new(self._mac_key, b"v1" + nonce + ct, hashlib.sha256).digest()
        if not hmac.compare_digest(mac, expected):
            raise PermissionError("Credential integrity check failed.")
        stream = self._keystream(nonce, len(ct))
        return bytes(a ^ b for a, b in zip(ct, stream)).decode("utf-8")


class AuthRateLimiter:
    def __init__(self, max_attempts: int = 10, window_seconds: int = 60) -> None:
        self.max_attempts = max_attempts
        self.window_seconds = window_seconds
        self._lock = threading.Lock()
        self._hits: dict[str, deque[float]] = {}

    def allow(self, key: str) -> tuple[bool, int]:
        now = time.monotonic()
        cutoff = now - self.window_seconds
        with self._lock:
            dq = self._hits.setdefault(key, deque())
            while dq and dq[0] <= cutoff:
                dq.popleft()
            if len(dq) >= self.max_attempts:
                return False, max(1, int(self.window_seconds - (now - dq[0])))
            dq.append(now)
            return True, 0


class MultiUserService:
    """Strict owner-scoped auth, sessions, credentials, devices, and account data."""

    def __init__(
        self,
        db: Database,
        session_ttl_hours: int = 24 * 7,
        device_token_ttl_days: int = 30,
        cipher: CredentialCipher | None = None,
    ) -> None:
        self.db = db
        self.session_ttl_hours = session_ttl_hours
        self.device_token_ttl_days = device_token_ttl_days
        self.cipher = cipher or CredentialCipher()
        self.rate_limiter = AuthRateLimiter(max_attempts=15, window_seconds=60)

    # --- Audit Logging ---
    def log_activity(
        self,
        owner_user_id: str,
        action: str,
        resource_type: str = "",
        resource_id: str = "",
        actor_type: str = "user",
        actor_id: str = "",
        metadata: dict[str, Any] | None = None,
    ) -> None:
        log_id = f"act_{uuid.uuid4().hex[:12]}"
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO activity_logs (
                    id, owner_user_id, actor_type, actor_id, action,
                    resource_type, resource_id, metadata_json, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    log_id,
                    owner_user_id,
                    actor_type,
                    actor_id or owner_user_id,
                    action,
                    resource_type,
                    resource_id,
                    json.dumps(metadata or {}),
                    utc_now_iso(),
                ),
            )

    def list_activity(self, owner_user_id: str, limit: int = 50) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            rows = conn.execute(
                "SELECT * FROM activity_logs WHERE owner_user_id = ? ORDER BY created_at DESC LIMIT ?",
                (owner_user_id, limit),
            ).fetchall()
        return [
            {
                "id": r["id"],
                "action": r["action"],
                "actor_type": r["actor_type"],
                "resource_type": r["resource_type"],
                "resource_id": r["resource_id"],
                "metadata": json.loads(r["metadata_json"] or "{}"),
                "created_at": r["created_at"],
            }
            for r in rows
        ]

    # --- Users & Sessions ---
    def issue_otp_challenge(self, user_id: str, email: str, purpose: str = "login", ttl_minutes: int = 10) -> dict[str, Any]:
        clean_purpose = "signup" if purpose == "signup" else "login"
        db_purpose = f"otp_{clean_purpose}"
        code = f"{secrets.randbelow(1_000_000):06d}"
        cid = f"otp_{uuid.uuid4().hex[:14]}"
        now = datetime.now(timezone.utc)
        expires = now + timedelta(minutes=ttl_minutes)
        token_hash = _sha256(f"{cid}:{db_purpose}:{code}")
        with self.db.connect() as conn:
            # Invalidate any older unused OTP challenges for this user & purpose
            conn.execute(
                "UPDATE auth_tokens SET used_at = ? WHERE user_id = ? AND purpose = ? AND used_at IS NULL",
                (now.isoformat(), user_id, db_purpose),
            )
            conn.execute(
                """
                INSERT INTO auth_tokens (id, user_id, purpose, token_hash, expires_at, used_at, created_at)
                VALUES (?, ?, ?, ?, ?, NULL, ?)
                """,
                (cid, user_id, db_purpose, token_hash, expires.isoformat(), now.isoformat()),
            )
        sent, err = send_otp_email(email, code, purpose=clean_purpose)
        if not sent:
            with self.db.connect() as conn:
                conn.execute("UPDATE auth_tokens SET used_at = ? WHERE id = ?", (now.isoformat(), cid))
            raise RuntimeError(err or "Failed to send verification email.")
        return {
            "otp_required": True,
            "challenge_id": cid,
            "email": email,
            "purpose": clean_purpose,
            "expires_in_seconds": ttl_minutes * 60,
            "expires_at": expires.isoformat(),
        }

    def verify_otp_challenge(
        self,
        challenge_id: str,
        code: str,
        user_agent: str = "",
        ip_address: str = "",
    ) -> dict[str, Any]:
        cid = (challenge_id or "").strip()
        clean_code = "".join(ch for ch in (code or "") if ch.isdigit())
        if not cid or len(clean_code) != 6:
            raise ValueError("Please enter the 6-digit verification code.")
        now = datetime.now(timezone.utc)
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM auth_tokens WHERE id = ?", (cid,)).fetchone()
            if not row or not str(row["purpose"]).startswith("otp_"):
                raise PermissionError("Invalid or expired verification challenge.")
            if row["used_at"]:
                raise PermissionError("This verification code has already been used.")
            exp = _parse_iso(row["expires_at"])
            if not exp or now >= exp:
                raise PermissionError("Verification code expired. Please request a new one.")
            expected_hash = str(row["token_hash"])
            actual_hash = _sha256(f"{cid}:{row['purpose']}:{clean_code}")
            if not hmac.compare_digest(actual_hash, expected_hash):
                raise PermissionError("Incorrect verification code.")
            user_id = str(row["user_id"])
            conn.execute("UPDATE auth_tokens SET used_at = ? WHERE id = ?", (now.isoformat(), cid))
            conn.execute("UPDATE users SET email_verified = 1, updated_at = ? WHERE id = ?", (now.isoformat(), user_id))
        session = self._create_session(user_id, user_agent=user_agent, ip_address=ip_address)
        event = "user.signup_otp_verified" if row["purpose"] == "otp_signup" else "user.login_otp_verified"
        self.log_activity(user_id, event, "session", session["session_id"])
        return {"user": self.get_user_public(user_id), "session": session}

    def resend_otp_challenge(self, challenge_id: str) -> dict[str, Any]:
        cid = (challenge_id or "").strip()
        if not cid:
            raise ValueError("Missing verification challenge ID.")
        now = datetime.now(timezone.utc)
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM auth_tokens WHERE id = ?", (cid,)).fetchone()
            if not row or not str(row["purpose"]).startswith("otp_"):
                raise PermissionError("Verification session not found. Please sign in again.")
            created = _parse_iso(row["created_at"])
            if created and (now - created).total_seconds() < 30:
                wait = max(1, int(30 - (now - created).total_seconds()))
                raise RuntimeError(f"Please wait {wait}s before requesting another code.")
            user_id = str(row["user_id"])
            purpose = "signup" if row["purpose"] == "otp_signup" else "login"
            u = conn.execute("SELECT email, status FROM users WHERE id = ?", (user_id,)).fetchone()
        if not u or u["status"] != "active":
            raise PermissionError("Account is not active.")
        return self.issue_otp_challenge(user_id, str(u["email"]), purpose=purpose)

    def register(self, email: str, password: str, display_name: str = "") -> dict[str, Any]:
        clean_email = (email or "").strip().lower()
        if "@" not in clean_email or len(clean_email) < 5:
            raise ValueError("A valid email address is required.")
        pw_hash = hash_password(password)
        user_id = f"usr_{uuid.uuid4().hex[:12]}"
        now = utc_now_iso()
        with self.db.connect() as conn:
            existing = conn.execute("SELECT id FROM users WHERE email = ?", (clean_email,)).fetchone()
            if existing:
                raise ValueError("An account with this email already exists.")
            conn.execute(
                """
                INSERT INTO users (id, email, display_name, password_hash, email_verified, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 0, 'active', ?, ?)
                """,
                (user_id, clean_email, (display_name or clean_email.split("@")[0])[:80], pw_hash, now, now),
            )
        self.log_activity(user_id, "user.registered", "user", user_id)
        if is_brevo_configured():
            return self.issue_otp_challenge(user_id, clean_email, purpose="signup")
        verify_tok = self._create_auth_token(user_id, "email_verify", ttl_minutes=60 * 24)
        session = self._create_session(user_id)
        return {
            "user": self.get_user_public(user_id),
            "session": session,
            "email_verification": {
                "delivery_mode": "stub_not_sent",
                "verification_token": verify_tok["raw_token"],
                "expires_at": verify_tok["expires_at"],
            },
        }

    def login(self, email: str, password: str, user_agent: str = "", ip_address: str = "") -> dict[str, Any]:
        clean_email = (email or "").strip().lower()
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM users WHERE email = ?", (clean_email,)).fetchone()
        if not row or not verify_password(password, str(row["password_hash"])):
            raise PermissionError("Invalid email or password.")
        if row["status"] != "active":
            raise PermissionError("Account is not active.")
        if is_brevo_configured():
            return self.issue_otp_challenge(str(row["id"]), clean_email, purpose="login")
        session = self._create_session(row["id"], user_agent=user_agent, ip_address=ip_address)
        self.log_activity(row["id"], "user.login", "session", session["session_id"])
        return {"user": self.get_user_public(row["id"]), "session": session}

    def _create_session(self, user_id: str, user_agent: str = "", ip_address: str = "") -> dict[str, Any]:
        sid = f"ses_{uuid.uuid4().hex[:12]}"
        raw_token = secrets.token_urlsafe(32)
        now = datetime.now(timezone.utc)
        expires = now + timedelta(hours=self.session_ttl_hours)
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO sessions (id, user_id, token_hash, user_agent, ip_address, created_at, expires_at, revoked_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, NULL)
                """,
                (sid, user_id, _sha256(raw_token), user_agent[:200], ip_address[:64], now.isoformat(), expires.isoformat()),
            )
        return {"session_id": sid, "access_token": raw_token, "expires_at": expires.isoformat()}

    def authenticate_session(self, raw_token: str | None) -> dict[str, Any]:
        if not raw_token or not raw_token.strip():
            raise PermissionError("Authentication required.")
        target_hash = _sha256(raw_token.strip())
        now = datetime.now(timezone.utc)
        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM sessions").fetchall()
            matched = None
            for r in rows:
                if hmac.compare_digest(str(r["token_hash"]), target_hash):
                    matched = r
                    break
        if not matched:
            raise PermissionError("Invalid session token.")
        if matched["revoked_at"]:
            raise PermissionError("Session has been revoked.")
        exp = _parse_iso(matched["expires_at"])
        if not exp or now >= exp:
            raise PermissionError("Session has expired.")
        user = self.get_user_public(matched["user_id"])
        if not user or user["status"] != "active":
            raise PermissionError("Account is inactive.")
        return {"session_id": matched["id"], "user": user}

    def logout(self, session_id: str, owner_user_id: str) -> dict[str, Any]:
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                "UPDATE sessions SET revoked_at = ? WHERE id = ? AND user_id = ?",
                (now, session_id, owner_user_id),
            )
        self.log_activity(owner_user_id, "user.logout", "session", session_id)
        return {"revoked": True, "session_id": session_id}

    def logout_all(self, owner_user_id: str, revoke_devices: bool = False) -> dict[str, Any]:
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                "UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
                (now, owner_user_id),
            )
            if revoke_devices:
                conn.execute(
                    "UPDATE device_tokens SET revoked_at = ? WHERE owner_user_id = ? AND revoked_at IS NULL",
                    (now, owner_user_id),
                )
                conn.execute(
                    "UPDATE user_devices SET status = 'revoked', revoked_at = ? WHERE owner_user_id = ? AND status = 'active'",
                    (now, owner_user_id),
                )
        self.log_activity(owner_user_id, "user.logout_all", "user", owner_user_id, metadata={"revoke_devices": revoke_devices})
        return {"revoked_all_sessions": True, "revoked_devices": revoke_devices}

    def _create_auth_token(self, user_id: str, purpose: str, ttl_minutes: int = 30) -> dict[str, Any]:
        tid = f"atk_{uuid.uuid4().hex[:12]}"
        raw = secrets.token_urlsafe(24)
        now = datetime.now(timezone.utc)
        expires = now + timedelta(minutes=ttl_minutes)
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO auth_tokens (id, user_id, purpose, token_hash, expires_at, used_at, created_at)
                VALUES (?, ?, ?, ?, ?, NULL, ?)
                """,
                (tid, user_id, purpose, _sha256(raw), expires.isoformat(), now.isoformat()),
            )
        return {"id": tid, "raw_token": raw, "expires_at": expires.isoformat()}

    def _consume_auth_token(self, raw_token: str, purpose: str) -> str:
        target_hash = _sha256((raw_token or "").strip())
        now = datetime.now(timezone.utc)
        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM auth_tokens WHERE purpose = ?", (purpose,)).fetchall()
            matched = None
            for r in rows:
                if hmac.compare_digest(str(r["token_hash"]), target_hash):
                    matched = r
                    break
            if not matched:
                raise PermissionError("Invalid token.")
            if matched["used_at"]:
                raise PermissionError("Token has already been used.")
            exp = _parse_iso(matched["expires_at"])
            if not exp or now >= exp:
                raise PermissionError("Token has expired.")
            conn.execute("UPDATE auth_tokens SET used_at = ? WHERE id = ?", (now.isoformat(), matched["id"]))
            return str(matched["user_id"])

    def verify_email(self, raw_token: str) -> dict[str, Any]:
        user_id = self._consume_auth_token(raw_token, "email_verify")
        with self.db.connect() as conn:
            conn.execute("UPDATE users SET email_verified = 1, updated_at = ? WHERE id = ?", (utc_now_iso(), user_id))
        self.log_activity(user_id, "user.email_verified", "user", user_id)
        return {"verified": True, "user": self.get_user_public(user_id)}

    def request_password_reset(self, email: str) -> dict[str, Any]:
        clean = (email or "").strip().lower()
        with self.db.connect() as conn:
            row = conn.execute("SELECT id FROM users WHERE email = ?", (clean,)).fetchone()
        if not row:
            return {"ok": True, "delivery_mode": "stub_not_sent"}
        tok = self._create_auth_token(row["id"], "password_reset", ttl_minutes=30)
        self.log_activity(row["id"], "user.password_reset_requested", "user", row["id"])
        return {
            "ok": True,
            "delivery_mode": "stub_not_sent",
            "reset_token": tok["raw_token"],
            "expires_at": tok["expires_at"],
        }

    def confirm_password_reset(self, raw_token: str, new_password: str) -> dict[str, Any]:
        pw_hash = hash_password(new_password)
        user_id = self._consume_auth_token(raw_token, "password_reset")
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute("UPDATE users SET password_hash = ?, updated_at = ? WHERE id = ?", (pw_hash, now, user_id))
            conn.execute("UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL", (now, user_id))
        self.log_activity(user_id, "user.password_reset_completed", "user", user_id)
        return {"reset": True, "sessions_revoked": True}

    def get_user_public(self, user_id: str) -> dict[str, Any] | None:
        with self.db.connect() as conn:
            r = conn.execute("SELECT * FROM users WHERE id = ?", (user_id,)).fetchone()
        if not r:
            return None
        return {
            "id": r["id"],
            "email": r["email"],
            "display_name": r["display_name"],
            "email_verified": bool(r["email_verified"]),
            "status": r["status"],
            "created_at": r["created_at"],
        }

    # --- Owner-Scoped Conversations ---
    def create_conversation(self, owner_user_id: str, title: str, messages: list[dict[str, Any]] | None = None) -> dict[str, Any]:
        cid = f"conv_{uuid.uuid4().hex[:12]}"
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO conversations (id, owner_user_id, title, messages_json, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (cid, owner_user_id, (title or "New Conversation")[:120], json.dumps(messages or []), now, now),
            )
        self.log_activity(owner_user_id, "conversation.created", "conversation", cid)
        return self.get_conversation(owner_user_id, cid)  # type: ignore[return-value]

    def list_conversations(self, owner_user_id: str, query: str = "") -> list[dict[str, Any]]:
        q = (query or "").strip().lower()
        with self.db.connect() as conn:
            rows = conn.execute(
                "SELECT * FROM conversations WHERE owner_user_id = ? ORDER BY updated_at DESC",
                (owner_user_id,),
            ).fetchall()
        out = []
        for r in rows:
            title = str(r["title"] or "")
            msgs_raw = str(r["messages_json"] or "[]")
            if q and q not in title.lower() and q not in msgs_raw.lower():
                continue
            out.append(
                {
                    "id": r["id"],
                    "title": title,
                    "messages": json.loads(msgs_raw),
                    "created_at": r["created_at"],
                    "updated_at": r["updated_at"],
                }
            )
        return out

    def update_conversation(
        self,
        owner_user_id: str,
        conv_id: str,
        title: str | None = None,
        messages: list[dict[str, Any]] | None = None,
    ) -> dict[str, Any] | None:
        existing = self.get_conversation(owner_user_id, conv_id)
        if not existing:
            return None
        new_title = (title.strip()[:120] if title is not None and title.strip() else existing["title"])
        new_messages = messages if messages is not None else existing["messages"]
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                "UPDATE conversations SET title = ?, messages_json = ?, updated_at = ? WHERE id = ? AND owner_user_id = ?",
                (new_title, json.dumps(new_messages), now, conv_id, owner_user_id),
            )
        self.log_activity(owner_user_id, "conversation.updated", "conversation", conv_id)
        return self.get_conversation(owner_user_id, conv_id)

    def delete_conversation(self, owner_user_id: str, conv_id: str) -> bool:
        with self.db.connect() as conn:
            row = conn.execute(
                "SELECT id FROM conversations WHERE id = ? AND owner_user_id = ?",
                (conv_id, owner_user_id),
            ).fetchone()
            if not row:
                return False
            conn.execute(
                "DELETE FROM conversations WHERE id = ? AND owner_user_id = ?",
                (conv_id, owner_user_id),
            )
        self.log_activity(owner_user_id, "conversation.deleted", "conversation", conv_id)
        return True

    def get_conversation(self, owner_user_id: str, conv_id: str) -> dict[str, Any] | None:
        with self.db.connect() as conn:
            r = conn.execute(
                "SELECT * FROM conversations WHERE id = ? AND owner_user_id = ?",
                (conv_id, owner_user_id),
            ).fetchone()
        if not r:
            return None
        return {
            "id": r["id"],
            "title": r["title"],
            "messages": json.loads(r["messages_json"] or "[]"),
            "created_at": r["created_at"],
            "updated_at": r["updated_at"],
        }

    # --- Owner-Scoped Encrypted API Credentials ---
    def save_api_credential(self, owner_user_id: str, provider: str, secret: str, label: str = "") -> dict[str, Any]:
        clean_secret = (secret or "").strip()
        if not clean_secret:
            raise ValueError("API credential cannot be empty.")
        cred_id = f"crd_{uuid.uuid4().hex[:12]}"
        hint = f"…{clean_secret[-4:]}" if len(clean_secret) >= 4 else "…"
        enc = self.cipher.encrypt(clean_secret)
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO api_credentials (
                    id, owner_user_id, provider, label, encrypted_secret, key_hint, status, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, 'configured', ?, ?)
                """,
                (cred_id, owner_user_id, provider.strip().lower()[:40], label.strip()[:60], enc, hint, now, now),
            )
        self.log_activity(owner_user_id, "credential.saved", "api_credential", cred_id, metadata={"provider": provider})
        return {"id": cred_id, "provider": provider.strip().lower(), "label": label, "key_hint": hint, "status": "configured"}

    def list_api_credentials(self, owner_user_id: str) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            rows = conn.execute(
                "SELECT id, provider, label, key_hint, status, created_at, updated_at FROM api_credentials WHERE owner_user_id = ? ORDER BY updated_at DESC",
                (owner_user_id,),
            ).fetchall()
        return [dict(r) for r in rows]

    def resolve_api_credential_secret(self, owner_user_id: str, cred_id: str) -> str:
        with self.db.connect() as conn:
            r = conn.execute(
                "SELECT encrypted_secret FROM api_credentials WHERE id = ? AND owner_user_id = ?",
                (cred_id, owner_user_id),
            ).fetchone()
        if not r:
            raise PermissionError("API credential not found for this account.")
        return self.cipher.decrypt(str(r["encrypted_secret"]))

    # --- Owner-Scoped Personal Devices & Token Rotation ---
    def register_user_device(
        self,
        owner_user_id: str,
        name: str,
        platform: str = "android",
        manufacturer: str = "",
        model: str = "",
    ) -> dict[str, Any]:
        dev_id = f"udev_{uuid.uuid4().hex[:12]}"
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO user_devices (
                    id, owner_user_id, name, platform, manufacturer, model,
                    android_version, app_version, status, last_active_at, created_at, revoked_at
                ) VALUES (?, ?, ?, ?, ?, ?, '14', '1.0.0', 'active', ?, ?, NULL)
                """,
                (dev_id, owner_user_id, (name or "Personal Device")[:80], platform[:24], manufacturer[:40], model[:60], now, now),
            )
        token_info = self._issue_device_token(owner_user_id, dev_id)
        self.log_activity(owner_user_id, "device.registered", "device", dev_id)
        return {"device_id": dev_id, "device_token": token_info["raw_token"], "token_id": token_info["token_id"], "expires_at": token_info["expires_at"]}

    def _issue_device_token(self, owner_user_id: str, device_id: str, rotated_from_id: str | None = None) -> dict[str, Any]:
        tid = f"dtok_{uuid.uuid4().hex[:12]}"
        raw = secrets.token_urlsafe(32)
        now = datetime.now(timezone.utc)
        expires = now + timedelta(days=self.device_token_ttl_days)
        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO device_tokens (id, device_id, owner_user_id, token_hash, created_at, expires_at, revoked_at, rotated_from_id)
                VALUES (?, ?, ?, ?, ?, ?, NULL, ?)
                """,
                (tid, device_id, owner_user_id, _sha256(raw), now.isoformat(), expires.isoformat(), rotated_from_id),
            )
        return {"token_id": tid, "raw_token": raw, "expires_at": expires.isoformat()}

    def list_user_devices(self, owner_user_id: str) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            rows = conn.execute(
                "SELECT * FROM user_devices WHERE owner_user_id = ? ORDER BY created_at DESC",
                (owner_user_id,),
            ).fetchall()
        return [dict(r) for r in rows]

    def revoke_user_device(self, owner_user_id: str, device_id: str) -> dict[str, Any]:
        now = utc_now_iso()
        with self.db.connect() as conn:
            r = conn.execute(
                "SELECT id FROM user_devices WHERE id = ? AND owner_user_id = ?",
                (device_id, owner_user_id),
            ).fetchone()
            if not r:
                raise PermissionError("Device not found for this account.")
            conn.execute("UPDATE user_devices SET status = 'revoked', revoked_at = ? WHERE id = ? AND owner_user_id = ?", (now, device_id, owner_user_id))
            conn.execute("UPDATE device_tokens SET revoked_at = ? WHERE device_id = ? AND owner_user_id = ? AND revoked_at IS NULL", (now, device_id, owner_user_id))
        self.log_activity(owner_user_id, "device.revoked", "device", device_id)
        return {"revoked": True, "device_id": device_id}

    def rotate_device_token(self, owner_user_id: str, device_id: str) -> dict[str, Any]:
        now = utc_now_iso()
        with self.db.connect() as conn:
            dev = conn.execute(
                "SELECT id, status FROM user_devices WHERE id = ? AND owner_user_id = ?",
                (device_id, owner_user_id),
            ).fetchone()
            if not dev:
                raise PermissionError("Device not found for this account.")
            if dev["status"] != "active":
                raise PermissionError("Cannot rotate token for a revoked device.")
            old_tok = conn.execute(
                "SELECT id FROM device_tokens WHERE device_id = ? AND owner_user_id = ? AND revoked_at IS NULL ORDER BY created_at DESC LIMIT 1",
                (device_id, owner_user_id),
            ).fetchone()
            if old_tok:
                conn.execute("UPDATE device_tokens SET revoked_at = ? WHERE id = ?", (now, old_tok["id"]))
        new_tok = self._issue_device_token(owner_user_id, device_id, rotated_from_id=old_tok["id"] if old_tok else None)
        self.log_activity(owner_user_id, "device.token_rotated", "device", device_id)
        return {"device_id": device_id, "device_token": new_tok["raw_token"], "expires_at": new_tok["expires_at"]}

    def authenticate_device_token(self, raw_token: str | None) -> dict[str, Any]:
        if not raw_token or not raw_token.strip():
            raise PermissionError("Missing device token.")
        target = _sha256(raw_token.strip())
        now = datetime.now(timezone.utc)
        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM device_tokens").fetchall()
            matched = None
            for r in rows:
                if hmac.compare_digest(str(r["token_hash"]), target):
                    matched = r
                    break
            if not matched:
                raise PermissionError("Invalid device token.")
            if matched["revoked_at"]:
                raise PermissionError("Device token has been revoked.")
            exp = _parse_iso(matched["expires_at"])
            if not exp or now >= exp:
                raise PermissionError("Device token has expired.")
            dev = conn.execute(
                "SELECT * FROM user_devices WHERE id = ? AND owner_user_id = ?",
                (matched["device_id"], matched["owner_user_id"]),
            ).fetchone()
            if not dev or dev["status"] != "active":
                raise PermissionError("Device has been revoked.")
        return {"device_id": dev["id"], "owner_user_id": dev["owner_user_id"], "name": dev["name"]}


def build_auth_router(service: MultiUserService) -> APIRouter:
    router = APIRouter(tags=["auth"])

    def _require_user(authorization: str | None) -> dict[str, Any]:
        tok = _extract_bearer(authorization)
        try:
            return service.authenticate_session(tok)
        except PermissionError as exc:
            raise HTTPException(status_code=401, detail=str(exc)) from exc

    @router.post("/api/auth/register")
    async def register(request: Request) -> dict[str, Any]:
        ip = request.client.host if request.client else "unknown"
        ok, retry = service.rate_limiter.allow(f"reg:{ip}")
        if not ok:
            raise HTTPException(status_code=429, detail=f"Too many requests. Retry in {retry}s.")
        body = await request.json()
        try:
            return service.register(
                email=str(body.get("email") or ""),
                password=str(body.get("password") or ""),
                display_name=str(body.get("display_name") or ""),
            )
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        except RuntimeError as exc:
            raise HTTPException(status_code=503, detail=str(exc)) from exc

    @router.post("/api/auth/login")
    async def login(request: Request) -> dict[str, Any]:
        ip = request.client.host if request.client else "unknown"
        ok, retry = service.rate_limiter.allow(f"login:{ip}")
        if not ok:
            raise HTTPException(status_code=429, detail=f"Too many requests. Retry in {retry}s.")
        body = await request.json()
        try:
            return service.login(
                email=str(body.get("email") or ""),
                password=str(body.get("password") or ""),
                user_agent=request.headers.get("user-agent", ""),
                ip_address=ip,
            )
        except PermissionError as exc:
            raise HTTPException(status_code=401, detail=str(exc)) from exc
        except RuntimeError as exc:
            raise HTTPException(status_code=503, detail=str(exc)) from exc

    @router.post("/api/auth/otp/verify")
    async def verify_otp(request: Request) -> dict[str, Any]:
        ip = request.client.host if request.client else "unknown"
        ok, retry = service.rate_limiter.allow(f"otp_verify:{ip}")
        if not ok:
            raise HTTPException(status_code=429, detail=f"Too many attempts. Retry in {retry}s.")
        body = await request.json()
        try:
            return service.verify_otp_challenge(
                challenge_id=str(body.get("challenge_id") or ""),
                code=str(body.get("code") or ""),
                user_agent=request.headers.get("user-agent", ""),
                ip_address=ip,
            )
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        except PermissionError as exc:
            raise HTTPException(status_code=401, detail=str(exc)) from exc

    @router.post("/api/auth/otp/resend")
    async def resend_otp(request: Request) -> dict[str, Any]:
        ip = request.client.host if request.client else "unknown"
        ok, retry = service.rate_limiter.allow(f"otp_resend:{ip}")
        if not ok:
            raise HTTPException(status_code=429, detail=f"Too many requests. Retry in {retry}s.")
        body = await request.json()
        try:
            return service.resend_otp_challenge(challenge_id=str(body.get("challenge_id") or ""))
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        except PermissionError as exc:
            raise HTTPException(status_code=401, detail=str(exc)) from exc
        except RuntimeError as exc:
            msg = str(exc)
            code = 429 if "wait " in msg.lower() else 503
            raise HTTPException(status_code=code, detail=msg) from exc

    @router.get("/api/auth/me")
    def me(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        return _require_user(authorization)

    @router.post("/api/auth/logout")
    def logout(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        return service.logout(ctx["session_id"], ctx["user"]["id"])

    @router.post("/api/auth/logout-all")
    async def logout_all(request: Request, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        revoke_devices = False
        try:
            body = await request.json()
            revoke_devices = bool(body.get("revoke_devices", False))
        except Exception:
            pass
        return service.logout_all(ctx["user"]["id"], revoke_devices=revoke_devices)

    @router.post("/api/auth/verify-email")
    async def verify_email(request: Request) -> dict[str, Any]:
        body = await request.json()
        try:
            return service.verify_email(str(body.get("token") or ""))
        except PermissionError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @router.post("/api/auth/reset-password/request")
    async def reset_request(request: Request) -> dict[str, Any]:
        body = await request.json()
        return service.request_password_reset(str(body.get("email") or ""))

    @router.post("/api/auth/reset-password/confirm")
    async def reset_confirm(request: Request) -> dict[str, Any]:
        body = await request.json()
        try:
            return service.confirm_password_reset(
                raw_token=str(body.get("token") or ""),
                new_password=str(body.get("new_password") or ""),
            )
        except (PermissionError, ValueError) as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    # --- Strictly Authenticated User-Scoped Account Endpoints ---
    @router.get("/api/account/conversations")
    def list_convs(q: str = "", authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        return {"conversations": service.list_conversations(ctx["user"]["id"], query=q)}

    @router.post("/api/account/conversations")
    async def create_conv(request: Request, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        body = await request.json()
        # Never trust client-supplied user_id
        return {"conversation": service.create_conversation(ctx["user"]["id"], str(body.get("title") or "New Conversation"), body.get("messages"))}

    @router.get("/api/account/conversations/{conv_id}")
    def get_conv(conv_id: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        conv = service.get_conversation(ctx["user"]["id"], conv_id)
        if not conv:
            raise HTTPException(status_code=404, detail="Conversation not found.")
        return {"conversation": conv}

    @router.patch("/api/account/conversations/{conv_id}")
    async def patch_conv(conv_id: str, request: Request, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        body = await request.json()
        updated = service.update_conversation(
            ctx["user"]["id"],
            conv_id,
            title=body.get("title"),
            messages=body.get("messages") if isinstance(body.get("messages"), list) else None,
        )
        if not updated:
            raise HTTPException(status_code=404, detail="Conversation not found.")
        return {"conversation": updated}

    @router.delete("/api/account/conversations/{conv_id}")
    def delete_conv(conv_id: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        if not service.delete_conversation(ctx["user"]["id"], conv_id):
            raise HTTPException(status_code=404, detail="Conversation not found.")
        return {"deleted": True, "id": conv_id}

    @router.get("/api/account/credentials")
    def list_creds(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        return {"credentials": service.list_api_credentials(ctx["user"]["id"])}

    @router.post("/api/account/credentials")
    async def save_cred(request: Request, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        body = await request.json()
        try:
            return {"credential": service.save_api_credential(ctx["user"]["id"], str(body.get("provider") or "gemini"), str(body.get("secret") or ""), str(body.get("label") or ""))}
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @router.get("/api/account/devices")
    def list_devs(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        return {"devices": service.list_user_devices(ctx["user"]["id"])}

    @router.post("/api/account/devices/{device_id}/revoke")
    def revoke_dev(device_id: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        try:
            return service.revoke_user_device(ctx["user"]["id"], device_id)
        except PermissionError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.post("/api/account/devices/{device_id}/rotate-token")
    def rotate_dev(device_id: str, authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        try:
            return service.rotate_device_token(ctx["user"]["id"], device_id)
        except PermissionError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.get("/api/account/activity")
    def list_act(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        ctx = _require_user(authorization)
        return {"activity": service.list_activity(ctx["user"]["id"])}

    return router

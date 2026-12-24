"""Secure device pairing, token management, rate limiting, and WebSocket hub for JARVIS Companion."""

from __future__ import annotations

import hashlib
import hmac
import secrets
import threading
import time
import uuid
from collections import deque
from datetime import datetime, timedelta, timezone
from typing import Any

from fastapi import APIRouter, Header, HTTPException, Request, WebSocket, WebSocketDisconnect

from app.database import Database, utc_now_iso

_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  # Unambiguous chars (no I/O/0/1)


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _parse_iso(ts: str | None) -> datetime | None:
    if not ts:
        return None
    try:
        dt = datetime.fromisoformat(ts)
        return dt if dt.tzinfo else dt.replace(tzinfo=timezone.utc)
    except ValueError:
        return None


def _normalize_code(raw: str) -> str:
    return "".join(ch for ch in raw.upper().strip() if ch.isalnum())


class PairingRateLimiter:
    """Sliding-window rate limiter to protect pairing endpoint from brute-force attempts."""

    def __init__(self, max_attempts: int = 5, window_seconds: int = 60) -> None:
        self.max_attempts = max_attempts
        self.window_seconds = window_seconds
        self._lock = threading.Lock()
        self._hits: dict[str, deque[float]] = {}

    def check_and_record(self, client_key: str) -> tuple[bool, int]:
        now = time.monotonic()
        cutoff = now - self.window_seconds
        with self._lock:
            dq = self._hits.setdefault(client_key, deque())
            while dq and dq[0] <= cutoff:
                dq.popleft()
            if len(dq) >= self.max_attempts:
                retry_after = max(1, int(self.window_seconds - (now - dq[0])))
                return False, retry_after
            dq.append(now)
            return True, 0


class DeviceConnectionHub:
    """Tracks active WebSocket connections per device_id, correlates command_result replies, and logs diagnostics."""

    def __init__(self) -> None:
        import asyncio as _asyncio
        self._asyncio = _asyncio
        self._connections: dict[str, WebSocket] = {}
        self._pending: dict[str, Any] = {}
        self._diagnostics: deque[dict[str, Any]] = deque(maxlen=80)
        self._loop: Any = None
        self._lock = threading.Lock()

    def record_diagnostic(self, stage: str, ok: bool, detail: str, command_id: str | None = None, device_id: str | None = None) -> None:
        entry: dict[str, Any] = {
            "timestamp": utc_now_iso(),
            "stage": stage,
            "ok": bool(ok),
            "detail": str(detail)[:300],
        }
        if command_id:
            entry["command_id"] = command_id
        if device_id:
            entry["device_id"] = device_id
        with self._lock:
            self._diagnostics.append(entry)

    def get_diagnostics(self, limit: int = 40) -> list[dict[str, Any]]:
        with self._lock:
            items = list(self._diagnostics)
        return items[-max(1, min(limit, 80)):]

    def get_online_device_ids(self) -> list[str]:
        with self._lock:
            return list(self._connections.keys())

    def set_connected(self, device_id: str, ws: WebSocket) -> None:
        with self._lock:
            self._connections[device_id] = ws
            try:
                self._loop = self._asyncio.get_running_loop()
            except RuntimeError:
                pass
        self.record_diagnostic("device_connected", True, "Authenticated WebSocket connected.", device_id=device_id)

    def set_disconnected(self, device_id: str, ws: WebSocket | None = None) -> None:
        with self._lock:
            existing = self._connections.get(device_id)
            if ws is None or existing is ws:
                self._connections.pop(device_id, None)
        self.record_diagnostic("device_disconnected", False, "WebSocket disconnected.", device_id=device_id)

    def is_online(self, device_id: str) -> bool:
        with self._lock:
            return device_id in self._connections

    def resolve_command_result(self, command_id: str, result: dict[str, Any]) -> bool:
        ok = bool(result.get("ok")) or str(result.get("status", "")).lower() in ("ok", "launched", "completed", "success")
        self.record_diagnostic(
            "android_execution_result",
            ok,
            f"status={result.get('status')} app={result.get('app_name') or result.get('package_name') or ''} msg={result.get('message') or result.get('error') or ''}".strip(),
            command_id=command_id,
        )
        with self._lock:
            fut = self._pending.pop(command_id, None)
        if fut is not None and not fut.done():
            fut.set_result(result)
            return True
        return False

    async def send_json(self, device_id: str, payload: dict[str, Any]) -> bool:
        with self._lock:
            ws = self._connections.get(device_id)
        if ws is None:
            return False
        try:
            await ws.send_json(payload)
            return True
        except Exception:
            self.set_disconnected(device_id, ws)
            return False

    async def dispatch_and_wait(
        self,
        device_id: str,
        cmd_type: str,
        payload: dict[str, Any],
        command_id: str | None = None,
        timeout: float = 12.0,
    ) -> dict[str, Any]:
        cmd_id = (command_id or f"cmd_{uuid.uuid4().hex[:10]}").strip()
        if not self.is_online(device_id):
            self.record_diagnostic("device_online_check", False, f"Device '{device_id}' is offline.", command_id=cmd_id, device_id=device_id)
            return {
                "command_id": cmd_id,
                "status": "device_offline",
                "ok": False,
                "error": f"Device '{device_id}' is not connected via WebSocket.",
                "executed_at": utc_now_iso(),
            }

        self.record_diagnostic("device_online_check", True, f"Device '{device_id}' is online.", command_id=cmd_id, device_id=device_id)
        envelope = {
            "id": cmd_id,
            "command_id": cmd_id,
            "type": cmd_type,
            "payload": payload,
            "requires_approval": cmd_type in ("approval_request", "ui_inspect_request"),
            "server_time": utc_now_iso(),
        }
        loop = self._asyncio.get_running_loop()
        fut = loop.create_future()
        with self._lock:
            self._pending[cmd_id] = fut

        sent = await self.send_json(device_id, envelope)
        if not sent:
            with self._lock:
                self._pending.pop(cmd_id, None)
            self.record_diagnostic("command_sent", False, f"Failed to send '{cmd_type}' over WebSocket.", command_id=cmd_id, device_id=device_id)
            return {
                "command_id": cmd_id,
                "status": "send_failed",
                "ok": False,
                "error": "Failed to send command over WebSocket (device disconnected).",
                "executed_at": utc_now_iso(),
            }

        self.record_diagnostic("command_sent", True, f"Sent '{cmd_type}' payload={payload}.", command_id=cmd_id, device_id=device_id)
        try:
            result = await self._asyncio.wait_for(fut, timeout=timeout)
            return result
        except self._asyncio.TimeoutError:
            with self._lock:
                self._pending.pop(cmd_id, None)
            self.record_diagnostic("android_execution_result", False, f"Timed out after {timeout}s waiting for Android result.", command_id=cmd_id, device_id=device_id)
            return {
                "command_id": cmd_id,
                "status": "timeout",
                "ok": False,
                "error": f"Timed out after {timeout}s waiting for Android Companion confirmation.",
                "executed_at": utc_now_iso(),
            }

    def dispatch_command_sync(
        self,
        device_id: str,
        cmd_type: str,
        payload: dict[str, Any],
        command_id: str | None = None,
        timeout: float = 12.0,
    ) -> dict[str, Any]:
        cmd_id = (command_id or f"cmd_{uuid.uuid4().hex[:10]}").strip()
        with self._lock:
            loop = self._loop
            online = device_id in self._connections
        if not online or loop is None or loop.is_closed():
            self.record_diagnostic("device_online_check", False, f"Device '{device_id}' is offline (no active WebSocket).", command_id=cmd_id, device_id=device_id)
            return {
                "command_id": cmd_id,
                "status": "device_offline",
                "ok": False,
                "error": f"Device '{device_id}' is not currently connected via WebSocket.",
                "executed_at": utc_now_iso(),
            }
        future = self._asyncio.run_coroutine_threadsafe(
            self.dispatch_and_wait(device_id, cmd_type, payload, command_id=cmd_id, timeout=timeout),
            loop,
        )
        try:
            return future.result(timeout=timeout + 2.0)
        except Exception as exc:
            self.record_diagnostic("android_execution_result", False, f"Sync dispatch error: {type(exc).__name__}: {exc}", command_id=cmd_id, device_id=device_id)
            return {
                "command_id": cmd_id,
                "status": "error",
                "ok": False,
                "error": f"{type(exc).__name__}: {exc}",
                "executed_at": utc_now_iso(),
            }

    async def disconnect_device(self, device_id: str, code: int = 4401, reason: str = "Device revoked") -> None:
        with self._lock:
            ws = self._connections.pop(device_id, None)
        if ws is not None:
            try:
                await ws.close(code=code, reason=reason)
            except Exception:
                pass


class DeviceManager:
    """Manages one-time pairing codes and device-bound hashed bearer tokens."""

    def __init__(
        self,
        db: Database,
        code_ttl_seconds: int = 300,
        token_ttl_days: int = 30,
        online_timeout_seconds: int = 60,
    ) -> None:
        self.db = db
        self.code_ttl_seconds = code_ttl_seconds
        self.token_ttl_days = token_ttl_days
        self.online_timeout_seconds = online_timeout_seconds
        self.hub = DeviceConnectionHub()
        self.rate_limiter = PairingRateLimiter(max_attempts=5, window_seconds=60)

    def generate_pairing_code(self, label: str = "Android Companion", ttl_seconds: int | None = None) -> dict[str, Any]:
        ttl = max(60, min(int(ttl_seconds or self.code_ttl_seconds), 900))
        raw = "".join(secrets.choice(_CODE_ALPHABET) for _ in range(8))
        formatted = f"{raw[:4]}-{raw[4:]}"
        code_id = f"pcode_{uuid.uuid4().hex[:10]}"
        now = datetime.now(timezone.utc)
        expires = now + timedelta(seconds=ttl)

        with self.db.connect() as conn:
            conn.execute(
                """
                INSERT INTO pairing_codes (id, code_hash, label, created_at, expires_at, used_at, used_by_device_id, revoked)
                VALUES (?, ?, ?, ?, ?, NULL, NULL, 0)
                """,
                (code_id, _sha256(raw), label.strip()[:80] or "Android Companion", now.isoformat(), expires.isoformat()),
            )
        return {
            "id": code_id,
            "code": formatted,
            "label": label.strip()[:80] or "Android Companion",
            "ttl_seconds": ttl,
            "expires_at": expires.isoformat(),
        }

    def pair_device(
        self,
        code: str,
        name: str,
        manufacturer: str = "",
        model: str = "",
        android_version: str = "",
        app_version: str = "1.0.0",
    ) -> dict[str, Any]:
        normalized = _normalize_code(code)
        if len(normalized) != 8:
            raise ValueError("Invalid pairing code format.")

        target_hash = _sha256(normalized)
        now = datetime.now(timezone.utc)

        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM pairing_codes ORDER BY created_at DESC").fetchall()
            matched = None
            for r in rows:
                if hmac.compare_digest(str(r["code_hash"]), target_hash):
                    matched = r
                    break

            if not matched:
                raise PermissionError("Invalid pairing code.")
            if matched["revoked"]:
                raise PermissionError("Pairing code has been revoked.")
            if matched["used_at"]:
                raise PermissionError("Pairing code has already been used.")
            exp_dt = _parse_iso(matched["expires_at"])
            if not exp_dt or now >= exp_dt:
                raise PermissionError("Pairing code has expired.")

            device_id = f"dev_{uuid.uuid4().hex[:12]}"
            raw_token = secrets.token_urlsafe(32)
            token_expires = now + timedelta(days=self.token_ttl_days)

            # Consume one-time pairing code
            conn.execute(
                "UPDATE pairing_codes SET used_at = ?, used_by_device_id = ?, revoked = 1 WHERE id = ?",
                (now.isoformat(), device_id, matched["id"]),
            )
            conn.execute(
                """
                INSERT INTO devices (
                    id, name, manufacturer, model, android_version, app_version,
                    token_hash, status, created_at, last_seen_at, token_expires_at, revoked_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'active', ?, ?, ?, NULL)
                """,
                (
                    device_id,
                    (name.strip() or model.strip() or "Android Device")[:80],
                    manufacturer.strip()[:60],
                    model.strip()[:80],
                    android_version.strip()[:32],
                    app_version.strip()[:32],
                    _sha256(raw_token),
                    now.isoformat(),
                    now.isoformat(),
                    token_expires.isoformat(),
                ),
            )

        return {
            "device_id": device_id,
            "device_token": raw_token,  # Returned ONCE at pairing time only
            "token_expires_at": token_expires.isoformat(),
            "device": self.get_device(device_id),
        }

    def authenticate_token(self, token: str | None) -> dict[str, Any]:
        if not token or not token.strip():
            raise PermissionError("Missing device bearer token.")
        candidate_hash = _sha256(token.strip())
        now = datetime.now(timezone.utc)

        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM devices ORDER BY created_at DESC").fetchall()
            matched = None
            for r in rows:
                if hmac.compare_digest(str(r["token_hash"]), candidate_hash):
                    matched = r
                    break

        if not matched:
            raise PermissionError("Invalid device token.")
        if matched["status"] != "active":
            raise PermissionError("Device has been revoked.")
        exp_dt = _parse_iso(matched["token_expires_at"])
        if not exp_dt or now >= exp_dt:
            raise PermissionError("Device token has expired. Please pair again.")
        return self._public_device(matched)

    def touch_heartbeat(self, device_id: str) -> dict[str, Any] | None:
        now = utc_now_iso()
        with self.db.connect() as conn:
            conn.execute("UPDATE devices SET last_seen_at = ? WHERE id = ?", (now, device_id))
        return self.get_device(device_id)

    def get_device(self, device_id: str) -> dict[str, Any] | None:
        with self.db.connect() as conn:
            row = conn.execute("SELECT * FROM devices WHERE id = ?", (device_id,)).fetchone()
        return self._public_device(row) if row else None

    def list_devices(self) -> list[dict[str, Any]]:
        with self.db.connect() as conn:
            rows = conn.execute("SELECT * FROM devices ORDER BY created_at DESC").fetchall()
        return [self._public_device(r) for r in rows]

    def revoke_device(self, device_id: str) -> dict[str, Any]:
        now = utc_now_iso()
        with self.db.connect() as conn:
            row = conn.execute("SELECT id FROM devices WHERE id = ?", (device_id,)).fetchone()
            if not row:
                raise ValueError(f"Device '{device_id}' not found.")
            conn.execute(
                "UPDATE devices SET status = 'revoked', revoked_at = ? WHERE id = ?",
                (now, device_id),
            )
        return self.get_device(device_id)  # type: ignore[return-value]

    def delete_device(self, device_id: str) -> dict[str, Any]:
        with self.db.connect() as conn:
            row = conn.execute("SELECT id, name FROM devices WHERE id = ?", (device_id,)).fetchone()
            if not row:
                raise ValueError(f"Device '{device_id}' not found.")
            conn.execute("DELETE FROM devices WHERE id = ?", (device_id,))
        return {"deleted": True, "id": row["id"], "name": row["name"]}

    def _public_device(self, row: Any) -> dict[str, Any]:
        last_seen = _parse_iso(row["last_seen_at"])
        now = datetime.now(timezone.utc)
        ws_connected = self.hub.is_online(row["id"])
        recent_heartbeat = bool(
            last_seen and (now - last_seen).total_seconds() <= self.online_timeout_seconds
        )
        is_online = row["status"] == "active" and (ws_connected or recent_heartbeat)
        return {
            "id": row["id"],
            "name": row["name"],
            "manufacturer": row["manufacturer"],
            "model": row["model"],
            "android_version": row["android_version"],
            "app_version": row["app_version"],
            "status": row["status"],
            "online": is_online,
            "ws_connected": ws_connected,
            "created_at": row["created_at"],
            "last_seen_at": row["last_seen_at"],
            "token_expires_at": row["token_expires_at"],
            "revoked_at": row["revoked_at"],
        }


def _extract_bearer(authorization: str | None) -> str | None:
    if not authorization:
        return None
    parts = authorization.strip().split(" ", 1)
    if len(parts) == 2 and parts[0].lower() == "bearer":
        return parts[1].strip()
    return None


def build_devices_router(device_manager: DeviceManager) -> APIRouter:
    router = APIRouter(tags=["devices"])

    @router.post("/api/devices/pairing-code")
    async def create_pairing_code(request: Request) -> dict[str, Any]:
        body: dict[str, Any] = {}
        try:
            raw = await request.json()
            if isinstance(raw, dict):
                body = raw
        except Exception:
            pass
        label = str(body.get("label") or "Android Companion")
        ttl = body.get("ttl_seconds")
        return device_manager.generate_pairing_code(label=label, ttl_seconds=ttl)

    @router.post("/api/devices/pair")
    async def pair_device(request: Request) -> dict[str, Any]:
        client_ip = request.client.host if request.client else "unknown"
        allowed, retry_after = device_manager.rate_limiter.check_and_record(client_ip)
        if not allowed:
            raise HTTPException(
                status_code=429,
                detail=f"Too many pairing attempts. Try again in {retry_after}s.",
                headers={"Retry-After": str(retry_after)},
            )
        try:
            body = await request.json()
        except Exception as exc:
            raise HTTPException(status_code=400, detail="Invalid JSON payload.") from exc
        try:
            result = device_manager.pair_device(
                code=str(body.get("code") or ""),
                name=str(body.get("name") or ""),
                manufacturer=str(body.get("manufacturer") or ""),
                model=str(body.get("model") or ""),
                android_version=str(body.get("android_version") or ""),
                app_version=str(body.get("app_version") or "1.0.0"),
            )
            scheme = "wss" if request.url.scheme == "https" else "ws"
            host = request.headers.get("host") or request.url.netloc
            result["ws_url"] = f"{scheme}://{host}/ws/device"
            return result
        except PermissionError as exc:
            raise HTTPException(status_code=401, detail=str(exc)) from exc
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @router.get("/api/devices")
    def list_devices() -> dict[str, Any]:
        devices = device_manager.list_devices()
        return {"count": len(devices), "devices": devices}

    @router.get("/api/devices/me")
    def get_my_device(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        token = _extract_bearer(authorization)
        try:
            device = device_manager.authenticate_token(token)
            return {"device": device}
        except PermissionError as exc:
            raise HTTPException(status_code=401, detail=str(exc)) from exc

    @router.post("/api/devices/unpair")
    async def unpair_self(authorization: str | None = Header(default=None)) -> dict[str, Any]:
        token = _extract_bearer(authorization)
        try:
            device = device_manager.authenticate_token(token)
        except PermissionError as exc:
            raise HTTPException(status_code=401, detail=str(exc)) from exc
        revoked = device_manager.revoke_device(device["id"])
        await device_manager.hub.disconnect_device(device["id"], code=4401, reason="Unpaired by device")
        return {"unpaired": True, "device": revoked}

    @router.post("/api/devices/{device_id}/revoke")
    async def revoke_device(device_id: str) -> dict[str, Any]:
        try:
            revoked = device_manager.revoke_device(device_id)
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        await device_manager.hub.disconnect_device(device_id, code=4401, reason="Device revoked")
        return {"revoked": True, "device": revoked}

    _ALLOWED_WS_COMMANDS = frozenset({
        "task_update",
        "approval_request",
        "cancel_task",
        "ping",
        "ui_inspect_request",
        "ui_inspect",
        "ui_tap",
        "ui_type",
        "ui_scroll",
        "go_back",
        "go_home",
        "launch_app",
        "open_settings",
        "list_apps",
        "app_info",
        "open_url",
    })

    @router.post("/api/devices/{device_id}/command")
    async def send_device_command(device_id: str, request: Request) -> dict[str, Any]:
        from app.agent.safety_policy import SafetyPolicy

        device = device_manager.get_device(device_id)
        if not device:
            raise HTTPException(status_code=404, detail=f"Device '{device_id}' not found.")
        if device["status"] != "active":
            raise HTTPException(status_code=403, detail="Device is revoked.")
        try:
            body = await request.json()
        except Exception as exc:
            raise HTTPException(status_code=400, detail="Invalid JSON payload.") from exc

        cmd_type = str(body.get("type") or "").strip().lower()
        if cmd_type not in _ALLOWED_WS_COMMANDS:
            raise HTTPException(
                status_code=400,
                detail=f"Unsupported command type '{cmd_type}'. Allowed: {', '.join(sorted(_ALLOWED_WS_COMMANDS))}",
            )
        payload = body.get("payload") if isinstance(body.get("payload"), dict) else {}
        policy = SafetyPolicy().check_step(f"device_command:{cmd_type}", cmd_type, payload)
        if not policy.allowed:
            raise HTTPException(status_code=403, detail=policy.reason or "Command blocked by safety policy.")

        envelope = {
            "id": f"cmd_{uuid.uuid4().hex[:10]}",
            "type": cmd_type,
            "payload": payload,
            "requires_approval": cmd_type in ("approval_request", "ui_inspect_request"),
            "server_time": utc_now_iso(),
        }
        delivered = await device_manager.hub.send_json(device_id, envelope)
        return {"delivered": delivered, "online": device_manager.hub.is_online(device_id), "envelope": envelope}

    @router.delete("/api/devices/{device_id}")
    async def delete_device(device_id: str) -> dict[str, Any]:
        await device_manager.hub.disconnect_device(device_id, code=4401, reason="Device removed")
        try:
            return device_manager.delete_device(device_id)
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @router.websocket("/ws/device")
    async def device_websocket(websocket: WebSocket) -> None:
        token = _extract_bearer(websocket.headers.get("authorization")) or websocket.query_params.get("token")
        try:
            device = device_manager.authenticate_token(token)
        except PermissionError as exc:
            await websocket.close(code=4401, reason=str(exc)[:120])
            return

        device_id = device["id"]
        await websocket.accept()
        device_manager.hub.set_connected(device_id, websocket)
        device_manager.touch_heartbeat(device_id)

        await websocket.send_json(
            {
                "type": "connected",
                "device_id": device_id,
                "server_time": utc_now_iso(),
                "heartbeat_interval_seconds": 20,
                "protocol_version": "2b",
            }
        )

        try:
            while True:
                msg = await websocket.receive_json()
                # Re-verify token status on every heartbeat so revoked devices disconnect immediately
                try:
                    device_manager.authenticate_token(token)
                except PermissionError as exc:
                    await websocket.close(code=4401, reason=str(exc)[:120])
                    break

                msg_type = str(msg.get("type") or "").lower()
                if msg_type in ("heartbeat", "ping"):
                    updated = device_manager.touch_heartbeat(device_id)
                    await websocket.send_json(
                        {
                            "type": "heartbeat_ack" if msg_type == "heartbeat" else "pong",
                            "device_id": device_id,
                            "server_time": utc_now_iso(),
                            "online": bool(updated and updated.get("online")),
                        }
                    )
                elif msg_type == "command_result":
                    device_manager.touch_heartbeat(device_id)
                    cmd_id = str(msg.get("command_id") or msg.get("id") or "")
                    if cmd_id:
                        device_manager.hub.resolve_command_result(cmd_id, msg)
                    await websocket.send_json(
                        {
                            "type": "command_ack",
                            "command_id": cmd_id,
                            "status": msg.get("status", "received"),
                            "server_time": utc_now_iso(),
                        }
                    )
                else:
                    await websocket.send_json(
                        {
                            "type": "ack",
                            "received_type": msg_type,
                            "server_time": utc_now_iso(),
                        }
                    )
        except WebSocketDisconnect:
            pass
        finally:
            device_manager.hub.set_disconnected(device_id, websocket)

    @router.get("/api/agent/diagnostics")
    async def agent_diagnostics(limit: int = 40) -> dict[str, Any]:
        online_ids = device_manager.hub.get_online_device_ids()
        return {
            "online_device_ids": online_ids,
            "online_count": len(online_ids),
            "events": device_manager.hub.get_diagnostics(limit=limit),
        }

    return router

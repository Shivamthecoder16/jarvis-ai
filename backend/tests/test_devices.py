"""Automated tests for JARVIS Companion secure pairing, tokens, rate limiting, and heartbeat."""

from __future__ import annotations

import os
import sys
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.database import Database
from app.devices import DeviceManager, PairingRateLimiter


class TestDevicePairingAndSecurity(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = os.path.join(self.tmpdir.name, "devices_test.db")
        self.db = Database(self.db_path)
        self.manager = DeviceManager(self.db, code_ttl_seconds=300, token_ttl_days=30, online_timeout_seconds=60)

    def tearDown(self) -> None:
        self.tmpdir.cleanup()

    def test_pairing_code_hashed_and_one_time_only(self) -> None:
        issued = self.manager.generate_pairing_code(label="realme Pad 2")
        self.assertRegex(issued["code"], r"^[A-Z2-9]{4}-[A-Z2-9]{4}$")

        # Raw code must NEVER be stored in DB
        with self.db.connect() as conn:
            row = conn.execute("SELECT code_hash FROM pairing_codes WHERE id = ?", (issued["id"],)).fetchone()
        self.assertNotIn(issued["code"].replace("-", ""), row["code_hash"])

        # First pairing succeeds
        paired = self.manager.pair_device(
            code=issued["code"],
            name="My realme Pad 2",
            manufacturer="realme",
            model="Pad 2",
            android_version="14",
        )
        self.assertTrue(paired["device_id"].startswith("dev_"))
        self.assertTrue(len(paired["device_token"]) >= 32)

        # Raw device token must NEVER be stored in DB
        with self.db.connect() as conn:
            drow = conn.execute("SELECT token_hash FROM devices WHERE id = ?", (paired["device_id"],)).fetchone()
        self.assertNotEqual(drow["token_hash"], paired["device_token"])

        # Reusing the same code MUST fail
        with self.assertRaises(PermissionError):
            self.manager.pair_device(code=issued["code"], name="Replay Attack")

    def test_expired_pairing_code_rejected(self) -> None:
        issued = self.manager.generate_pairing_code(label="Expired Test")
        past = (datetime.now(timezone.utc) - timedelta(minutes=10)).isoformat()
        with self.db.connect() as conn:
            conn.execute("UPDATE pairing_codes SET expires_at = ? WHERE id = ?", (past, issued["id"]))
        with self.assertRaises(PermissionError):
            self.manager.pair_device(code=issued["code"], name="Late Tablet")

    def test_token_auth_heartbeat_revocation_and_expiry(self) -> None:
        issued = self.manager.generate_pairing_code(label="Auth Test")
        paired = self.manager.pair_device(code=issued["code"], name="Pad 2", android_version="14")
        token = paired["device_token"]
        device_id = paired["device_id"]

        authed = self.manager.authenticate_token(token)
        self.assertEqual(authed["id"], device_id)
        self.assertTrue(authed["online"])

        # Heartbeat updates last_seen_at
        touched = self.manager.touch_heartbeat(device_id)
        self.assertIsNotNone(touched)
        self.assertTrue(touched["online"])

        # Revoked device token MUST fail authentication
        self.manager.revoke_device(device_id)
        with self.assertRaises(PermissionError):
            self.manager.authenticate_token(token)

        # Expired token MUST fail authentication
        issued2 = self.manager.generate_pairing_code(label="Expiry Test")
        paired2 = self.manager.pair_device(code=issued2["code"], name="Pad 2 Two")
        past = (datetime.now(timezone.utc) - timedelta(days=1)).isoformat()
        with self.db.connect() as conn:
            conn.execute("UPDATE devices SET token_expires_at = ? WHERE id = ?", (past, paired2["device_id"]))
        with self.assertRaises(PermissionError):
            self.manager.authenticate_token(paired2["device_token"])

    def test_rate_limiter_blocks_brute_force(self) -> None:
        rl = PairingRateLimiter(max_attempts=5, window_seconds=60)
        for _ in range(5):
            ok, _ = rl.check_and_record("192.168.1.50")
            self.assertTrue(ok)
        ok, retry_after = rl.check_and_record("192.168.1.50")
        self.assertFalse(ok)
        self.assertGreaterEqual(retry_after, 1)

    def test_device_persists_and_deletes(self) -> None:
        issued = self.manager.generate_pairing_code(label="Persist Test")
        paired = self.manager.pair_device(code=issued["code"], name="Persistent Pad 2")

        # Re-open fresh DB & manager instance
        db2 = Database(self.db_path)
        mgr2 = DeviceManager(db2)
        devices = mgr2.list_devices()
        self.assertEqual(len(devices), 1)
        self.assertEqual(devices[0]["id"], paired["device_id"])
        self.assertNotIn("token_hash", devices[0])

        mgr2.delete_device(paired["device_id"])
        self.assertEqual(len(mgr2.list_devices()), 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)

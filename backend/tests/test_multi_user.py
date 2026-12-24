"""Multi-user authentication and strict cross-user isolation tests (7 required assertions)."""

from __future__ import annotations

import unittest
from datetime import datetime, timedelta, timezone

from app.auth import CredentialCipher, MultiUserService, hash_password, verify_password
from app.database import Database


class TestMultiUserIsolationAndSecurity(unittest.TestCase):
    def setUp(self) -> None:
        self.db = Database(":memory:")
        self.cipher = CredentialCipher(master_secret="unit-test-master-secret-key-2026")
        self.svc = MultiUserService(self.db, cipher=self.cipher)
        self.user_a = self.svc.register("alice@example.com", "AlicePass#123", "Alice")
        self.user_b = self.svc.register("bob@example.com", "BobPass#456", "Bob")
        self.aid = self.user_a["user"]["id"]
        self.bid = self.user_b["user"]["id"]

    def test_password_hashing_and_reset_revokes_sessions(self) -> None:
        hashed = hash_password("StrongPass!99")
        self.assertTrue(verify_password("StrongPass!99", hashed))
        self.assertFalse(verify_password("WrongPass!99", hashed))

        # Email verify
        vtok = self.user_a["email_verification"]["verification_token"]
        verified = self.svc.verify_email(vtok)
        self.assertTrue(verified["verified"])

        # Password reset revokes prior session
        old_tok = self.user_a["session"]["access_token"]
        reset_req = self.svc.request_password_reset("alice@example.com")
        self.svc.confirm_password_reset(reset_req["reset_token"], "NewAlicePass#789")
        with self.assertRaises(PermissionError):
            self.svc.authenticate_session(old_tok)
        relogin = self.svc.login("alice@example.com", "NewAlicePass#789")
        self.assertEqual(relogin["user"]["id"], self.aid)

    def test_1_user_a_cannot_access_user_b_conversations(self) -> None:
        conv_b = self.svc.create_conversation(self.bid, "Bob Private Chat", [{"role": "user", "content": "secret"}])
        self.assertIsNone(self.svc.get_conversation(self.aid, conv_b["id"]))
        self.assertEqual(self.svc.list_conversations(self.aid), [])
        self.assertEqual(len(self.svc.list_conversations(self.bid)), 1)

    def test_2_user_a_cannot_read_user_b_activity_and_memories(self) -> None:
        self.svc.log_activity(self.bid, "memory.saved", "memory", "mem_b_1")
        alice_logs = self.svc.list_activity(self.aid)
        self.assertFalse(any(l["resource_id"] == "mem_b_1" for l in alice_logs))

    def test_3_user_a_cannot_use_user_b_api_credentials(self) -> None:
        cred_b = self.svc.save_api_credential(self.bid, "gemini", "AIzaBobSecretKey123456", "Bob Gemini")
        self.assertEqual(cred_b["key_hint"], "…3456")
        self.assertNotIn("AIzaBobSecretKey123456", str(cred_b))
        self.assertEqual(self.svc.list_api_credentials(self.aid), [])
        with self.assertRaises(PermissionError):
            self.svc.resolve_api_credential_secret(self.aid, cred_b["id"])
        self.assertEqual(
            self.svc.resolve_api_credential_secret(self.bid, cred_b["id"]),
            "AIzaBobSecretKey123456",
        )

    def test_4_user_a_cannot_control_user_b_devices(self) -> None:
        dev_b = self.svc.register_user_device(self.bid, "Bob Tablet")
        self.assertEqual(self.svc.list_user_devices(self.aid), [])
        with self.assertRaises(PermissionError):
            self.svc.revoke_user_device(self.aid, dev_b["device_id"])
        with self.assertRaises(PermissionError):
            self.svc.rotate_device_token(self.aid, dev_b["device_id"])

    def test_5_revoked_devices_and_rotated_tokens_cannot_reconnect(self) -> None:
        dev = self.svc.register_user_device(self.aid, "Alice Pad")
        old_token = dev["device_token"]
        auth_ok = self.svc.authenticate_device_token(old_token)
        self.assertEqual(auth_ok["owner_user_id"], self.aid)

        rotated = self.svc.rotate_device_token(self.aid, dev["device_id"])
        with self.assertRaises(PermissionError):
            self.svc.authenticate_device_token(old_token)
        self.assertEqual(self.svc.authenticate_device_token(rotated["device_token"])["device_id"], dev["device_id"])

        self.svc.revoke_user_device(self.aid, dev["device_id"])
        with self.assertRaises(PermissionError):
            self.svc.authenticate_device_token(rotated["device_token"])

    def test_6_expired_sessions_cannot_access_protected_resources(self) -> None:
        tok = self.user_a["session"]["access_token"]
        sid = self.user_a["session"]["session_id"]
        past = (datetime.now(timezone.utc) - timedelta(hours=1)).isoformat()
        with self.db.connect() as conn:
            conn.execute("UPDATE sessions SET expires_at = ? WHERE id = ?", (past, sid))
        with self.assertRaises(PermissionError):
            self.svc.authenticate_session(tok)

    def test_7_unauthenticated_and_logout_all_blocked(self) -> None:
        with self.assertRaises(PermissionError):
            self.svc.authenticate_session(None)
        with self.assertRaises(PermissionError):
            self.svc.authenticate_session("")

        dev = self.svc.register_user_device(self.bid, "Bob Phone")
        tok_b = self.user_b["session"]["access_token"]
        self.svc.logout_all(self.bid, revoke_devices=True)
        with self.assertRaises(PermissionError):
            self.svc.authenticate_session(tok_b)
        with self.assertRaises(PermissionError):
            self.svc.authenticate_device_token(dev["device_token"])


if __name__ == "__main__":
    unittest.main()

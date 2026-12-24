"""Tests for Phase 2 backend additions: conversation search/rename/delete and /api/models catalog."""

from __future__ import annotations

import unittest

from app.auth import CredentialCipher, MultiUserService
from app.database import Database
from app.main import create_app


class TestModelsAndConversations(unittest.TestCase):
    def setUp(self) -> None:
        self.db = Database(":memory:")
        self.svc = MultiUserService(self.db, cipher=CredentialCipher(master_secret="test-secret-key-2026"))
        self.alice = self.svc.register("alice@test.com", "AlicePass!123", "Alice")
        self.bob = self.svc.register("bob@test.com", "BobPass!456", "Bob")
        self.aid = self.alice["user"]["id"]
        self.bid = self.bob["user"]["id"]

    def test_conversation_search_rename_and_delete_isolated(self) -> None:
        c1 = self.svc.create_conversation(self.aid, "Android UI Plan", [{"role": "user", "content": "Gemini style"}])
        self.svc.create_conversation(self.aid, "Grocery List", [{"role": "user", "content": "Milk"}])
        bob_c = self.svc.create_conversation(self.bid, "Bob Android Secret", [{"role": "user", "content": "hidden"}])

        # Search scoped strictly to Alice
        hits = self.svc.list_conversations(self.aid, query="android")
        self.assertEqual(len(hits), 1)
        self.assertEqual(hits[0]["id"], c1["id"])

        # Rename works for owner, blocked for non-owner
        self.assertIsNone(self.svc.update_conversation(self.aid, bob_c["id"], title="Hacked"))
        renamed = self.svc.update_conversation(self.aid, c1["id"], title="JARVIS Chat UI")
        self.assertEqual(renamed["title"], "JARVIS Chat UI")

        # Delete works for owner, blocked for non-owner
        self.assertFalse(self.svc.delete_conversation(self.aid, bob_c["id"]))
        self.assertTrue(self.svc.delete_conversation(self.aid, c1["id"]))
        self.assertIsNone(self.svc.get_conversation(self.aid, c1["id"]))

    def test_models_endpoint_registered_in_openapi(self) -> None:
        app = create_app(db_path=":memory:")
        paths = app.openapi()["paths"]
        self.assertIn("/api/models", paths)
        self.assertIn("patch", paths["/api/account/conversations/{conv_id}"])
        self.assertIn("delete", paths["/api/account/conversations/{conv_id}"])


if __name__ == "__main__":
    unittest.main()

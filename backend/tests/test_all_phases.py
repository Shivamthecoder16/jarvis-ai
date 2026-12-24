"""Unit tests for Phases 2B, 2C, 3A, and 3B."""

from __future__ import annotations

import base64
import tempfile
import unittest
from pathlib import Path

from app.agent.multimodal import UnconfiguredImageGenerator, analyze_image_metadata_or_unavailable, validate_image_payload
from app.database import Database
from app.storage_adapter import FirestoreAdapterStub, LocalDatabaseAdapter, search_memory_and_history
from app.tools.docs_agent import SafeFileAgent, _assert_safe_public_url


class TestPhase2CStorageAndSearch(unittest.TestCase):
    def test_storage_adapter_reports_local_and_firestore_stub(self) -> None:
        db = Database(":memory:")
        local = LocalDatabaseAdapter(db)
        st = local.status()
        self.assertTrue(st["ephemeral"])
        self.assertIn(st["backend"], ("sqlite", "json_fallback"))

        fs = FirestoreAdapterStub(project_id="demo-proj")
        self.assertFalse(fs.is_ephemeral)
        self.assertFalse(fs.status()["active"])

    def test_unified_search_across_tables(self) -> None:
        db = Database(":memory:")
        with db.connect() as conn:
            conn.execute(
                "INSERT INTO memories (id, category, key, value, source, created_at, updated_at) "
                "VALUES ('m1', 'preference', 'tablet', 'realme Pad 2', 'user', '2026-01-01', '2026-01-01')"
            )
            conn.execute(
                "INSERT INTO notes (id, title, content, tags_json, created_at, updated_at) "
                "VALUES ('n1', 'Tablet Setup', 'Install JARVIS on realme Pad 2', '[]', '2026-01-01', '2026-01-01')"
            )
        db.log_message("user", "Pair my realme tablet", mode="demo")

        res = search_memory_and_history(db, "realme")
        self.assertEqual(res["total"], 3)
        self.assertEqual(len(res["results"]["memories"]), 1)
        self.assertEqual(len(res["results"]["notes"]), 1)
        self.assertEqual(len(res["results"]["messages"]), 1)


class TestPhase3AFileAndWebAgents(unittest.TestCase):
    def test_safe_file_agent_blocks_traversal_and_protects_overwrite(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            agent = SafeFileAgent(Path(tmp))
            with self.assertRaises(ValueError):
                agent.create_document("../escape.txt", "nope")

            created = agent.create_document("notes/plan.md", "JARVIS Phase 3A notes")
            self.assertEqual(created["path"], "notes/plan.md")

            with self.assertRaises(PermissionError):
                agent.create_document("notes/plan.md", "overwrite attempt", overwrite=False)

            read_back = agent.read_document("notes/plan.md")
            self.assertIn("Phase 3A", read_back["content"])

            hits = agent.search_documents("Phase 3A")
            self.assertEqual(len(hits["matches"]), 1)

            overwritten = agent.create_document("notes/plan.md", "updated", overwrite=True)
            self.assertTrue(overwritten["overwritten"])

    def test_ssrf_blocks_private_and_non_http_urls(self) -> None:
        for bad in (
            "http://localhost:8080/api/status",
            "http://127.0.0.1/admin",
            "http://169.254.169.254/latest/meta-data/",
            "http://10.0.0.1/",
            "file:///etc/passwd",
        ):
            with self.assertRaises(ValueError):
                _assert_safe_public_url(bad)


class TestPhase3BMultimodal(unittest.TestCase):
    def test_image_validation_and_honest_unavailable_status(self) -> None:
        tiny_png_b64 = base64.b64encode(b"\x89PNG\r\n\x1a\nfake").decode()
        meta = validate_image_payload(tiny_png_b64, "image/png")
        self.assertEqual(meta["mime_type"], "image/png")
        self.assertGreater(meta["size_bytes"], 0)

        with self.assertRaises(ValueError):
            validate_image_payload(tiny_png_b64, "application/pdf")

        analysis = analyze_image_metadata_or_unavailable(tiny_png_b64, "image/png", "Describe", provider_configured=False)
        self.assertFalse(analysis["ok"])
        self.assertEqual(analysis["status"], "provider_not_configured")
        self.assertFalse(analysis["is_simulated"])

        gen = UnconfiguredImageGenerator().generate("A futuristic cyan dashboard")
        self.assertFalse(gen["ok"])
        self.assertEqual(gen["status"], "provider_not_configured")


if __name__ == "__main__":
    unittest.main()

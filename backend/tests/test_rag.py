import math
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from app.database import Database
from app.rag import RAGStore, chunk_text, cosine_similarity, local_embed


class TestZeroCostRAG(unittest.TestCase):
    def setUp(self) -> None:
        self.db = Database(":memory:")
        self.rag = RAGStore(self.db, gemini_api_key="")

    def test_chunk_text_overlap(self) -> None:
        text = ("Paragraph one about Python FastAPI backend architecture.\n\n" * 25).strip()
        chunks = chunk_text(text, chunk_size=300, overlap=60)
        self.assertGreater(len(chunks), 2)
        self.assertTrue(all(len(c) > 0 for c in chunks))

    def test_local_embed_normalized(self) -> None:
        vec = local_embed("JARVIS AI free semantic search on Android")
        self.assertEqual(len(vec), 128)
        norm = math.sqrt(sum(v * v for v in vec))
        self.assertAlmostEqual(norm, 1.0, places=5)
        self.assertGreater(
            cosine_similarity(local_embed("Android flashlight alarm"), local_embed("flashlight alarm on Android")),
            cosine_similarity(local_embed("Android flashlight alarm"), local_embed("banana chocolate recipe")),
        )

    def test_index_search_owner_isolation_and_delete(self) -> None:
        d1 = self.rag.index_document(
            title="Study Notes",
            content="Photosynthesis converts sunlight, water, and carbon dioxide into glucose and oxygen inside chloroplasts.",
            owner_user_id="user_a",
            source_type="pdf",
        )
        self.rag.index_document(
            title="Cooking Recipe",
            content="Boil pasta in salted water for ten minutes then mix with tomato sauce and basil leaves.",
            owner_user_id="user_a",
            source_type="text",
        )
        self.rag.index_document(
            title="Private Secret",
            content="Chloroplasts photosynthesis secret note belonging strictly to user B.",
            owner_user_id="user_b",
            source_type="note",
        )

        hits = self.rag.search("How does photosynthesis work?", owner_user_id="user_a", top_k=2)
        self.assertTrue(len(hits) >= 1)
        self.assertEqual(hits[0]["title"], "Study Notes")
        self.assertNotIn("Private Secret", [h["title"] for h in hits])

        ctx = self.rag.build_context_snippet("photosynthesis chloroplasts", owner_user_id="user_a")
        self.assertIn("Study Notes", ctx)
        self.assertNotIn("Private Secret", ctx)

        st = self.rag.status(owner_user_id="user_a")
        self.assertEqual(st["document_count"], 2)
        self.assertEqual(st["chunk_count"], 2)

        # User B cannot delete User A's document
        self.assertFalse(self.rag.delete_document(d1["id"], owner_user_id="user_b"))
        self.assertTrue(self.rag.delete_document(d1["id"], owner_user_id="user_a"))
        self.assertEqual(self.rag.status(owner_user_id="user_a")["document_count"], 1)


if __name__ == "__main__":
    unittest.main()

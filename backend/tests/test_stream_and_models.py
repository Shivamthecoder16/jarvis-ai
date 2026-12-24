"""Tests for SSE chat streaming reply extraction and provider/model overrides."""

from __future__ import annotations

import asyncio
import json
import unittest

from app.main import create_app
from app.models import ChatRequest


def _find_route_endpoint(app, path: str, method: str = "POST"):
    for route in app.routes:
        if getattr(route, "path", None) == path and method in getattr(route, "methods", set()):
            return route.endpoint
    raise AssertionError(f"Route {method} {path} not found")


async def _collect_sse_body(streaming_response) -> str:
    chunks: list[str] = []
    async for chunk in streaming_response.body_iterator:
        if isinstance(chunk, bytes):
            chunks.append(chunk.decode("utf-8"))
        else:
            chunks.append(str(chunk))
    return "".join(chunks)


def _parse_sse(text: str) -> list[dict]:
    events = []
    for line in text.splitlines():
        if line.startswith("data:"):
            raw = line[len("data:"):].strip()
            if raw:
                events.append(json.loads(raw))
    return events


class TestStreamAndModels(unittest.TestCase):
    def setUp(self) -> None:
        self.app = create_app(db_path=":memory:")
        self.chat_fn = _find_route_endpoint(self.app, "/api/chat", "POST")
        self.stream_fn = _find_route_endpoint(self.app, "/api/chat/stream", "POST")
        self.history_fn = _find_route_endpoint(self.app, "/api/conversations/current", "GET") if any(
            getattr(r, "path", None) == "/api/conversations/current" for r in self.app.routes
        ) else None

    def test_chat_stream_emits_real_content_and_reply(self) -> None:
        resp = self.stream_fn(ChatRequest(message="Hello"), x_gemini_api_key=None)
        body = asyncio.run(_collect_sse_body(resp))
        events = _parse_sse(body)
        types = [e["type"] for e in events]
        self.assertIn("status", types)
        self.assertIn("token", types)
        self.assertIn("done", types)

        streamed = "".join(e.get("delta", "") for e in events if e["type"] == "token").strip()
        done_event = next(e for e in events if e["type"] == "done")
        result = done_event["result"]
        msg_content = (result.get("message") or {}).get("content", "").strip()
        reply = result.get("reply", "").strip()

        self.assertTrue(len(streamed) > 0, "Streamed token deltas must not be empty")
        self.assertNotEqual(streamed, "Done.")
        self.assertEqual(streamed, msg_content)
        self.assertEqual(reply, msg_content)

    def test_chat_and_stream_accept_provider_and_model_override(self) -> None:
        chat_data = self.chat_fn(
            ChatRequest(message="calculate 12 + 30", provider="demo", model="demo-local"),
            x_gemini_api_key=None,
        )
        self.assertIn("42", (chat_data.get("message") or {}).get("content", ""))

        stream_resp = self.stream_fn(
            ChatRequest(message="calculate 10 * 5", provider="demo", model="demo-local"),
            x_gemini_api_key=None,
        )
        body = asyncio.run(_collect_sse_body(stream_resp))
        events = _parse_sse(body)
        streamed = "".join(e.get("delta", "") for e in events if e["type"] == "token")
        self.assertIn("50", streamed)

    def test_consecutive_messages_not_duplicated(self) -> None:
        for text in ("Hello", "calculate 2 + 2"):
            resp = self.stream_fn(ChatRequest(message=text), x_gemini_api_key=None)
            body = asyncio.run(_collect_sse_body(resp))
            events = _parse_sse(body)
            self.assertTrue(any(e["type"] == "done" for e in events))

        msgs = self.app.state.db.list_messages() if hasattr(self.app.state, "db") else None
        if msgs is not None:
            user_msgs = [m["content"] for m in msgs if m["role"] == "user"]
            assistant_msgs = [m["content"] for m in msgs if m["role"] == "assistant"]
            self.assertEqual(user_msgs, ["Hello", "calculate 2 + 2"])
            self.assertEqual(len(assistant_msgs), 2)


if __name__ == "__main__":
    unittest.main()

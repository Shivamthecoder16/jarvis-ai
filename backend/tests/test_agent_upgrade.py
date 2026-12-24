"""Automated tests for the JARVIS AI real-LLM autonomous agent upgrade.

Uses unittest.mock so no paid API keys or outbound network access are required.
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.agent.execution import ExecutionEngine
from app.agent.memory import MemoryManager
from app.agent.permissions import PermissionManager
from app.agent.planner import TaskPlanner
from app.agent.providers import (
    AnthropicProvider,
    GeminiProvider,
    LLMResponse,
    OllamaProvider,
    OpenAIProvider,
    ToolCall,
)
from app.agent.reasoning import ReasoningEngine
from app.agent.recovery import ErrorRecoverySystem
from app.agent.verifier import ToolResultVerifier
from app.config import Settings
from app.database import Database
from app.tools import build_default_registry
from app.tools.notes import NotesService
from app.tools.tasks import TasksService


def _build_stack(db_path: str, provider_name: str = "openai"):
    cfg = Settings(
        provider=provider_name,
        openai_api_key="test-openai-key",
        gemini_api_key="test-gemini-key",
        anthropic_api_key="test-anthropic-key",
        ollama_model="llama3.1",
        db_path=db_path,
        max_agent_steps=5,
        context_messages=8,
    )
    db = Database(db_path)
    db.set_setting("active_provider", provider_name)
    notes = NotesService(db)
    tasks = TasksService(db)
    memory = MemoryManager(db)
    registry = build_default_registry(db, notes, tasks, memory)
    permissions = PermissionManager(db)
    recovery = ErrorRecoverySystem(max_retries=1)
    verifier = ToolResultVerifier()
    planner = TaskPlanner()
    executor = ExecutionEngine(db, registry, permissions, recovery, verifier)
    reasoning = ReasoningEngine(cfg, db, memory, planner, executor)
    return db, notes, tasks, memory, registry, permissions, verifier, executor, reasoning


class TestProviderAdapters(unittest.TestCase):
    def test_openai_tool_call_parsing(self) -> None:
        mock_payload = {
            "choices": [
                {
                    "finish_reason": "tool_calls",
                    "message": {
                        "content": "",
                        "tool_calls": [
                            {
                                "id": "call_1",
                                "type": "function",
                                "function": {"name": "calculator", "arguments": '{"expression": "6 * 7"}'},
                            }
                        ],
                    },
                }
            ],
            "usage": {"total_tokens": 42},
        }
        p = OpenAIProvider("k", "gpt-4o-mini", "https://api.openai.com/v1")
        with patch("app.agent.providers._post_json", return_value=mock_payload) as mock_post:
            resp = p.generate([{"role": "user", "content": "6*7"}], tools=[{"type": "function"}])
        self.assertFalse(resp.is_simulated)
        self.assertEqual(len(resp.tool_calls), 1)
        self.assertEqual(resp.tool_calls[0].name, "calculator")
        self.assertEqual(resp.tool_calls[0].arguments, {"expression": "6 * 7"})
        self.assertEqual(mock_post.call_args[0][0], "https://api.openai.com/v1/chat/completions")

    def test_gemini_tool_call_parsing(self) -> None:
        mock_payload = {
            "candidates": [
                {
                    "finishReason": "STOP",
                    "content": {
                        "parts": [
                            {"functionCall": {"name": "datetime", "args": {"timezone": "IST"}}}
                        ]
                    },
                }
            ]
        }
        p = GeminiProvider("k", "gemini-2.0-flash")
        with patch("app.agent.providers._post_json", return_value=mock_payload):
            resp = p.generate([{"role": "user", "content": "time in IST"}], tools=[{"name": "datetime"}])
        self.assertEqual(resp.provider, "gemini")
        self.assertEqual(resp.tool_calls[0].name, "datetime")
        self.assertEqual(resp.tool_calls[0].arguments, {"timezone": "IST"})

    def test_anthropic_tool_call_parsing(self) -> None:
        mock_payload = {
            "stop_reason": "tool_use",
            "content": [
                {"type": "text", "text": "Checking notes."},
                {"type": "tool_use", "id": "toolu_1", "name": "notes_list", "input": {"query": "work"}},
            ],
        }
        p = AnthropicProvider("k", "claude-3-5-sonnet-latest")
        with patch("app.agent.providers._post_json", return_value=mock_payload):
            resp = p.generate([{"role": "user", "content": "find work notes"}], tools=[{"name": "notes_list"}])
        self.assertEqual(resp.provider, "anthropic")
        self.assertEqual(resp.tool_calls[0].name, "notes_list")
        self.assertEqual(resp.tool_calls[0].arguments, {"query": "work"})

    def test_ollama_tool_call_parsing(self) -> None:
        mock_payload = {
            "message": {
                "content": "",
                "tool_calls": [
                    {"function": {"name": "calculator", "arguments": {"expression": "10 + 5"}}}
                ],
            }
        }
        p = OllamaProvider("http://localhost:11434", "llama3.1")
        with patch("app.agent.providers._post_json", return_value=mock_payload):
            resp = p.generate([{"role": "user", "content": "10+5"}], tools=[{"type": "function"}])
        self.assertEqual(resp.provider, "ollama")
        self.assertFalse(resp.is_simulated)
        self.assertEqual(resp.tool_calls[0].arguments, {"expression": "10 + 5"})


class TestSchemaValidationAndVerifier(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = os.path.join(self.tmpdir.name, "test.db")
        _, _, _, _, self.registry, _, self.verifier, _, _ = _build_stack(self.db_path)

    def tearDown(self) -> None:
        self.tmpdir.cleanup()

    def test_provider_schema_exports(self) -> None:
        oa = self.registry.export_tools_for_provider("openai")
        gm = self.registry.export_tools_for_provider("gemini")
        an = self.registry.export_tools_for_provider("anthropic")
        self.assertEqual(oa[0]["type"], "function")
        self.assertIn("parameters", gm[0])
        self.assertEqual(gm[0]["parameters"]["type"], "OBJECT")
        self.assertIn("input_schema", an[0])

    def test_validate_args_rejects_bad_payloads(self) -> None:
        with self.assertRaises(ValueError):
            self.registry.validate_args("calculator", {})  # missing required
        with self.assertRaises(ValueError):
            self.registry.validate_args("calculator", {"expression": "1+1", "rogue": "x"})  # unexpected
        with self.assertRaises(ValueError):
            self.registry.validate_args("datetime", {"offset_days": "not_an_int"})
        ok = self.registry.validate_args("datetime", {"timezone": "UTC", "offset_days": "2"})
        self.assertEqual(ok["offset_days"], 2)

    def test_verifier_checks(self) -> None:
        self.assertTrue(self.verifier.verify("calculator", {"result": 42}).passed)
        self.assertFalse(self.verifier.verify("calculator", {"result": float("inf")}).passed)
        self.assertTrue(self.verifier.verify("datetime", {"iso": "2026-12-22T14:00:00+00:00"}).passed)
        self.assertFalse(self.verifier.verify("datetime", {"iso": "bad-date"}).passed)
        sim_web = self.verifier.verify("web_research", {"is_simulated": True, "results": []})
        self.assertEqual(sim_web.confidence, "low")
        self.assertFalse(self.verifier.verify("notes_list", {"count": 2, "notes": []}).passed)
        self.assertFalse(self.verifier.verify("notes_create", {"title": "No ID"}).passed)


class TestAutonomousMultiStepLoop(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = os.path.join(self.tmpdir.name, "loop.db")
        (
            self.db,
            self.notes,
            self.tasks,
            self.memory,
            self.registry,
            self.permissions,
            self.verifier,
            self.executor,
            self.reasoning,
        ) = _build_stack(self.db_path, provider_name="openai")
        self.memory.save_memory("preference", "name", "Alex")
        self.db.log_message("user", "Earlier I mentioned project Apollo.")
        self.db.log_message("assistant", "Got it, noted Apollo.")

    def tearDown(self) -> None:
        self.tmpdir.cleanup()

    def test_multi_step_tool_chaining_and_context(self) -> None:
        captured_calls = []

        class FakeMultiStepProvider:
            name = "openai"
            model = "fake-gpt"
            is_simulated = False

            def generate(self, messages, tools=None, system_prompt=""):
                captured_calls.append({"messages": list(messages), "system": system_prompt, "tools": tools})
                if len(captured_calls) == 1:
                    return LLMResponse(
                        content="",
                        tool_calls=[ToolCall("c1", "calculator", {"expression": "10 * 5"})],
                        provider="openai",
                        model="fake-gpt",
                        is_simulated=False,
                    )
                if len(captured_calls) == 2:
                    return LLMResponse(
                        content="",
                        tool_calls=[ToolCall("c2", "datetime", {"timezone": "UTC"})],
                        provider="openai",
                        model="fake-gpt",
                        is_simulated=False,
                    )
                return LLMResponse(
                    content="Alex, 10 * 5 = 50 and I checked the current UTC time.",
                    tool_calls=[],
                    provider="openai",
                    model="fake-gpt",
                    is_simulated=False,
                )

        with patch("app.agent.reasoning.resolve_provider", return_value=FakeMultiStepProvider()):
            res = self.reasoning.handle_user_message("Compute 10*5 and check UTC time")

        self.assertEqual(res["status"], "completed")
        self.assertFalse(res["is_simulated"])
        self.assertEqual(len(res["steps"]), 2)
        self.assertEqual(len(res["verifications"]), 2)
        self.assertTrue(all(v["passed"] for v in res["verifications"]))
        self.assertIn("50", res["message"]["content"])
        # Confirm memory & prior conversation history were sent to the LLM
        self.assertIn("Alex", captured_calls[0]["system"])
        prior_texts = " ".join(m.get("content", "") for m in captured_calls[0]["messages"])
        self.assertIn("Apollo", prior_texts)

    def test_llm_cannot_bypass_approval_for_medium_or_high(self) -> None:
        note = self.notes.create_note("Protected", "Keep me safe")

        class FakeRiskyProvider:
            name = "openai"
            model = "fake-gpt"
            is_simulated = False
            step = 0

            def generate(self, messages, tools=None, system_prompt=""):
                self.step += 1
                if self.step == 1:
                    return LLMResponse(
                        content="",
                        tool_calls=[
                            ToolCall("c1", "notes_create", {"title": "LLM Note", "content": "Hello"}),
                            ToolCall("c2", "notes_delete", {"note_id": note["id"]}),
                        ],
                        provider="openai",
                        model="fake-gpt",
                        is_simulated=False,
                    )
                return LLMResponse(
                    content="Both actions are queued awaiting your approval and have not executed yet.",
                    tool_calls=[],
                    provider="openai",
                    model="fake-gpt",
                    is_simulated=False,
                )

        with patch("app.agent.reasoning.resolve_provider", return_value=FakeRiskyProvider()):
            res = self.reasoning.handle_user_message("Create a note and delete my old note")

        self.assertEqual(res["status"], "awaiting_approval")
        self.assertEqual(len(res["pending_approvals"]), 2)
        # Neither write nor delete may have executed silently!
        self.assertEqual(self.notes.list_notes()["count"], 1)
        self.assertEqual(self.notes.list_notes()["notes"][0]["id"], note["id"])

    def test_provider_failure_is_transparent(self) -> None:
        class FailingProvider:
            name = "openai"
            model = "fake-gpt"
            is_simulated = False

            def generate(self, messages, tools=None, system_prompt=""):
                raise RuntimeError("Invalid API key")

        with patch("app.agent.reasoning.resolve_provider", return_value=FailingProvider()):
            res = self.reasoning.handle_user_message("Hello JARVIS")

        self.assertEqual(res["status"], "completed_with_errors")
        self.assertIn("Provider Error", res["message"]["content"])
        self.assertIn("No simulated AI text was substituted", res["message"]["content"])


class TestPhase2SecurityAndVerification(unittest.TestCase):
    def test_gemini_thought_signature_round_trip(self) -> None:
        mock_payload = {
            "candidates": [
                {
                    "finishReason": "STOP",
                    "content": {
                        "parts": [
                            {
                                "functionCall": {"name": "calculator", "args": {"expression": "2 + 2"}},
                                "thoughtSignature": "sig_abc123",
                            }
                        ]
                    },
                }
            ]
        }
        p = GeminiProvider("k", "gemini-3.5-flash-lite")
        with patch("app.agent.providers._post_json", return_value=mock_payload):
            resp = p.generate([{"role": "user", "content": "2+2"}], tools=[{"name": "calculator"}])
        self.assertEqual(resp.tool_calls[0].thought_signature, "sig_abc123")
        serialized = resp.tool_calls[0].to_dict()
        self.assertEqual(serialized["thought_signature"], "sig_abc123")

        with patch("app.agent.providers._post_json", return_value=mock_payload) as mock_post:
            p.generate(
                [
                    {"role": "user", "content": "2+2"},
                    {"role": "assistant", "content": "", "tool_calls": [serialized]},
                    {"role": "tool", "name": "calculator", "content": '{"result": 4}'},
                ]
            )
        sent_contents = mock_post.call_args[0][1]["contents"]
        model_parts = sent_contents[1]["parts"]
        self.assertEqual(model_parts[0]["thoughtSignature"], "sig_abc123")

    def test_verification_failure_is_flagged_before_reporting_success(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "verif.db")
            _, _, _, _, _, _, _, executor, reasoning = _build_stack(db_path, provider_name="openai")
            captured = []

            class FakeBadCalcProvider:
                name = "openai"
                model = "fake-gpt"
                is_simulated = False

                def generate(self, messages, tools=None, system_prompt=""):
                    captured.append(list(messages))
                    if len(captured) == 1:
                        return LLMResponse(
                            content="",
                            tool_calls=[ToolCall("c1", "calculator", {"expression": "1 + 1"})],
                            provider="openai",
                            model="fake-gpt",
                            is_simulated=False,
                        )
                    return LLMResponse(
                        content="Verification failed, so I cannot confirm success.",
                        tool_calls=[],
                        provider="openai",
                        model="fake-gpt",
                        is_simulated=False,
                    )

            bad_verif = {"passed": False, "confidence": "low", "checks": ["finite_number:fail"], "note": "Non-finite"}
            from app.agent.verifier import VerificationResult
            with patch("app.agent.reasoning.resolve_provider", return_value=FakeBadCalcProvider()), \
                 patch.object(executor.verifier, "verify", return_value=VerificationResult(**bad_verif)):
                res = reasoning.handle_user_message("Compute 1+1")

            self.assertEqual(res["status"], "completed_with_errors")
            self.assertEqual(res["steps"][0]["status"], "verification_failed")
            tool_msg = json.loads(captured[1][-1]["content"])
            self.assertEqual(tool_msg["status"], "verification_failed")
            self.assertIn("Do NOT report this step as fully verified", tool_msg["warning"])

    def test_conversation_summary_and_server_side_key_default(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "sum.db")
            db, _, _, memory, *_ = _build_stack(db_path)
            cfg = Settings(db_path=db_path)
            self.assertFalse(cfg.allow_byok_header)

            db.log_message("user", "I prefer concise technical answers.")
            db.log_message("assistant", "Understood.")
            summary = memory.summarize_recent_messages(title="Chat #1", limit=10)
            self.assertEqual(summary["category"], "summary")
            self.assertIn("concise technical answers", summary["value"])

            # Ensure user can edit the generated summary
            updated = memory.update_memory(summary["id"], value="Prefers concise answers.")
            self.assertEqual(updated["value"], "Prefers concise answers.")


if __name__ == "__main__":
    unittest.main(verbosity=2)

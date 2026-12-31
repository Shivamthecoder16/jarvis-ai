"""Modular LLM Provider system with native structured tool calling (stdlib urllib)."""

from __future__ import annotations

import json
import urllib.request
from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from typing import Any

from app.config import Settings


@dataclass
class ToolCall:
    id: str
    name: str
    arguments: dict[str, Any] = field(default_factory=dict)
    thought_signature: str | None = None

    def to_dict(self) -> dict[str, Any]:
        out: dict[str, Any] = {"id": self.id, "name": self.name, "arguments": self.arguments}
        if self.thought_signature is not None:
            out["thought_signature"] = self.thought_signature
        return out


@dataclass
class LLMResponse:
    content: str
    tool_calls: list[ToolCall] = field(default_factory=list)
    provider: str = "demo"
    model: str = "jarvis-demo-planner-v1"
    is_simulated: bool = True
    finish_reason: str = "stop"
    usage: dict[str, Any] = field(default_factory=dict)


import urllib.error


def _post_json(
    url: str,
    payload: dict[str, Any],
    headers: dict[str, str] | None = None,
    timeout: float = 30.0,
) -> dict[str, Any]:
    data = json.dumps(payload).encode("utf-8")
    req_headers = {"Content-Type": "application/json", **(headers or {})}
    req = urllib.request.Request(url, data=data, headers=req_headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        raw_body = ""
        try:
            raw_body = exc.read().decode("utf-8", errors="replace")
        except Exception:
            pass
        detail = raw_body[:400]
        try:
            parsed = json.loads(raw_body)
            if isinstance(parsed, dict):
                err = parsed.get("error")
                if isinstance(err, dict) and err.get("message"):
                    detail = str(err["message"])
                elif parsed.get("message"):
                    detail = str(parsed["message"])
        except Exception:
            pass
        raise RuntimeError(f"HTTP {exc.code}: {detail or exc.reason}") from exc


def _safe_parse_args(raw: Any) -> dict[str, Any]:
    if isinstance(raw, dict):
        return raw
    if isinstance(raw, str):
        raw = raw.strip()
        if not raw:
            return {}
        try:
            parsed = json.loads(raw)
            return parsed if isinstance(parsed, dict) else {"value": parsed}
        except json.JSONDecodeError:
            return {}
    return {}


class AIProvider(ABC):
    name: str
    model: str
    is_simulated: bool

    @abstractmethod
    def generate(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        system_prompt: str = "",
    ) -> LLMResponse:
        """Generate a response and optional structured tool calls from normalized messages."""

    def synthesize(self, system_prompt: str, user_prompt: str) -> str:
        """Backward-compatible single-turn text synthesis helper."""
        resp = self.generate(
            messages=[{"role": "user", "content": user_prompt}],
            tools=None,
            system_prompt=system_prompt,
        )
        return resp.content


class DemoProvider(AIProvider):
    """Explicitly simulated local provider used when no real LLM is configured."""

    name = "demo"
    model = "jarvis-demo-planner-v1"
    is_simulated = True

    def generate(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        system_prompt: str = "",
    ) -> LLMResponse:
        return LLMResponse(
            content=(
                "[Demo Mode — Simulated AI Response] "
                "No external or local LLM provider is configured. Local tools, approvals, "
                "and SQLite memory remain fully functional."
            ),
            tool_calls=[],
            provider=self.name,
            model=self.model,
            is_simulated=True,
            finish_reason="stop",
        )


class OpenAIProvider(AIProvider):
    """Works with OpenAI, OpenRouter, Groq, vLLM, LM Studio, or any OpenAI-compatible API."""

    name = "openai"
    is_simulated = False

    def __init__(self, api_key: str, model: str, base_url: str, timeout: float = 30.0) -> None:
        self.api_key = api_key
        self.model = model
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout

    def generate(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        system_prompt: str = "",
    ) -> LLMResponse:
        api_messages: list[dict[str, Any]] = []
        if system_prompt:
            api_messages.append({"role": "system", "content": system_prompt})

        for msg in messages:
            role = msg.get("role", "user")
            if role == "tool":
                api_messages.append(
                    {
                        "role": "tool",
                        "tool_call_id": msg.get("tool_call_id", "call_unknown"),
                        "content": msg.get("content", "{}"),
                    }
                )
            elif role == "assistant" and msg.get("tool_calls"):
                api_messages.append(
                    {
                        "role": "assistant",
                        "content": str(msg.get("content") or ""),
                        "tool_calls": [
                            {
                                "id": tc["id"],
                                "type": "function",
                                "function": {
                                    "name": tc["name"],
                                    "arguments": json.dumps(tc.get("arguments", {})),
                                },
                            }
                            for tc in msg["tool_calls"]
                        ],
                    }
                )
            else:
                api_messages.append({"role": role, "content": msg.get("content", "")})

        payload: dict[str, Any] = {
            "model": self.model,
            "messages": api_messages,
            "temperature": 0.2,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"

        headers = {"Authorization": f"Bearer {self.api_key}"} if self.api_key else {}
        data = _post_json(
            f"{self.base_url}/chat/completions",
            payload,
            headers=headers,
            timeout=self.timeout,
        )
        choice = data["choices"][0]
        raw_msg = choice.get("message", {})
        parsed_calls: list[ToolCall] = []
        for idx, tc in enumerate(raw_msg.get("tool_calls") or []):
            fn = tc.get("function", {})
            parsed_calls.append(
                ToolCall(
                    id=tc.get("id") or f"call_{idx + 1}",
                    name=fn.get("name", ""),
                    arguments=_safe_parse_args(fn.get("arguments")),
                )
            )
        return LLMResponse(
            content=(raw_msg.get("content") or "").strip(),
            tool_calls=parsed_calls,
            provider=self.name,
            model=self.model,
            is_simulated=False,
            finish_reason=choice.get("finish_reason", "stop"),
            usage=data.get("usage", {}),
        )


class GeminiProvider(AIProvider):
    """Google Gemini API with native function_declarations / functionCall support."""

    name = "gemini"
    is_simulated = False

    def __init__(self, api_key: str, model: str, timeout: float = 30.0) -> None:
        self.api_key = api_key
        self.model = model
        self.timeout = timeout

    def generate(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        system_prompt: str = "",
    ) -> LLMResponse:
        contents: list[dict[str, Any]] = []
        last_tool_turn_signed = True
        for msg in messages:
            role = msg.get("role", "user")
            if role == "tool":
                if last_tool_turn_signed:
                    try:
                        resp_obj = json.loads(msg.get("content", "{}"))
                    except json.JSONDecodeError:
                        resp_obj = {"output": msg.get("content", "")}
                    if not isinstance(resp_obj, dict):
                        resp_obj = {"output": resp_obj}
                    contents.append(
                        {
                            "role": "user",
                            "parts": [
                                {
                                    "functionResponse": {
                                        "name": msg.get("name", "tool"),
                                        "response": resp_obj,
                                    }
                                }
                            ],
                        }
                    )
                else:
                    contents.append(
                        {
                            "role": "user",
                            "parts": [{"text": f"[Tool {msg.get('name', 'tool')} result]: {str(msg.get('content', ''))[:3000]}"}],
                        }
                    )
            elif role == "assistant" and msg.get("tool_calls"):
                all_signed = all(bool(tc.get("thought_signature")) for tc in msg["tool_calls"])
                last_tool_turn_signed = all_signed
                if all_signed:
                    parts: list[dict[str, Any]] = []
                    if msg.get("content"):
                        parts.append({"text": msg["content"]})
                    for tc in msg["tool_calls"]:
                        fc_part: dict[str, Any] = {
                            "functionCall": {"name": tc["name"], "args": tc.get("arguments", {})},
                            "thoughtSignature": tc["thought_signature"],
                        }
                        parts.append(fc_part)
                    contents.append({"role": "model", "parts": parts})
                else:
                    # Tool call came from a non-Gemini fallback provider without a Gemini thoughtSignature;
                    # flatten safely to text so Gemini never rejects with HTTP 400 missing thought_signature.
                    summary = "; ".join(f"{tc['name']}({json.dumps(tc.get('arguments', {}))[:180]})" for tc in msg["tool_calls"])
                    txt = (msg.get("content") or "").strip()
                    combined = f"{txt}\n[Tool call: {summary}]".strip() if txt else f"[Tool call: {summary}]"
                    contents.append({"role": "model", "parts": [{"text": combined}]})
            else:
                last_tool_turn_signed = True
                g_role = "model" if role == "assistant" else "user"
                contents.append({"role": g_role, "parts": [{"text": msg.get("content", "")}]})

        payload: dict[str, Any] = {"contents": contents}
        if system_prompt:
            payload["system_instruction"] = {"parts": [{"text": system_prompt}]}
        if tools:
            payload["tools"] = [{"function_declarations": tools}]

        url = (
            f"https://generativelanguage.googleapis.com/v1beta/models/"
            f"{self.model}:generateContent?key={self.api_key}"
        )
        data = _post_json(url, payload, timeout=self.timeout)
        cand = data["candidates"][0]
        parts = cand.get("content", {}).get("parts", [])
        text_parts: list[str] = []
        parsed_calls: list[ToolCall] = []
        for idx, part in enumerate(parts):
            if "text" in part and part["text"]:
                text_parts.append(part["text"])
            elif "functionCall" in part:
                fc = part["functionCall"]
                parsed_calls.append(
                    ToolCall(
                        id=fc.get("id") or f"gemini_call_{idx + 1}",
                        name=fc.get("name", ""),
                        arguments=_safe_parse_args(fc.get("args")),
                        thought_signature=part.get("thoughtSignature"),
                    )
                )
        return LLMResponse(
            content="\n".join(text_parts).strip(),
            tool_calls=parsed_calls,
            provider=self.name,
            model=self.model,
            is_simulated=False,
            finish_reason=cand.get("finishReason", "STOP").lower(),
            usage=data.get("usageMetadata", {}),
        )


class AnthropicProvider(AIProvider):
    """Anthropic Claude Messages API with native tool_use / tool_result support."""

    name = "anthropic"
    is_simulated = False

    def __init__(self, api_key: str, model: str, timeout: float = 30.0) -> None:
        self.api_key = api_key
        self.model = model
        self.timeout = timeout

    def generate(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        system_prompt: str = "",
    ) -> LLMResponse:
        api_messages: list[dict[str, Any]] = []
        for msg in messages:
            role = msg.get("role", "user")
            if role == "tool":
                api_messages.append(
                    {
                        "role": "user",
                        "content": [
                            {
                                "type": "tool_result",
                                "tool_use_id": msg.get("tool_call_id", "tool_unknown"),
                                "content": msg.get("content", "{}"),
                            }
                        ],
                    }
                )
            elif role == "assistant" and msg.get("tool_calls"):
                blocks: list[dict[str, Any]] = []
                if msg.get("content"):
                    blocks.append({"type": "text", "text": msg["content"]})
                for tc in msg["tool_calls"]:
                    blocks.append(
                        {
                            "type": "tool_use",
                            "id": tc["id"],
                            "name": tc["name"],
                            "input": tc.get("arguments", {}),
                        }
                    )
                api_messages.append({"role": "assistant", "content": blocks})
            else:
                api_messages.append({"role": role, "content": msg.get("content", "")})

        payload: dict[str, Any] = {
            "model": self.model,
            "max_tokens": 1024,
            "messages": api_messages,
        }
        if system_prompt:
            payload["system"] = system_prompt
        if tools:
            payload["tools"] = tools

        headers = {
            "x-api-key": self.api_key,
            "anthropic-version": "2023-06-01",
        }
        data = _post_json(
            "https://api.anthropic.com/v1/messages",
            payload,
            headers=headers,
            timeout=self.timeout,
        )
        text_parts: list[str] = []
        parsed_calls: list[ToolCall] = []
        for block in data.get("content", []):
            btype = block.get("type")
            if btype == "text" and block.get("text"):
                text_parts.append(block["text"])
            elif btype == "tool_use":
                parsed_calls.append(
                    ToolCall(
                        id=block.get("id", f"toolu_{len(parsed_calls) + 1}"),
                        name=block.get("name", ""),
                        arguments=_safe_parse_args(block.get("input")),
                    )
                )
        return LLMResponse(
            content="\n".join(text_parts).strip(),
            tool_calls=parsed_calls,
            provider=self.name,
            model=self.model,
            is_simulated=False,
            finish_reason=data.get("stop_reason", "end_turn"),
            usage=data.get("usage", {}),
        )


class OllamaProvider(AIProvider):
    """Free local LLM via Ollama's /api/chat endpoint with native tool calling."""

    name = "ollama"
    is_simulated = False

    def __init__(self, base_url: str, model: str, timeout: float = 45.0) -> None:
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout = timeout

    def generate(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        system_prompt: str = "",
    ) -> LLMResponse:
        api_messages: list[dict[str, Any]] = []
        if system_prompt:
            api_messages.append({"role": "system", "content": system_prompt})

        for msg in messages:
            role = msg.get("role", "user")
            if role == "tool":
                api_messages.append({"role": "tool", "content": msg.get("content", "{}")})
            elif role == "assistant" and msg.get("tool_calls"):
                api_messages.append(
                    {
                        "role": "assistant",
                        "content": msg.get("content", ""),
                        "tool_calls": [
                            {
                                "function": {
                                    "name": tc["name"],
                                    "arguments": tc.get("arguments", {}),
                                }
                            }
                            for tc in msg["tool_calls"]
                        ],
                    }
                )
            else:
                api_messages.append({"role": role, "content": msg.get("content", "")})

        payload: dict[str, Any] = {
            "model": self.model,
            "messages": api_messages,
            "stream": False,
        }
        if tools:
            payload["tools"] = tools

        data = _post_json(f"{self.base_url}/api/chat", payload, timeout=self.timeout)
        raw_msg = data.get("message", {})
        parsed_calls: list[ToolCall] = []
        for idx, tc in enumerate(raw_msg.get("tool_calls") or []):
            fn = tc.get("function", {})
            parsed_calls.append(
                ToolCall(
                    id=f"ollama_call_{idx + 1}",
                    name=fn.get("name", ""),
                    arguments=_safe_parse_args(fn.get("arguments")),
                )
            )
        return LLMResponse(
            content=(raw_msg.get("content") or "").strip(),
            tool_calls=parsed_calls,
            provider=self.name,
            model=self.model,
            is_simulated=False,
            finish_reason="tool_calls" if parsed_calls else "stop",
            usage={},
        )


def resolve_provider(settings: Settings, requested: str | None = None) -> AIProvider:
    choice = (requested or settings.provider or "demo").lower()
    timeout = settings.llm_timeout_seconds
    if choice == "openai" and settings.has_openai_key():
        return OpenAIProvider(settings.openai_api_key, settings.openai_model, settings.openai_base_url, timeout=timeout)
    if choice == "gemini" and settings.has_gemini_key():
        return GeminiProvider(settings.gemini_api_key, settings.gemini_model, timeout=timeout)
    if choice == "anthropic" and settings.has_anthropic_key():
        return AnthropicProvider(settings.anthropic_api_key, settings.anthropic_model, timeout=timeout)
    if choice == "ollama" and settings.has_ollama_model():
        return OllamaProvider(settings.ollama_base_url, settings.ollama_model, timeout=max(timeout, 45.0))
    return DemoProvider()


def build_fallback_chain(settings: Settings, primary: AIProvider) -> list[AIProvider]:
    """Return an ordered list of free-tier LLM providers to try if the primary hits 429/5xx/timeout."""
    import os

    chain: list[AIProvider] = [primary]
    if primary.is_simulated:
        return chain
    seen: set[tuple[str, str]] = {(primary.name, getattr(primary, "model", ""))}
    timeout = settings.llm_timeout_seconds

    def _add(p: AIProvider) -> None:
        key = (p.name, getattr(p, "model", ""))
        if key not in seen:
            seen.add(key)
            chain.append(p)

    # 1. Groq free tier (ultra-fast Llama 3.3 70B)
    groq_key = (os.getenv("GROQ_API_KEY") or "").strip()
    if groq_key:
        p = OpenAIProvider(
            api_key=groq_key,
            model=(os.getenv("GROQ_MODEL") or "llama-3.3-70b-versatile").strip(),
            base_url="https://api.groq.com/openai/v1",
            timeout=timeout,
        )
        p.name = "groq"
        _add(p)

    # 2. OpenRouter free models
    or_key = (os.getenv("OPENROUTER_API_KEY") or "").strip()
    if or_key:
        p = OpenAIProvider(
            api_key=or_key,
            model=(os.getenv("OPENROUTER_MODEL") or "meta-llama/llama-3.3-70b-instruct:free").strip(),
            base_url="https://openrouter.ai/api/v1",
            timeout=timeout,
        )
        p.name = "openrouter"
        _add(p)

    # 3. Cloudflare Workers AI OpenAI-compatible free tier (already configured for images!)
    cf_acc = (os.getenv("CLOUDFLARE_ACCOUNT_ID") or "").strip()
    cf_tok = (os.getenv("CLOUDFLARE_API_TOKEN") or "").strip()
    if cf_acc and cf_tok:
        p = OpenAIProvider(
            api_key=cf_tok,
            model=(os.getenv("CLOUDFLARE_LLM_MODEL") or "@cf/meta/llama-3.3-70b-instruct-fp8-fast").strip(),
            base_url=f"https://api.cloudflare.com/client/v4/accounts/{cf_acc}/ai/v1",
            timeout=timeout,
        )
        p.name = "cloudflare"
        _add(p)

    return chain


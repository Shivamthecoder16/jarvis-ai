"""Secure environment-variable configuration for JARVIS AI."""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path


def _load_env_file(path: Path) -> None:
    if not path.is_file():
        return
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        key = key.strip()
        val = val.strip().strip('"').strip("'")
        if key and key not in os.environ:
            os.environ[key] = val


# Load .env from project root or backend directory if present
_PARENTS = Path(__file__).resolve().parents
_ROOT = _PARENTS[3] if len(_PARENTS) > 3 else _PARENTS[min(1, len(_PARENTS) - 1)]
_load_env_file(_ROOT / ".env")
_load_env_file(_ROOT / "backend" / ".env")


def _split_origins(raw: str) -> list[str]:
    return [item.strip() for item in raw.split(",") if item.strip()]


@dataclass
class Settings:
    provider: str = field(default_factory=lambda: os.getenv("JARVIS_PROVIDER", "demo").lower())
    openai_api_key: str = field(default_factory=lambda: os.getenv("OPENAI_API_KEY", ""))
    openai_model: str = field(default_factory=lambda: os.getenv("OPENAI_MODEL", "gpt-4o-mini"))
    openai_base_url: str = field(
        default_factory=lambda: os.getenv("OPENAI_BASE_URL", "https://api.openai.com/v1").rstrip("/")
    )
    gemini_api_key: str = field(default_factory=lambda: os.getenv("GEMINI_API_KEY", ""))
    gemini_model: str = field(default_factory=lambda: os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite"))
    anthropic_api_key: str = field(default_factory=lambda: os.getenv("ANTHROPIC_API_KEY", ""))
    anthropic_model: str = field(
        default_factory=lambda: os.getenv("ANTHROPIC_MODEL", "claude-3-5-sonnet-latest")
    )
    ollama_base_url: str = field(
        default_factory=lambda: os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").rstrip("/")
    )
    ollama_model: str = field(default_factory=lambda: os.getenv("OLLAMA_MODEL", ""))
    max_agent_steps: int = field(
        default_factory=lambda: max(1, int(os.getenv("JARVIS_MAX_AGENT_STEPS", "6")))
    )
    context_messages: int = field(
        default_factory=lambda: max(2, int(os.getenv("JARVIS_CONTEXT_MESSAGES", "12")))
    )
    llm_timeout_seconds: float = field(
        default_factory=lambda: float(os.getenv("JARVIS_LLM_TIMEOUT_SECONDS", "30"))
    )
    db_path: str = field(
        default_factory=lambda: os.getenv("JARVIS_DB_PATH", str(_ROOT / "backend" / "jarvis.db"))
    )
    host: str = field(default_factory=lambda: os.getenv("JARVIS_HOST", "0.0.0.0"))
    port: int = field(default_factory=lambda: int(os.getenv("JARVIS_PORT", "8000")))
    default_timezone: str = field(default_factory=lambda: os.getenv("JARVIS_DEFAULT_TIMEZONE", "UTC"))
    cors_origins: list[str] = field(
        default_factory=lambda: _split_origins(
            os.getenv(
                "JARVIS_CORS_ORIGINS",
                "http://localhost:5173,http://127.0.0.1:5173,http://localhost:4173,http://127.0.0.1:4173",
            )
        )
    )
    max_file_bytes: int = field(
        default_factory=lambda: int(os.getenv("JARVIS_MAX_FILE_BYTES", "1048576"))
    )
    max_retries: int = field(default_factory=lambda: int(os.getenv("JARVIS_MAX_RETRIES", "2")))
    web_timeout_seconds: int = field(
        default_factory=lambda: int(os.getenv("JARVIS_WEB_TIMEOUT_SECONDS", "8"))
    )
    allow_byok_header: bool = field(
        default_factory=lambda: os.getenv("JARVIS_ALLOW_BYOK_HEADER", "false").lower() in ("1", "true", "yes")
    )

    def has_openai_key(self) -> bool:
        return bool(self.openai_api_key and self.openai_api_key.strip())

    def has_gemini_key(self) -> bool:
        return bool(self.gemini_api_key and self.gemini_api_key.strip())

    def has_anthropic_key(self) -> bool:
        return bool(self.anthropic_api_key and self.anthropic_api_key.strip())

    def has_ollama_model(self) -> bool:
        return bool(self.ollama_model and self.ollama_model.strip())

    def active_provider_status(self, requested_provider: str | None = None) -> dict:
        target = (requested_provider or self.provider or "demo").lower()
        if target == "openai" and self.has_openai_key():
            return {"provider": "openai", "model": self.openai_model, "is_simulated": False, "ready": True, "fallback_from": None}
        if target == "gemini" and self.has_gemini_key():
            return {"provider": "gemini", "model": self.gemini_model, "is_simulated": False, "ready": True, "fallback_from": None}
        if target == "anthropic" and self.has_anthropic_key():
            return {"provider": "anthropic", "model": self.anthropic_model, "is_simulated": False, "ready": True, "fallback_from": None}
        if target == "ollama" and self.has_ollama_model():
            return {"provider": "ollama", "model": self.ollama_model, "is_simulated": False, "ready": True, "fallback_from": None}
        return {
            "provider": "demo",
            "model": "jarvis-demo-planner-v1",
            "is_simulated": True,
            "ready": True,
            "fallback_from": target if target != "demo" else None,
        }


settings = Settings()

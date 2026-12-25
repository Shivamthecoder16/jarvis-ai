"""Pydantic request and response schemas for JARVIS AI."""

from __future__ import annotations

from typing import Any, Literal

from pydantic import BaseModel, Field

RiskLevel = Literal["LOW", "MEDIUM", "HIGH"]


class ChatRequest(BaseModel):
    message: str = Field(..., min_length=1, max_length=8000)
    file_context: dict[str, Any] | None = None
    memory_context: str | None = Field(default=None, max_length=4000)
    provider: str | None = Field(default=None, max_length=40)
    model: str | None = Field(default=None, max_length=120)


class ApprovalDecisionRequest(BaseModel):
    decision: Literal["approve", "reject"]
    confirm_high_risk: bool = False
    note: str = Field(default="", max_length=500)


class MemoryCreateRequest(BaseModel):
    category: Literal["preference", "summary"]
    key: str = Field(..., min_length=1, max_length=160)
    value: str = Field(..., min_length=1, max_length=4000)
    source: str = Field(default="user", max_length=64)


class MemoryUpdateRequest(BaseModel):
    key: str | None = Field(default=None, min_length=1, max_length=160)
    value: str | None = Field(default=None, min_length=1, max_length=4000)


class NoteCreateRequest(BaseModel):
    title: str = Field(..., min_length=1, max_length=200)
    content: str = Field(..., min_length=1, max_length=20000)
    tags: list[str] = Field(default_factory=list)


class NoteUpdateRequest(BaseModel):
    title: str | None = Field(default=None, min_length=1, max_length=200)
    content: str | None = Field(default=None, min_length=1, max_length=20000)
    tags: list[str] | None = None


class TaskCreateRequest(BaseModel):
    title: str = Field(..., min_length=1, max_length=240)
    description: str = Field(default="", max_length=4000)
    priority: Literal["low", "medium", "high"] = "medium"
    due_date: str | None = None


class TaskUpdateRequest(BaseModel):
    title: str | None = Field(default=None, min_length=1, max_length=240)
    description: str | None = Field(default=None, max_length=4000)
    priority: Literal["low", "medium", "high"] | None = None
    due_date: str | None = None
    status: Literal["pending", "in_progress", "completed"] | None = None


class ToolToggleRequest(BaseModel):
    enabled: bool


class ToolTestRequest(BaseModel):
    args: dict[str, Any] = Field(default_factory=dict)
    confirm_high_risk: bool = False


class SettingsUpdateRequest(BaseModel):
    active_provider: Literal["demo", "openai", "gemini", "anthropic", "ollama"] | None = None
    voice_enabled: bool | None = None
    auto_speak: bool | None = None
    timezone: str | None = Field(default=None, min_length=1, max_length=64)

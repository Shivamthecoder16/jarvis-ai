"""Tool Registry: central catalog, JSON schema export, argument validation, risk classification, and dispatch."""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Callable

from app.database import Database


@dataclass
class ToolDefinition:
    name: str
    category: str
    description: str
    risk_level: str  # LOW | MEDIUM | HIGH
    parameters: dict[str, Any]
    handler: Callable[[dict[str, Any]], dict[str, Any]]
    requires_preview: bool = False
    is_destructive: bool = False
    tags: list[str] = field(default_factory=list)

    def to_public_dict(self, enabled: bool = True) -> dict[str, Any]:
        return {
            "name": self.name,
            "category": self.category,
            "description": self.description,
            "risk_level": self.risk_level,
            "parameters": self.parameters,
            "requires_preview": self.requires_preview or self.risk_level in ("MEDIUM", "HIGH"),
            "is_destructive": self.is_destructive or self.risk_level == "HIGH",
            "tags": self.tags,
            "enabled": enabled,
        }

    def to_json_schema(self) -> dict[str, Any]:
        properties: dict[str, Any] = {}
        required: list[str] = []
        for param_name, spec in self.parameters.items():
            p_type = spec.get("type", "string")
            prop: dict[str, Any] = {
                "type": p_type,
                "description": spec.get("description", f"Parameter '{param_name}'."),
            }
            if p_type == "array":
                prop["items"] = {"type": "string"}
            properties[param_name] = prop
            if spec.get("required"):
                required.append(param_name)
        schema: dict[str, Any] = {
            "type": "object",
            "properties": properties,
            "additionalProperties": False,
        }
        if required:
            schema["required"] = required
        return schema

    def to_openai_tool(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": f"[{self.risk_level} RISK] {self.description}",
                "parameters": self.to_json_schema(),
            },
        }

    def to_gemini_tool(self) -> dict[str, Any]:
        schema = self.to_json_schema()
        # Gemini OpenAPI subset expects uppercase types and no additionalProperties
        props: dict[str, Any] = {}
        for k, v in schema["properties"].items():
            item: dict[str, Any] = {
                "type": str(v["type"]).upper(),
                "description": v.get("description", ""),
            }
            if v["type"] == "array":
                item["items"] = {"type": "STRING"}
            props[k] = item
        out: dict[str, Any] = {
            "name": self.name,
            "description": f"[{self.risk_level} RISK] {self.description}",
            "parameters": {"type": "OBJECT", "properties": props},
        }
        if "required" in schema:
            out["parameters"]["required"] = schema["required"]
        return out

    def to_anthropic_tool(self) -> dict[str, Any]:
        return {
            "name": self.name,
            "description": f"[{self.risk_level} RISK] {self.description}",
            "input_schema": self.to_json_schema(),
        }


class ToolRegistry:
    def __init__(self, db: Database) -> None:
        self.db = db
        self._tools: dict[str, ToolDefinition] = {}

    def register(self, tool: ToolDefinition) -> None:
        self._tools[tool.name] = tool

    def get(self, name: str) -> ToolDefinition | None:
        return self._tools.get(name)

    def is_enabled(self, name: str) -> bool:
        return self.db.is_tool_enabled(name)

    def set_enabled(self, name: str, enabled: bool) -> bool:
        if name not in self._tools:
            return False
        self.db.set_tool_enabled(name, enabled)
        return True

    def list_tools(self) -> list[dict[str, Any]]:
        return [t.to_public_dict(enabled=self.is_enabled(t.name)) for t in self._tools.values()]

    def export_tools_for_provider(self, provider_name: str) -> list[dict[str, Any]]:
        enabled_tools = [t for t in self._tools.values() if self.is_enabled(t.name)]
        name = provider_name.lower()
        if name == "gemini":
            return [t.to_gemini_tool() for t in enabled_tools]
        if name == "anthropic":
            return [t.to_anthropic_tool() for t in enabled_tools]
        # OpenAI & Ollama share the OpenAI function-calling schema
        return [t.to_openai_tool() for t in enabled_tools]

    def validate_args(self, name: str, raw_args: Any) -> dict[str, Any]:
        tool = self._tools.get(name)
        if not tool:
            raise ValueError(f"Unknown tool: {name}")
        if raw_args is None:
            raw_args = {}
        if not isinstance(raw_args, dict):
            raise ValueError(f"Arguments for '{name}' must be a JSON object.")

        cleaned: dict[str, Any] = {}
        for param_name, spec in tool.parameters.items():
            if param_name not in raw_args or raw_args[param_name] is None:
                if spec.get("required"):
                    raise ValueError(f"Missing required argument '{param_name}' for tool '{name}'.")
                continue

            val = raw_args[param_name]
            expected = spec.get("type", "string")
            if expected == "string":
                if not isinstance(val, (str, int, float, bool)):
                    raise ValueError(f"Argument '{param_name}' for '{name}' must be a string.")
                cleaned[param_name] = str(val)
            elif expected == "integer":
                if isinstance(val, bool) or not isinstance(val, int):
                    try:
                        cleaned[param_name] = int(val)
                    except (TypeError, ValueError) as exc:
                        raise ValueError(f"Argument '{param_name}' for '{name}' must be an integer.") from exc
                else:
                    cleaned[param_name] = val
            elif expected == "number":
                if isinstance(val, bool) or not isinstance(val, (int, float)):
                    try:
                        cleaned[param_name] = float(val)
                    except (TypeError, ValueError) as exc:
                        raise ValueError(f"Argument '{param_name}' for '{name}' must be a number.") from exc
                else:
                    cleaned[param_name] = val
            elif expected == "boolean":
                if not isinstance(val, bool):
                    raise ValueError(f"Argument '{param_name}' for '{name}' must be a boolean.")
                cleaned[param_name] = val
            elif expected == "array":
                if not isinstance(val, list):
                    raise ValueError(f"Argument '{param_name}' for '{name}' must be an array.")
                cleaned[param_name] = [str(item) for item in val]
            else:
                cleaned[param_name] = val

        # Reject unexpected keys so LLMs cannot smuggle undeclared parameters
        unexpected = set(raw_args.keys()) - set(tool.parameters.keys())
        if unexpected:
            raise ValueError(
                f"Unexpected argument(s) for '{name}': {', '.join(sorted(unexpected))}."
            )
        return cleaned

    def execute(self, name: str, args: dict[str, Any]) -> dict[str, Any]:
        tool = self._tools.get(name)
        if not tool:
            raise ValueError(f"Unknown tool: {name}")
        if not self.is_enabled(name):
            raise RuntimeError(f"Tool '{name}' is currently disabled in Tool Management.")
        return tool.handler(args or {})

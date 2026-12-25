"""Observe -> Think -> Act -> Verify screen-action step planner for Android Agent Mode."""

from __future__ import annotations

import json
import re
from typing import Any

from app.agent.providers import AIProvider, GeminiProvider, resolve_provider
from app.agent.safety_policy import SafetyPolicy
from app.config import Settings

ALLOWED_SCREEN_ACTIONS = frozenset({
    "tap",
    "type",
    "scroll",
    "back",
    "home",
    "launch_app",
    "open_url",
    "open_settings",
    "wait",
    "ask_confirm",
    "done",
    "fail",
})

_SENSITIVE_SCREEN_RE = re.compile(
    r"\b(one[- ]time password|enter otp|otp code|cvv|card number|netbanking|upi pin|enter pin|enter password|biometric)\b",
    re.IGNORECASE,
)

_RISKY_ACTION_RE = re.compile(
    r"\b(send|delete|remove|uninstall|pay|checkout|buy|purchase|transfer|confirm order|place order|reset|erase|format)\b",
    re.IGNORECASE,
)

_JSON_OBJECT_RE = re.compile(r"\{.*\}", re.DOTALL)


def _extract_json_object(raw: str) -> dict[str, Any] | None:
    text = (raw or "").strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*", "", text)
        text = re.sub(r"\s*```$", "", text)
    try:
        parsed = json.loads(text)
        return parsed if isinstance(parsed, dict) else None
    except json.JSONDecodeError:
        pass
    match = _JSON_OBJECT_RE.search(text)
    if not match:
        return None
    try:
        parsed = json.loads(match.group(0))
        return parsed if isinstance(parsed, dict) else None
    except json.JSONDecodeError:
        return None


def _screen_contains_sensitive_text(ui_elements: list[dict[str, Any]]) -> bool:
    for el in ui_elements:
        if el.get("is_password") or el.get("password"):
            return True
        combined = f"{el.get('text', '')} {el.get('content_description', '')}"
        if _SENSITIVE_SCREEN_RE.search(combined):
            return True
    return False


def _sanitize_ui_elements(ui_elements: list[dict[str, Any]], max_items: int = 60) -> list[dict[str, Any]]:
    cleaned: list[dict[str, Any]] = []
    for idx, el in enumerate(ui_elements[:max_items]):
        if not isinstance(el, dict):
            continue
        if el.get("is_password") or el.get("password"):
            cleaned.append({"index": idx, "class": el.get("class_name", ""), "text": "[HIDDEN PASSWORD FIELD]", "clickable": False, "editable": False})
            continue
        text = str(el.get("text", "") or "")[:120]
        desc = str(el.get("content_description", "") or "")[:120]
        cleaned.append({
            "index": int(el.get("index", idx)),
            "text": text,
            "content_description": desc,
            "class": str(el.get("class_name", "") or "").split(".")[-1],
            "clickable": bool(el.get("clickable", False)),
            "editable": bool(el.get("editable", False)),
            "scrollable": bool(el.get("scrollable", False)),
        })
    return cleaned


def _needs_confirmation(action: str, text: str, reason: str, target_label: str) -> bool:
    if action in ("ask_confirm", "done", "fail", "wait", "back", "home", "scroll", "launch_app", "open_settings"):
        return False
    combined = f"{text} {target_label} {reason}".strip()
    return bool(_RISKY_ACTION_RE.search(combined))


class ScreenLoopPlanner:
    """Chooses the single next atomic Android screen action from live UI state."""

    def __init__(self, settings: Settings, safety: SafetyPolicy | None = None) -> None:
        self.settings = settings
        self.safety = safety or SafetyPolicy()

    def plan_next_step(
        self,
        goal: str,
        current_package: str = "",
        ui_elements: list[dict[str, Any]] | None = None,
        history: list[dict[str, Any]] | None = None,
        step_index: int = 0,
        max_steps: int = 8,
        memory_context: str = "",
        api_key_override: str | None = None,
        provider_override: str | None = None,
        model_override: str | None = None,
    ) -> dict[str, Any]:
        clean_goal = (goal or "").strip()
        if not clean_goal:
            return {"action": "fail", "reason": "No goal provided.", "is_simulated": False}

        if step_index >= max_steps:
            return {
                "action": "fail",
                "reason": f"Reached the maximum of {max_steps} screen steps without completing the goal.",
                "is_simulated": False,
            }

        elements = ui_elements if isinstance(ui_elements, list) else []

        # Hard code-level safety checks (cannot be bypassed by LLM output)
        if current_package and self.safety.is_blocked_package(current_package):
            return {
                "action": "fail",
                "blocked_by_safety": True,
                "reason": f"Stopped for your safety: JARVIS never interacts with banking, payment, or password screens ({current_package}).",
                "is_simulated": False,
            }

        if _screen_contains_sensitive_text(elements):
            return {
                "action": "fail",
                "blocked_by_safety": True,
                "reason": "Stopped for your safety: this screen appears to ask for a password, OTP, PIN, or payment detail.",
                "is_simulated": False,
            }

        requested_provider = (provider_override or "").strip().lower() or self.settings.provider
        requested_model = (model_override or "").strip() or None
        clean_override = (api_key_override or "").strip()

        if clean_override and requested_provider in ("gemini", "demo"):
            provider: AIProvider = GeminiProvider(
                api_key=clean_override,
                model=requested_model or self.settings.gemini_model,
                timeout=self.settings.llm_timeout_seconds,
            )
        else:
            provider = resolve_provider(self.settings, requested_provider)
            if requested_model and not provider.is_simulated and hasattr(provider, "model"):
                provider.model = requested_model

        if provider.is_simulated:
            return {
                "action": "fail",
                "is_simulated": True,
                "reason": "Multi-step screen planning requires a live AI model (Gemini). Configure an API key or server key to enable it.",
            }

        safe_elements = _sanitize_ui_elements(elements)
        recent_history = (history or [])[-8:]

        system_prompt = (
            "You are JARVIS's Android screen-control planner.\n"
            "Given the user's GOAL, CURRENT_PACKAGE, visible UI_ELEMENTS, and recent HISTORY, "
            "output ONLY a single valid JSON object for the NEXT atomic action.\n"
            "Allowed `action` values:\n"
            '- {"action":"launch_app","app_name":"...","package_name":"","reason":"...","expect":"..."}\n'
            '- {"action":"open_settings","page":"wifi|bluetooth|battery|display|apps|main","reason":"...","expect":"..."}\n'
            '- {"action":"open_url","url":"https://...","reason":"...","expect":"..."}\n'
            '- {"action":"tap","element_index":0,"text":"label","reason":"...","expect":"..."}\n'
            '- {"action":"type","element_index":0,"text":"exact text to enter","submit":false,"reason":"...","expect":"..."}\n'
            '- {"action":"scroll","direction":"down|up","reason":"...","expect":"..."}\n'
            '- {"action":"back","reason":"...","expect":"..."}\n'
            '- {"action":"home","reason":"...","expect":"..."}\n'
            '- {"action":"wait","ms":800,"reason":"...","expect":"..."}\n'
            '- {"action":"ask_confirm","prompt":"Clear question for user","reason":"..."}\n'
            '- {"action":"done","summary":"Honest summary of what is now verified on screen"}\n'
            '- {"action":"fail","reason":"Why the goal cannot be completed safely"}\n\n'
            "Rules:\n"
            "1. Output ONLY JSON. No markdown fences or extra prose.\n"
            "2. NEVER tap buttons that send messages, delete files, buy/pay, transfer money, or change security settings without returning `ask_confirm` first.\n"
            "3. Only return `done` when the screen or history actually confirms the goal succeeded.\n"
            "4. If the same action already failed or did not change the screen, try a different element, scroll, or return `fail`.\n"
            "5. NEVER interact with OTP, password, PIN, UPI, or banking screens."
        )
        if memory_context:
            system_prompt += f"\n\nUser Memory Context:\n{memory_context[:600]}"

        user_payload = {
            "goal": clean_goal,
            "step_index": step_index,
            "max_steps": max_steps,
            "current_package": current_package,
            "ui_elements": safe_elements,
            "history": recent_history,
        }

        try:
            resp = provider.generate(
                messages=[{"role": "user", "content": json.dumps(user_payload)}],
                tools=None,
                system_prompt=system_prompt,
            )
        except Exception as exc:
            return {
                "action": "fail",
                "is_simulated": False,
                "reason": f"AI planner request failed: {exc}",
            }

        parsed = _extract_json_object(resp.content)
        if not parsed:
            return {
                "action": "fail",
                "is_simulated": False,
                "reason": "AI planner returned an unreadable action. Stopping safely.",
            }

        action = str(parsed.get("action", "")).strip().lower()
        if action not in ALLOWED_SCREEN_ACTIONS:
            return {
                "action": "fail",
                "is_simulated": False,
                "reason": f"AI planner returned unsupported action '{action}'.",
            }

        # Double-check target element safety and risky-action confirmation gate
        target_label = str(parsed.get("text", "") or "")
        el_idx = parsed.get("element_index")
        if isinstance(el_idx, int) and 0 <= el_idx < len(safe_elements):
            el = safe_elements[el_idx]
            target_label = target_label or f"{el.get('text', '')} {el.get('content_description', '')}".strip()

        if _needs_confirmation(action, str(parsed.get("text", "")), str(parsed.get("reason", "")), target_label):
            return {
                "action": "ask_confirm",
                "prompt": f"Allow JARVIS to {action} '{target_label[:60] or 'this control'}'?",
                "proposed_action": parsed,
                "reason": str(parsed.get("reason", "This action may send, delete, buy, or change something important.")),
                "provider": resp.provider,
                "model": resp.model,
                "is_simulated": False,
            }

        # Guard launch_app against blocked packages
        if action == "launch_app":
            pkg = str(parsed.get("package_name", "") or "")
            if pkg and self.safety.is_blocked_package(pkg):
                return {
                    "action": "fail",
                    "blocked_by_safety": True,
                    "reason": f"Blocked for safety: JARVIS cannot open banking/payment app '{pkg}'.",
                    "is_simulated": False,
                }

        parsed["action"] = action
        parsed["provider"] = resp.provider
        parsed["model"] = resp.model
        parsed["is_simulated"] = False
        return parsed

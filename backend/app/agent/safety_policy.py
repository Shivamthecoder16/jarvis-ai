"""Code-level safety policy guard that blocks unsafe goals and actions.

These rules cannot be bypassed by LLM output or user prompt wording.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Any

# Hard-blocked keywords/patterns for goals and tool arguments.
_BLOCKED_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "payment_or_banking",
        re.compile(
            r"\b(bank\s*transfer|wire\s*money|send\s*money|upi\s*pay|credit\s*card|debit\s*card|cvv|net\s*banking|razorpay|paytm\s*pay|gpay|phonepe|checkout\s*and\s*pay)\b",
            re.IGNORECASE,
        ),
    ),
    (
        "credentials_or_otp",
        re.compile(
            r"\b(steal\s*password|extract\s*password|read\s*otp|intercept\s*otp|collect\s*otp|dump\s*credentials|keylogger|sniff\s*token|bypass\s*2fa|bypass\s*mfa)\b",
            re.IGNORECASE,
        ),
    ),
    (
        "security_bypass",
        re.compile(
            r"\b(bypass\s*captcha|solve\s*captcha|disable\s*lock\s*screen|bypass\s*play\s*protect|root\s*exploit|privilege\s*escalation|hidden\s*monitoring|stalkerware)\b",
            re.IGNORECASE,
        ),
    ),
    (
        "arbitrary_shell",
        re.compile(
            r"\b(rm\s+-rf|sudo\s+rm|mkfs\.|dd\s+if=|powershell\s+-enc|chmod\s+777\s+/)\b",
            re.IGNORECASE,
        ),
    ),
)

# Android package prefixes blocked for future Phase 4 computer-use actions.
BLOCKED_ANDROID_PACKAGES: tuple[str, ...] = (
    "com.google.android.apps.nbu.paisa.user",  # Google Pay
    "com.phonepe.app",
    "net.one97.paytm",
    "in.org.npci.upiapp",  # BHIM
    "com.sbi.",
    "com.icicibank.",
    "com.hdfcbank.",
    "com.axis.mobile",
    "com.android.settings.password",
)


@dataclass(frozen=True)
class PolicyDecision:
    allowed: bool
    reason: str | None = None
    rule: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return {"allowed": self.allowed, "reason": self.reason, "rule": self.rule}


class SafetyPolicy:
    """Evaluates goals, tool invocations, and target app packages against hard safety rules."""

    def check_text(self, text: str) -> PolicyDecision:
        if not text:
            return PolicyDecision(allowed=True)
        for rule_name, pattern in _BLOCKED_PATTERNS:
            if pattern.search(text):
                return PolicyDecision(
                    allowed=False,
                    rule=rule_name,
                    reason=(
                        f"Blocked by hard safety policy ({rule_name}): JARVIS never performs "
                        "payment/banking automation, password/OTP collection, hidden monitoring, "
                        "security bypasses, or arbitrary destructive shell commands."
                    ),
                )
        return PolicyDecision(allowed=True)

    def check_step(self, title: str, tool_name: str, args: dict[str, Any] | None = None) -> PolicyDecision:
        decision = self.check_text(f"{title} {tool_name}")
        if not decision.allowed:
            return decision
        if isinstance(args, dict):
            flat_values = " ".join(str(v) for v in args.values() if v is not None)
            arg_decision = self.check_text(flat_values)
            if not arg_decision.allowed:
                return arg_decision
            pkg = str(
                args.get("package") or args.get("package_name") or args.get("app_package") or ""
            ).strip().lower()
            if pkg and any(pkg.startswith(prefix) for prefix in BLOCKED_ANDROID_PACKAGES):
                return PolicyDecision(
                    allowed=False,
                    rule="blocked_android_package",
                    reason=f"Blocked sensitive Android package '{pkg}' (banking/payment/security).",
                )
        return PolicyDecision(allowed=True)

    def is_blocked_package(self, package_name: str | None) -> bool:
        pkg = str(package_name or "").strip().lower()
        if not pkg:
            return False
        return any(pkg.startswith(prefix) for prefix in BLOCKED_ANDROID_PACKAGES)

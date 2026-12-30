"""Free Brevo HTTP API email sender for 6-digit OTP verification.

Uses Python stdlib urllib only (no extra dependencies, no SMTP ports required).
Requires Render/env vars:
  - BREVO_API_KEY
  - BREVO_SENDER_EMAIL (must be a verified sender in Brevo)
Optional:
  - BREVO_SENDER_NAME (defaults to "JARVIS AI")
"""

from __future__ import annotations

import json
import logging
import os
import urllib.error
import urllib.request

logger = logging.getLogger(__name__)

BREVO_EMAIL_ENDPOINT = "https://api.brevo.com/v3/smtp/email"


def is_brevo_configured() -> bool:
    return bool(
        (os.getenv("BREVO_API_KEY") or "").strip()
        and (os.getenv("BREVO_SENDER_EMAIL") or "").strip()
    )


def send_otp_email(to_email: str, code: str, purpose: str = "login") -> tuple[bool, str | None]:
    """Send a 6-digit OTP email through Brevo's transactional REST API.

    Returns (True, None) on success, or (False, error_message) on failure.
    Never logs or includes the API key or OTP code in error messages.
    """
    api_key = (os.getenv("BREVO_API_KEY") or "").strip()
    sender_email = (os.getenv("BREVO_SENDER_EMAIL") or "").strip()
    sender_name = (os.getenv("BREVO_SENDER_NAME") or "JARVIS AI").strip()

    if not api_key or not sender_email:
        return False, "Email OTP service is not configured (set BREVO_API_KEY and BREVO_SENDER_EMAIL)."

    action_label = "verify your new account" if purpose == "signup" else "sign in to your account"
    subject = f"{code} is your JARVIS AI verification code"
    text_body = (
        f"Your JARVIS AI verification code is: {code}\n\n"
        f"Use this code to {action_label}. It expires in 10 minutes.\n\n"
        f"If you did not request this code, you can safely ignore this email."
    )
    html_body = (
        "<div style=\"font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;"
        "background:#0B0F1A;color:#F3F4F6;padding:32px;border-radius:16px;max-width:440px;margin:auto;\">"
        "<h2 style=\"margin:0 0 8px;color:#FFFFFF;font-size:20px;\">JARVIS AI</h2>"
        f"<p style=\"margin:0 0 20px;color:#9CA3AF;font-size:14px;\">Use this 6-digit code to {action_label}:</p>"
        "<div style=\"background:#151C2E;border:1px solid rgba(56,189,248,0.35);border-radius:12px;"
        "padding:18px;text-align:center;font-size:32px;font-weight:700;letter-spacing:8px;color:#38BDF8;\">"
        f"{code}</div>"
        "<p style=\"margin:18px 0 0;color:#6B7280;font-size:12px;\">"
        "This code expires in 10 minutes. If you didn't request it, ignore this email.</p>"
        "</div>"
    )

    payload = {
        "sender": {"name": sender_name, "email": sender_email},
        "to": [{"email": to_email}],
        "subject": subject,
        "textContent": text_body,
        "htmlContent": html_body,
    }
    req = urllib.request.Request(
        BREVO_EMAIL_ENDPOINT,
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "api-key": api_key,
            "Content-Type": "application/json",
            "Accept": "application/json",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            if 200 <= resp.status < 300:
                return True, None
            return False, f"Brevo returned HTTP {resp.status}."
    except urllib.error.HTTPError as exc:
        detail = ""
        try:
            err_json = json.loads(exc.read().decode("utf-8", errors="replace"))
            if isinstance(err_json, dict) and err_json.get("message"):
                detail = str(err_json["message"])[:160]
        except Exception:
            pass
        msg = f"Brevo HTTP {exc.code}: {detail}" if detail else f"Brevo HTTP {exc.code}"
        logger.warning("Brevo OTP send failed: %s", msg)
        return False, msg
    except Exception as exc:
        msg = f"Email send error: {type(exc).__name__}"
        logger.warning("Brevo OTP send failed: %s", msg)
        return False, msg

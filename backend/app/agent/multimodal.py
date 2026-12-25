"""Phase 3B: Multimodal Vision & Image Generation Architecture.

Never activates external AI services automatically and never fabricates image analysis
or generated images when no provider is configured.
"""

from __future__ import annotations

import base64
import hashlib
from abc import ABC, abstractmethod
from typing import Any

_ALLOWED_MIME = frozenset({"image/png", "image/jpeg", "image/webp"})
_MAX_IMAGE_BYTES = 5 * 1024 * 1024  # 5 MiB


def validate_image_payload(image_base64: str, mime_type: str = "image/png") -> dict[str, Any]:
    mime = (mime_type or "").strip().lower()
    if mime not in _ALLOWED_MIME:
        raise ValueError(f"Unsupported image MIME type '{mime}'. Allowed: {', '.join(sorted(_ALLOWED_MIME))}.")
    raw_b64 = (image_base64 or "").strip()
    if "," in raw_b64 and raw_b64.startswith("data:"):
        raw_b64 = raw_b64.split(",", 1)[1]
    if not raw_b64:
        raise ValueError("Empty image payload.")
    try:
        data = base64.b64decode(raw_b64, validate=True)
    except Exception as exc:
        raise ValueError("Invalid base64 image data.") from exc
    if len(data) > _MAX_IMAGE_BYTES:
        raise ValueError(f"Image exceeds max allowed size ({_MAX_IMAGE_BYTES} bytes).")
    return {
        "mime_type": mime,
        "size_bytes": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
    }


def analyze_image_metadata_or_unavailable(
    image_base64: str,
    mime_type: str,
    prompt: str,
    provider_configured: bool = False,
) -> dict[str, Any]:
    meta = validate_image_payload(image_base64, mime_type)
    if not provider_configured:
        return {
            "ok": False,
            "status": "provider_not_configured",
            "is_simulated": False,
            "prompt": (prompt or "")[:300],
            "image": meta,
            "message": (
                "No multimodal vision provider is configured or active. "
                "Image was validated locally without sending it to any external service."
            ),
        }
    return {
        "ok": True,
        "status": "ready_for_provider",
        "is_simulated": False,
        "prompt": (prompt or "")[:300],
        "image": meta,
    }


def analyze_image_with_gemini(
    image_base64: str,
    mime_type: str,
    prompt: str,
    api_key: str,
    model: str = "gemini-2.5-flash",
    timeout: float = 30.0,
) -> dict[str, Any]:
    """Send a validated base64 image to Gemini Vision and return the real response."""
    import json
    import urllib.error
    import urllib.request

    meta = validate_image_payload(image_base64, mime_type)
    clean_key = (api_key or "").strip()
    if not clean_key:
        return analyze_image_metadata_or_unavailable(
            image_base64=image_base64,
            mime_type=mime_type,
            prompt=prompt,
            provider_configured=False,
        )

    b64 = image_base64.strip()
    if b64.startswith("data:") and "," in b64:
        b64 = b64.split(",", 1)[1]

    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
    payload = {
        "contents": [{
            "role": "user",
            "parts": [
                {"text": (prompt or "Describe this image clearly and concisely.").strip()[:1000]},
                {"inline_data": {"mime_type": meta["mime_type"], "data": b64}},
            ],
        }]
    }
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json", "x-goog-api-key": clean_key},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        cands = data.get("candidates") or []
        parts = ((cands[0].get("content") or {}).get("parts") or []) if cands else []
        text = "\n".join(str(p.get("text", "")) for p in parts if isinstance(p, dict) and p.get("text")).strip()
        if not text:
            return {
                "ok": False,
                "status": "empty_response",
                "is_simulated": False,
                "image": meta,
                "message": "Gemini Vision returned an empty response.",
            }
        return {
            "ok": True,
            "status": "completed",
            "is_simulated": False,
            "provider": "gemini",
            "model": model,
            "image": meta,
            "message": text,
        }
    except urllib.error.HTTPError as exc:
        detail = exc.reason
        try:
            body = json.loads(exc.read().decode("utf-8", errors="replace"))
            if isinstance(body, dict) and isinstance(body.get("error"), dict):
                detail = body["error"].get("message") or detail
        except Exception:
            pass
        return {
            "ok": False,
            "status": "provider_error",
            "is_simulated": False,
            "image": meta,
            "message": f"Vision request failed (HTTP {exc.code}): {detail}",
        }
    except Exception as exc:
        return {
            "ok": False,
            "status": "provider_error",
            "is_simulated": False,
            "image": meta,
            "message": f"Vision request failed: {exc}",
        }


class ImageGenerationProvider(ABC):
    @abstractmethod
    def generate(self, prompt: str, size: str = "1024x1024") -> dict[str, Any]:
        ...


class UnconfiguredImageGenerator(ImageGenerationProvider):
    def generate(self, prompt: str, size: str = "1024x1024") -> dict[str, Any]:
        return {
            "ok": False,
            "status": "provider_not_configured",
            "is_simulated": False,
            "prompt": (prompt or "")[:300],
            "size": size,
            "message": (
                "No image-generation provider is configured. "
                "External image generation is disabled by default."
            ),
        }

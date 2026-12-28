"""Phase 4: Provider-independent Image & Video Generation adapters and job tracker.

Never simulates generated media. When no provider API key is configured, honestly returns
status='provider_not_configured'.
"""

from __future__ import annotations

import os
import uuid
from dataclasses import dataclass, field
from typing import Any

from app.database import utc_now_iso

ALLOWED_ASPECT_RATIOS = ("1:1", "16:9", "9:16", "4:3", "3:4")
ALLOWED_VIDEO_DURATIONS = (4, 6, 8)


@dataclass
class VideoGenerationJob:
    id: str
    prompt: str
    aspect_ratio: str
    duration_seconds: int
    status: str  # provider_not_configured | queued | completed | failed
    provider: str
    message: str
    video_url: str | None = None
    created_at: str = field(default_factory=utc_now_iso)

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "prompt": self.prompt,
            "aspect_ratio": self.aspect_ratio,
            "duration_seconds": self.duration_seconds,
            "status": self.status,
            "provider": self.provider,
            "message": self.message,
            "video_url": self.video_url,
            "is_simulated": False,
            "created_at": self.created_at,
        }


class MediaGenerationService:
    """Tracks real image/video generation requests with honest availability checks."""

    def __init__(self) -> None:
        self._video_jobs: dict[str, VideoGenerationJob] = {}

    def capabilities(self) -> dict[str, Any]:
        has_openai = bool((os.getenv("OPENAI_API_KEY") or "").strip())
        has_gemini = bool((os.getenv("GEMINI_API_KEY") or "").strip())
        return {
            "image_generation": {
                "available": has_openai or has_gemini,
                "providers": {
                    "openai": has_openai,
                    "gemini": has_gemini,
                },
                "aspect_ratios": list(ALLOWED_ASPECT_RATIOS),
            },
            "video_generation": {
                "available": False,
                "providers": {"veo": False, "sora": False},
                "aspect_ratios": ["16:9", "9:16", "1:1"],
                "durations_seconds": list(ALLOWED_VIDEO_DURATIONS),
                "note": "No video generation provider is currently connected.",
            },
        }

    def generate_image(
        self,
        prompt: str,
        aspect_ratio: str = "1:1",
        quality: str = "standard",
        gemini_api_key: str = "",
        timeout: float = 45.0,
    ) -> dict[str, Any]:
        import json
        import urllib.error
        import urllib.request

        clean_prompt = (prompt or "").strip()
        if not clean_prompt:
            raise ValueError("Image prompt cannot be empty.")
        ratio = aspect_ratio if aspect_ratio in ALLOWED_ASPECT_RATIOS else "1:1"
        active_key = (gemini_api_key or "").strip() or (os.getenv("GEMINI_API_KEY") or "").strip()
        if not active_key:
            return {
                "ok": False,
                "status": "provider_not_configured",
                "is_simulated": False,
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "quality": quality,
                "message": (
                    "Image generation requires a Gemini API key. Add one in API Keys "
                    "or configure GEMINI_API_KEY on the server."
                ),
            }

        model = (os.getenv("GEMINI_IMAGE_MODEL") or "gemini-2.5-flash-image").strip()
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
        payload: dict[str, Any] = {
            "contents": [{
                "role": "user",
                "parts": [{"text": clean_prompt[:1000]}],
            }],
            "generationConfig": {
                "responseModalities": ["IMAGE", "TEXT"],
                "imageConfig": {"aspectRatio": ratio},
            },
        }
        req = urllib.request.Request(
            url,
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json", "x-goog-api-key": active_key},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                data = json.loads(resp.read().decode("utf-8"))
            cands = data.get("candidates") or []
            parts = ((cands[0].get("content") or {}).get("parts") or []) if cands else []
            image_b64 = ""
            mime_type = "image/png"
            texts: list[str] = []
            for part in parts:
                if not isinstance(part, dict):
                    continue
                if part.get("text"):
                    texts.append(str(part["text"]))
                inline = part.get("inlineData") or part.get("inline_data")
                if isinstance(inline, dict) and inline.get("data") and not image_b64:
                    image_b64 = str(inline["data"])
                    mime_type = str(inline.get("mimeType") or inline.get("mime_type") or "image/png")

            if not image_b64:
                fallback_text = "\n".join(texts).strip()
                return {
                    "ok": False,
                    "status": "empty_image",
                    "is_simulated": False,
                    "provider": "gemini",
                    "model": model,
                    "prompt": clean_prompt[:300],
                    "aspect_ratio": ratio,
                    "message": fallback_text or "Gemini returned no image for this prompt. Try a different description.",
                }

            caption = "\n".join(texts).strip()
            return {
                "ok": True,
                "status": "completed",
                "is_simulated": False,
                "provider": "gemini",
                "model": model,
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "mime_type": mime_type,
                "image_base64": image_b64,
                "caption": caption,
                "message": caption or f"Generated image for: {clean_prompt[:120]}",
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
                "provider": "gemini",
                "model": model,
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "message": f"Image generation failed (HTTP {exc.code}): {detail}",
            }
        except Exception as exc:
            return {
                "ok": False,
                "status": "provider_error",
                "is_simulated": False,
                "provider": "gemini",
                "model": model,
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "message": f"Image generation failed: {exc}",
            }

    def create_video_job(
        self,
        prompt: str,
        aspect_ratio: str = "16:9",
        duration_seconds: int = 4,
    ) -> dict[str, Any]:
        clean_prompt = (prompt or "").strip()
        if not clean_prompt:
            raise ValueError("Video prompt cannot be empty.")
        ratio = aspect_ratio if aspect_ratio in ("16:9", "9:16", "1:1") else "16:9"
        dur = duration_seconds if duration_seconds in ALLOWED_VIDEO_DURATIONS else 4
        job = VideoGenerationJob(
            id=f"vid_{uuid.uuid4().hex[:10]}",
            prompt=clean_prompt[:300],
            aspect_ratio=ratio,
            duration_seconds=dur,
            status="provider_not_configured",
            provider="none",
            message=(
                "Video generation is unavailable because no supported video provider "
                "(e.g., Veo or Sora) is configured. No video was simulated."
            ),
        )
        self._video_jobs[job.id] = job
        return job.to_dict()

    def get_video_job(self, job_id: str) -> dict[str, Any] | None:
        job = self._video_jobs.get(job_id)
        return job.to_dict() if job else None

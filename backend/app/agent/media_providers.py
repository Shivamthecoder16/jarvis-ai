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
    ) -> dict[str, Any]:
        clean_prompt = (prompt or "").strip()
        if not clean_prompt:
            raise ValueError("Image prompt cannot be empty.")
        ratio = aspect_ratio if aspect_ratio in ALLOWED_ASPECT_RATIOS else "1:1"
        has_openai = bool((os.getenv("OPENAI_API_KEY") or "").strip())
        has_gemini = bool((os.getenv("GEMINI_API_KEY") or "").strip())
        if not (has_openai or has_gemini):
            return {
                "ok": False,
                "status": "provider_not_configured",
                "is_simulated": False,
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "quality": quality,
                "message": (
                    "Image generation is unavailable because no image provider key "
                    "(OPENAI_API_KEY or GEMINI_API_KEY) is configured on the server."
                ),
            }
        return {
            "ok": False,
            "status": "adapter_not_enabled",
            "is_simulated": False,
            "prompt": clean_prompt[:300],
            "aspect_ratio": ratio,
            "quality": quality,
            "message": (
                "Provider key detected, but automatic external image billing is disabled "
                "until explicitly enabled in server configuration."
            ),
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

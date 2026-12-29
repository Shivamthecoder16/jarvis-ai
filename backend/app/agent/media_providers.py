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
        has_cf = bool(
            (os.getenv("CLOUDFLARE_ACCOUNT_ID") or "").strip()
            and (os.getenv("CLOUDFLARE_API_TOKEN") or "").strip()
        )
        return {
            "image_generation": {
                "available": True,
                "providers": {
                    "cloudflare": has_cf,
                    "pollinations": True,
                    "gemini": has_gemini,
                    "openai": has_openai,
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

    def _build_multipart(
        self,
        fields: list[tuple[str, str]],
        files: list[tuple[str, str, str, bytes]] | None = None,
    ) -> tuple[bytes, str]:
        boundary = f"----JarvisBoundary{uuid.uuid4().hex}"
        chunks: list[bytes] = []
        for name, value in fields:
            chunks.append(f"--{boundary}\r\n".encode("utf-8"))
            chunks.append(f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode("utf-8"))
            chunks.append(f"{value}\r\n".encode("utf-8"))
        for name, filename, mime, data in (files or []):
            chunks.append(f"--{boundary}\r\n".encode("utf-8"))
            chunks.append(
                f'Content-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                f"Content-Type: {mime}\r\n\r\n".encode("utf-8")
            )
            chunks.append(data)
            chunks.append(b"\r\n")
        chunks.append(f"--{boundary}--\r\n".encode("utf-8"))
        return b"".join(chunks), f"multipart/form-data; boundary={boundary}"

    def _generate_with_cloudflare(
        self,
        clean_prompt: str,
        ratio: str,
        timeout: float = 45.0,
        input_image_base64: str = "",
        input_image_mime: str = "image/png",
    ) -> tuple[dict[str, Any] | None, str | None]:
        """Call Cloudflare Workers AI FLUX.2 [klein] 4B (free tier, no credit card).
        Supports optional image-to-image editing via input_image_0.
        Returns (result_dict, None) on success, or (None, error_reason) on missing credentials or errors.
        """
        import base64
        import json
        import logging
        import urllib.error
        import urllib.request

        logger = logging.getLogger(__name__)
        account_id = (os.getenv("CLOUDFLARE_ACCOUNT_ID") or "").strip()
        api_token = (os.getenv("CLOUDFLARE_API_TOKEN") or "").strip()
        if not account_id or not api_token:
            missing = []
            if not account_id:
                missing.append("CLOUDFLARE_ACCOUNT_ID")
            if not api_token:
                missing.append("CLOUDFLARE_API_TOKEN")
            return None, f"not configured (missing {', '.join(missing)})"

        dims = {
            "1:1": (1024, 1024),
            "16:9": (1280, 720),
            "9:16": (720, 1280),
            "4:3": (1024, 768),
            "3:4": (768, 1024),
        }
        w, h = dims.get(ratio, (1024, 1024))
        model = (os.getenv("CLOUDFLARE_IMAGE_MODEL") or "@cf/black-forest-labs/flux-2-klein-4b").strip()
        url = f"https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/run/{model}"

        files: list[tuple[str, str, str, bytes]] = []
        raw_ref = (input_image_base64 or "").strip()
        if raw_ref:
            if raw_ref.startswith("data:") and "," in raw_ref:
                raw_ref = raw_ref.split(",", 1)[1]
            try:
                ref_bytes = base64.b64decode(raw_ref)
                if 0 < len(ref_bytes) <= 4 * 1024 * 1024:
                    ext = "jpg" if "jpeg" in (input_image_mime or "").lower() else "png"
                    files.append(("input_image_0", f"reference.{ext}", input_image_mime or "image/png", ref_bytes))
            except Exception:
                pass

        body, content_type = self._build_multipart(
            [
                ("prompt", clean_prompt[:1000]),
                ("width", str(w)),
                ("height", str(h)),
            ],
            files=files,
        )
        req = urllib.request.Request(
            url,
            data=body,
            headers={
                "Authorization": f"Bearer {api_token}",
                "Content-Type": content_type,
                "User-Agent": "JARVIS-AI/1.0 (+https://github.com/Shivamthecoder16/jarvis-ai)",
            },
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                resp_ctype = (resp.headers.get("Content-Type") or "").split(";", 1)[0].strip().lower()
                raw = resp.read()

            if resp_ctype.startswith("image/") and len(raw) >= 1024:
                return (
                    {
                        "ok": True,
                        "status": "completed",
                        "is_simulated": False,
                        "provider": "cloudflare",
                        "model": "flux-2-klein-4b",
                        "prompt": clean_prompt[:300],
                        "aspect_ratio": ratio,
                        "mime_type": resp_ctype,
                        "image_base64": base64.b64encode(raw).decode("ascii"),
                        "caption": "",
                        "message": f"Generated image for: {clean_prompt[:120]}",
                    },
                    None,
                )

            # Some Workers AI models wrap base64 image inside JSON: {"result": {"image": "..."}}
            parsed = json.loads(raw.decode("utf-8", errors="replace"))
            img_b64 = ((parsed.get("result") or {}).get("image") or "") if isinstance(parsed, dict) else ""
            if img_b64:
                mime = "image/png" if img_b64.startswith("iVBOR") else "image/jpeg"
                return (
                    {
                        "ok": True,
                        "status": "completed",
                        "is_simulated": False,
                        "provider": "cloudflare",
                        "model": "flux-2-klein-4b",
                        "prompt": clean_prompt[:300],
                        "aspect_ratio": ratio,
                        "mime_type": mime,
                        "image_base64": img_b64,
                        "caption": "",
                        "message": f"Generated image for: {clean_prompt[:120]}",
                    },
                    None,
                )
            errs = parsed.get("errors") if isinstance(parsed, dict) else None
            err_msg = str(errs[0].get("message", errs[0]))[:180] if isinstance(errs, list) and errs and isinstance(errs[0], dict) else f"unexpected content-type '{resp_ctype}'"
            reason = f"Cloudflare returned no image ({err_msg})"
            logger.warning("Cloudflare image gen failed: %s", reason)
            return None, reason
        except urllib.error.HTTPError as exc:
            detail = ""
            try:
                raw_err = exc.read().decode("utf-8", errors="replace")
                parsed_err = json.loads(raw_err)
                errs = parsed_err.get("errors") if isinstance(parsed_err, dict) else None
                if isinstance(errs, list) and errs and isinstance(errs[0], dict):
                    detail = str(errs[0].get("message", "")).strip()[:180]
                elif isinstance(parsed_err, dict) and parsed_err.get("message"):
                    detail = str(parsed_err.get("message")).strip()[:180]
            except Exception:
                pass
            reason = f"HTTP {exc.code}: {detail}" if detail else f"HTTP {exc.code}"
            logger.warning("Cloudflare image gen HTTP error: %s", reason)
            return None, reason
        except Exception as exc:
            reason = f"{type(exc).__name__}: {str(exc)[:160]}"
            logger.warning("Cloudflare image gen error: %s", reason)
            return None, reason

    def _generate_with_pollinations(
        self,
        clean_prompt: str,
        ratio: str,
        timeout: float = 45.0,
    ) -> dict[str, Any]:
        import base64
        import random
        import urllib.error
        import urllib.parse
        import urllib.request

        dims = {
            "1:1": (1024, 1024),
            "16:9": (1280, 720),
            "9:16": (720, 1280),
            "4:3": (1024, 768),
            "3:4": (768, 1024),
        }
        w, h = dims.get(ratio, (1024, 1024))
        seed = random.randint(1, 2_147_483_647)
        encoded = urllib.parse.quote(clean_prompt[:500], safe="")
        url = f"https://image.pollinations.ai/prompt/{encoded}?width={w}&height={h}&nologo=true&seed={seed}"
        req = urllib.request.Request(
            url,
            headers={
                "User-Agent": "JARVIS-AI/1.0 (+https://github.com/Shivamthecoder16/jarvis-ai)",
                "Accept": "image/*",
            },
            method="GET",
        )
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                ctype = (resp.headers.get("Content-Type") or "image/jpeg").split(";", 1)[0].strip().lower()
                raw = resp.read()
            if not ctype.startswith("image/") or len(raw) < 1024:
                return {
                    "ok": False,
                    "status": "provider_error",
                    "is_simulated": False,
                    "provider": "pollinations",
                    "model": "flux",
                    "prompt": clean_prompt[:300],
                    "aspect_ratio": ratio,
                    "message": "Free image service did not return a valid image. Please try again in a moment.",
                }
            return {
                "ok": True,
                "status": "completed",
                "is_simulated": False,
                "provider": "pollinations",
                "model": "pollinations-flux",
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "mime_type": ctype,
                "image_base64": base64.b64encode(raw).decode("ascii"),
                "caption": "",
                "message": f"Generated image for: {clean_prompt[:120]}",
            }
        except urllib.error.HTTPError as exc:
            return {
                "ok": False,
                "status": "provider_error",
                "is_simulated": False,
                "provider": "pollinations",
                "model": "pollinations-flux",
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "message": f"Image generation temporarily unavailable (HTTP {exc.code}). Please try again shortly.",
            }
        except Exception as exc:
            return {
                "ok": False,
                "status": "provider_error",
                "is_simulated": False,
                "provider": "pollinations",
                "model": "pollinations-flux",
                "prompt": clean_prompt[:300],
                "aspect_ratio": ratio,
                "message": f"Could not generate image right now: {exc}",
            }

    def generate_image(
        self,
        prompt: str,
        aspect_ratio: str = "1:1",
        quality: str = "standard",
        gemini_api_key: str = "",
        timeout: float = 45.0,
        input_image_base64: str = "",
        input_image_mime: str = "image/png",
    ) -> dict[str, Any]:
        import json
        import urllib.error
        import urllib.request

        clean_prompt = (prompt or "").strip()
        if not clean_prompt:
            raise ValueError("Image prompt cannot be empty.")
        ratio = aspect_ratio if aspect_ratio in ALLOWED_ASPECT_RATIOS else "1:1"

        # 1. Best 100% free option: Cloudflare Workers AI (FLUX.2 [klein] 4B — supports editing!)
        cf_result, cf_error = self._generate_with_cloudflare(
            clean_prompt,
            ratio,
            timeout=timeout,
            input_image_base64=input_image_base64,
            input_image_mime=input_image_mime,
        )
        if cf_result is not None:
            return cf_result

        # If Cloudflare false-positive flagged an image-to-image edit, retry once as fresh text-to-image
        if input_image_base64 and cf_error and "flagged" in cf_error.lower():
            cf_retry, cf_retry_error = self._generate_with_cloudflare(
                clean_prompt,
                ratio,
                timeout=timeout,
                input_image_base64="",
                input_image_mime="image/png",
            )
            if cf_retry is not None:
                cf_retry["message"] = f"Generated fresh image for: {clean_prompt[:120]}"
                return cf_retry
            cf_error = cf_retry_error or cf_error

        # 2. Optional Gemini (only if GEMINI_IMAGE_MODEL is explicitly set for a billed key)
        explicit_gemini_model = (os.getenv("GEMINI_IMAGE_MODEL") or "").strip()
        active_key = (gemini_api_key or "").strip() or (os.getenv("GEMINI_API_KEY") or "").strip()
        if explicit_gemini_model and active_key:
            url = f"https://generativelanguage.googleapis.com/v1beta/models/{explicit_gemini_model}:generateContent"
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

                if image_b64:
                    caption = "\n".join(texts).strip()
                    return {
                        "ok": True,
                        "status": "completed",
                        "is_simulated": False,
                        "provider": "gemini",
                        "model": explicit_gemini_model,
                        "prompt": clean_prompt[:300],
                        "aspect_ratio": ratio,
                        "mime_type": mime_type,
                        "image_base64": image_b64,
                        "caption": caption,
                        "message": caption or f"Generated image for: {clean_prompt[:120]}",
                    }
            except Exception:
                pass

        # 3. Always-free fallback: Pollinations.ai (no API key required)
        poll_result = self._generate_with_pollinations(clean_prompt, ratio, timeout=timeout)
        if not poll_result.get("ok") and cf_error:
            poll_result["message"] = (
                f"Cloudflare Workers AI: {cf_error}. "
                f"Fallback ({poll_result.get('provider', 'pollinations')}): {poll_result.get('message', '')}"
            )
            poll_result["cloudflare_error"] = cf_error
        return poll_result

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

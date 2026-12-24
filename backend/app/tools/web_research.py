"""Web research tool (LOW risk) with live DuckDuckGo lookup and honest offline/demo fallback."""

from __future__ import annotations

import json
import urllib.parse
import urllib.request
from typing import Any

from app.config import settings


def run_web_research(args: dict[str, Any]) -> dict[str, Any]:
    query = str(args.get("query", "")).strip()
    if not query:
        raise ValueError("Missing 'query' parameter for web research.")

    params = urllib.parse.urlencode(
        {"q": query, "format": "json", "no_html": 1, "skip_disambig": 1}
    )
    url = f"https://api.duckduckgo.com/?{params}"
    req = urllib.request.Request(url, headers={"User-Agent": "JARVIS-AI-Assistant/1.0"})

    try:
        with urllib.request.urlopen(req, timeout=settings.web_timeout_seconds) as resp:
            data = json.loads(resp.read().decode("utf-8"))

        results: list[dict[str, str]] = []
        abstract = (data.get("AbstractText") or "").strip()
        abstract_url = (data.get("AbstractURL") or "").strip()
        heading = (data.get("Heading") or "").strip()

        if abstract:
            results.append({"title": heading or query, "snippet": abstract, "url": abstract_url})

        for topic in data.get("RelatedTopics", [])[:5]:
            if isinstance(topic, dict) and topic.get("Text"):
                results.append(
                    {
                        "title": topic.get("Text", "").split(" - ")[0][:80],
                        "snippet": topic.get("Text", ""),
                        "url": topic.get("FirstURL", ""),
                    }
                )

        if results:
            return {
                "query": query,
                "source": "live_duckduckgo_instant_answer",
                "is_simulated": False,
                "results": results,
                "summary": results[0]["snippet"],
            }

        return {
            "query": query,
            "source": "live_duckduckgo_instant_answer",
            "is_simulated": False,
            "results": [],
            "summary": (
                f"Live lookup completed for '{query}', but DuckDuckGo Instant Answer returned no concise summary. "
                "Try a more specific topic or configure a search API provider."
            ),
        }
    except Exception as exc:
        # Honest fallback: never pretend a simulated result came from the live web
        return {
            "query": query,
            "source": "simulated_offline_fallback",
            "is_simulated": True,
            "network_note": str(exc)[:200],
            "results": [
                {
                    "title": f"[Simulated] Research brief: {query}",
                    "snippet": (
                        f"Live web access is unavailable in this environment ({type(exc).__name__}). "
                        f"This is a simulated placeholder brief for '{query}' — verify facts using an online connection "
                        "or configured search provider."
                    ),
                    "url": "",
                }
            ],
            "summary": (
                f"Simulated offline brief for '{query}': live web request could not complete ({type(exc).__name__})."
            ),
        }

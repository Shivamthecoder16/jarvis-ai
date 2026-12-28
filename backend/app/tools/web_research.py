"""Web research tool (LOW risk) with live DuckDuckGo HTML search, Instant Answer fallback, and honest offline fallback."""

from __future__ import annotations

import html
import json
import re
import urllib.parse
import urllib.request
from typing import Any

from app.config import settings


def _strip_tags(raw: str) -> str:
    text = re.sub(r"<[^>]+>", " ", raw or "")
    text = html.unescape(text)
    return re.sub(r"\s+", " ", text).strip()


def _unwrap_ddg_url(href: str) -> str:
    if not href:
        return ""
    if href.startswith("//"):
        href = "https:" + href
    parsed = urllib.parse.urlparse(href)
    if "duckduckgo.com" in parsed.netloc and parsed.path.startswith("/l/"):
        qs = urllib.parse.parse_qs(parsed.query)
        target = qs.get("uddg", [""])[0]
        if target:
            return target
    return href


def _search_duckduckgo_html(query: str, max_results: int = 5) -> list[dict[str, str]]:
    params = urllib.parse.urlencode({"q": query})
    url = f"https://html.duckduckgo.com/html/?{params}"
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": (
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            ),
            "Accept-Language": "en-US,en;q=0.9",
        },
    )
    with urllib.request.urlopen(req, timeout=settings.web_timeout_seconds) as resp:
        page = resp.read().decode("utf-8", errors="replace")

    results: list[dict[str, str]] = []
    # Match result title anchors and following snippets
    blocks = re.findall(
        r'<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>'
        r'(?:.*?class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</(?:a|div|span)>)?',
        page,
        flags=re.S | re.I,
    )
    for href, raw_title, raw_snippet in blocks:
        title = _strip_tags(raw_title)
        snippet = _strip_tags(raw_snippet)
        clean_url = _unwrap_ddg_url(html.unescape(href))
        if not title or not clean_url:
            continue
        results.append({
            "title": title[:140],
            "snippet": snippet[:320],
            "url": clean_url,
        })
        if len(results) >= max_results:
            break
    return results


def _search_duckduckgo_instant(query: str) -> list[dict[str, str]]:
    params = urllib.parse.urlencode(
        {"q": query, "format": "json", "no_html": 1, "skip_disambig": 1}
    )
    url = f"https://api.duckduckgo.com/?{params}"
    req = urllib.request.Request(url, headers={"User-Agent": "JARVIS-AI-Assistant/1.0"})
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
    return results


def run_web_research(args: dict[str, Any]) -> dict[str, Any]:
    query = str(args.get("query", "")).strip()
    if not query:
        raise ValueError("Missing 'query' parameter for web research.")

    last_exc: Exception | None = None
    # 1. Primary: live DuckDuckGo HTML web search with clickable source links
    try:
        web_results = _search_duckduckgo_html(query, max_results=5)
        if web_results:
            summary_lines = [
                f"- {r['title']}: {r['snippet']} ({r['url']})" if r["snippet"] else f"- {r['title']} ({r['url']})"
                for r in web_results[:4]
            ]
            return {
                "query": query,
                "source": "live_duckduckgo_web_search",
                "is_simulated": False,
                "results": web_results,
                "summary": "\n".join(summary_lines),
            }
    except Exception as exc:
        last_exc = exc

    # 2. Fallback: DuckDuckGo Instant Answer JSON API
    try:
        ia_results = _search_duckduckgo_instant(query)
        if ia_results:
            return {
                "query": query,
                "source": "live_duckduckgo_instant_answer",
                "is_simulated": False,
                "results": ia_results,
                "summary": ia_results[0]["snippet"],
            }
        return {
            "query": query,
            "source": "live_duckduckgo_instant_answer",
            "is_simulated": False,
            "results": [],
            "summary": (
                f"Live lookup completed for '{query}', but returned no concise results. "
                "Try rephrasing with more specific keywords."
            ),
        }
    except Exception as exc:
        last_exc = exc

    err_name = type(last_exc).__name__ if last_exc else "NetworkError"
    return {
        "query": query,
        "source": "simulated_offline_fallback",
        "is_simulated": True,
        "network_note": str(last_exc)[:200] if last_exc else "",
        "results": [
            {
                "title": f"[Simulated] Research brief: {query}",
                "snippet": (
                    f"Live web access is unavailable in this environment ({err_name}). "
                    f"This is a simulated placeholder brief for '{query}' — verify facts using an online connection."
                ),
                "url": "",
            }
        ],
        "summary": (
            f"Simulated offline brief for '{query}': live web request could not complete ({err_name})."
        ),
    }

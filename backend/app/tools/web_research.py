"""Web research tool (LOW risk) with real multi-engine search:
1. Optional Serper.dev (Google) if SERPER_API_KEY is set (free tier).
2. DuckDuckGo HTML & Lite search.
3. Live YouTube search (extracts video titles, channels, and watch URLs).
4. Wikipedia Search API (never blocks cloud IPs).
5. DuckDuckGo Instant Answer JSON fallback.
6. Honest offline fallback only if all live sources fail.
"""

from __future__ import annotations

import html
import json
import os
import re
import urllib.parse
import urllib.request
from typing import Any

from app.config import settings

_BROWSER_UA = (
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
)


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


def _search_serper_google(query: str, max_results: int = 5) -> list[dict[str, str]]:
    api_key = (os.getenv("SERPER_API_KEY") or "").strip()
    if not api_key:
        return []
    req = urllib.request.Request(
        "https://google.serper.dev/search",
        data=json.dumps({"q": query, "num": max_results}).encode("utf-8"),
        headers={"X-API-KEY": api_key, "Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=min(settings.web_timeout_seconds, 10)) as resp:
        data = json.loads(resp.read().decode("utf-8", errors="replace"))
    results: list[dict[str, str]] = []
    for item in (data.get("organic") or [])[:max_results]:
        if isinstance(item, dict) and item.get("link"):
            results.append({
                "title": str(item.get("title") or query)[:140],
                "snippet": str(item.get("snippet") or "")[:320],
                "url": str(item["link"]),
            })
    return results


def _search_duckduckgo_html(query: str, max_results: int = 5) -> list[dict[str, str]]:
    params = urllib.parse.urlencode({"q": query})
    url = f"https://html.duckduckgo.com/html/?{params}"
    req = urllib.request.Request(
        url,
        headers={"User-Agent": _BROWSER_UA, "Accept-Language": "en-US,en;q=0.9"},
    )
    with urllib.request.urlopen(req, timeout=min(settings.web_timeout_seconds, 10)) as resp:
        page = resp.read().decode("utf-8", errors="replace")

    results: list[dict[str, str]] = []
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
        results.append({"title": title[:140], "snippet": snippet[:320], "url": clean_url})
        if len(results) >= max_results:
            break
    return results


def _search_youtube(query: str, max_results: int = 4) -> list[dict[str, str]]:
    params = urllib.parse.urlencode({"search_query": query})
    url = f"https://www.youtube.com/results?{params}"
    req = urllib.request.Request(
        url,
        headers={"User-Agent": _BROWSER_UA, "Accept-Language": "en-US,en;q=0.9"},
    )
    with urllib.request.urlopen(req, timeout=min(settings.web_timeout_seconds, 10)) as resp:
        page = resp.read().decode("utf-8", errors="replace")

    results: list[dict[str, str]] = []
    seen_ids: set[str] = set()
    # Extract videoRenderer entries from YouTube's embedded ytInitialData JSON
    for m in re.finditer(
        r'"videoId":"([A-Za-z0-9_-]{11})".{0,400}?"title":\{"runs":\[\{"text":"([^"]{2,120})"',
        page,
    ):
        vid, raw_title = m.group(1), m.group(2)
        if vid in seen_ids:
            continue
        seen_ids.add(vid)
        title = raw_title.replace("\\u0026", "&").replace('\\"', '"')
        results.append({
            "title": f"YouTube: {title}"[:140],
            "snippet": f"YouTube video matching '{query}'",
            "url": f"https://www.youtube.com/watch?v={vid}",
        })
        if len(results) >= max_results:
            break
    return results


def _search_wikipedia(query: str, max_results: int = 4) -> list[dict[str, str]]:
    params = urllib.parse.urlencode({
        "action": "query",
        "list": "search",
        "format": "json",
        "srlimit": max_results,
        "srsearch": query,
    })
    url = f"https://en.wikipedia.org/w/api.php?{params}"
    req = urllib.request.Request(url, headers={"User-Agent": "JARVIS-AI-Assistant/1.0"})
    with urllib.request.urlopen(req, timeout=min(settings.web_timeout_seconds, 10)) as resp:
        data = json.loads(resp.read().decode("utf-8", errors="replace"))
    results: list[dict[str, str]] = []
    for item in ((data.get("query") or {}).get("search") or [])[:max_results]:
        title = str(item.get("title") or "").strip()
        snippet = _strip_tags(str(item.get("snippet") or ""))
        if title:
            page_url = "https://en.wikipedia.org/wiki/" + urllib.parse.quote(title.replace(" ", "_"))
            results.append({"title": title[:140], "snippet": snippet[:320], "url": page_url})
    return results


def _search_duckduckgo_instant(query: str) -> list[dict[str, str]]:
    params = urllib.parse.urlencode(
        {"q": query, "format": "json", "no_html": 1, "skip_disambig": 1}
    )
    url = f"https://api.duckduckgo.com/?{params}"
    req = urllib.request.Request(url, headers={"User-Agent": "JARVIS-AI-Assistant/1.0"})
    with urllib.request.urlopen(req, timeout=min(settings.web_timeout_seconds, 10)) as resp:
        data = json.loads(resp.read().decode("utf-8"))

    results: list[dict[str, str]] = []
    abstract = (data.get("AbstractText") or "").strip()
    abstract_url = (data.get("AbstractURL") or "").strip()
    heading = (data.get("Heading") or "").strip()
    if abstract:
        results.append({"title": heading or query, "snippet": abstract, "url": abstract_url})
    for topic in (data.get("RelatedTopics") or [])[:5]:
        if isinstance(topic, dict) and topic.get("Text"):
            results.append({
                "title": topic.get("Text", "").split(" - ")[0][:80],
                "snippet": topic.get("Text", ""),
                "url": topic.get("FirstURL", ""),
            })
    return results


def run_web_research(args: dict[str, Any]) -> dict[str, Any]:
    query = str(args.get("query", "")).strip()
    if not query:
        raise ValueError("Missing 'query' parameter for web research.")

    last_exc: Exception | None = None
    combined: list[dict[str, str]] = []
    seen_urls: set[str] = set()
    sources_used: list[str] = []

    def _merge(items: list[dict[str, str]], label: str) -> None:
        added = False
        for item in items:
            u = item.get("url", "")
            if u and u in seen_urls:
                continue
            if u:
                seen_urls.add(u)
            combined.append(item)
            added = True
        if added and label not in sources_used:
            sources_used.append(label)

    # 1. Optional Google Search via Serper.dev (if SERPER_API_KEY is configured)
    try:
        res = _search_serper_google(query, max_results=5)
        if res:
            _merge(res, "google_serper")
    except Exception as exc:
        last_exc = exc

    # 2. Live DuckDuckGo HTML web search
    if len(combined) < 4:
        try:
            res = _search_duckduckgo_html(query, max_results=5)
            if res:
                _merge(res, "duckduckgo")
        except Exception as exc:
            last_exc = exc

    # 3. Live YouTube search (great for creators, viral names, music, tutorials!)
    if len(combined) < 6 or "youtube" in query.lower():
        try:
            yt_res = _search_youtube(query, max_results=3)
            if yt_res:
                _merge(yt_res, "youtube")
        except Exception as exc:
            last_exc = exc

    # 4. Wikipedia Search API (very reliable from cloud servers)
    if len(combined) < 5:
        try:
            wiki_res = _search_wikipedia(query, max_results=3)
            if wiki_res:
                _merge(wiki_res, "wikipedia")
        except Exception as exc:
            last_exc = exc

    # 5. DuckDuckGo Instant Answer JSON API
    if not combined:
        try:
            ia_res = _search_duckduckgo_instant(query)
            if ia_res:
                _merge(ia_res, "duckduckgo_instant")
        except Exception as exc:
            last_exc = exc

    if combined:
        top = combined[:6]
        summary_lines = [
            f"- {r['title']}: {r['snippet']} ({r['url']})" if r["snippet"] else f"- {r['title']} ({r['url']})"
            for r in top
        ]
        return {
            "query": query,
            "source": "live_" + "_".join(sources_used),
            "is_simulated": False,
            "results": top,
            "sources": [{"title": r["title"], "url": r["url"]} for r in top if r.get("url")],
            "summary": "\n".join(summary_lines),
        }

    err_name = type(last_exc).__name__ if last_exc else "NoResults"
    return {
        "query": query,
        "source": "simulated_offline_fallback",
        "is_simulated": True,
        "network_note": str(last_exc)[:200] if last_exc else "",
        "results": [],
        "summary": (
            f"Live web search across DuckDuckGo, YouTube, and Wikipedia returned no reachable results for '{query}' ({err_name})."
        ),
    }

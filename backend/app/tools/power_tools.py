"""Zero-cost power tools for JARVIS AI:
- get_weather: Free Open-Meteo geocoding + forecast (no API key required).
- summarize_url: SSRF-safe webpage text & YouTube oEmbed metadata extractor.
- deep_research: Multi-source DuckDuckGo research with structured citations.
- analyze_csv_data: Pure stdlib CSV statistical & table analyzer.
"""

from __future__ import annotations

import csv
import html as html_lib
import io
import ipaddress
import json
import re
import socket
import urllib.parse
import urllib.request
from typing import Any

USER_AGENT = "JARVIS-AI/1.0 (+https://github.com/Shivamthecoder16/jarvis-ai)"

_WMO_CODES = {
    0: "Clear sky",
    1: "Mainly clear",
    2: "Partly cloudy",
    3: "Overcast",
    45: "Fog",
    48: "Depositing rime fog",
    51: "Light drizzle",
    53: "Moderate drizzle",
    55: "Dense drizzle",
    61: "Slight rain",
    63: "Moderate rain",
    65: "Heavy rain",
    71: "Slight snow",
    73: "Moderate snow",
    75: "Heavy snow",
    80: "Rain showers",
    81: "Moderate rain showers",
    82: "Violent rain showers",
    95: "Thunderstorm",
    96: "Thunderstorm with hail",
    99: "Severe thunderstorm with hail",
}


def _is_safe_public_url(raw_url: str) -> tuple[bool, str]:
    parsed = urllib.parse.urlparse((raw_url or "").strip())
    if parsed.scheme not in ("http", "https"):
        return False, "Only http and https URLs are allowed."
    host = (parsed.hostname or "").strip().lower()
    if not host or host in ("localhost", "127.0.0.1", "0.0.0.0", "::1"):
        return False, "Localhost URLs are blocked for safety."
    if host.endswith(".local") or host.endswith(".internal"):
        return False, "Private network hostnames are blocked."
    try:
        ip_str = socket.gethostbyname(host)
        ip = ipaddress.ip_address(ip_str)
        if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_reserved or ip.is_multicast:
            return False, "Private or reserved IP addresses are blocked."
    except Exception:
        return False, f"Could not resolve host '{host}'."
    return True, ""


def _http_get_text(url: str, timeout: float = 12.0, max_bytes: int = 250_000) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "text/html,application/json,*/*"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = resp.read(max_bytes)
        charset = resp.headers.get_content_charset() or "utf-8"
        return data.decode(charset, errors="replace")


def _strip_html(raw_html: str) -> tuple[str, str]:
    title_match = re.search(r"<title[^>]*>(.*?)</title>", raw_html, flags=re.IGNORECASE | re.DOTALL)
    title = html_lib.unescape(re.sub(r"\s+", " ", title_match.group(1))).strip()[:140] if title_match else ""
    cleaned = re.sub(r"<(script|style|noscript|svg|header|footer|nav)[^>]*>.*?</\1>", " ", raw_html, flags=re.IGNORECASE | re.DOTALL)
    cleaned = re.sub(r"<[^>]+>", " ", cleaned)
    cleaned = html_lib.unescape(cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return title, cleaned


def get_weather(city: str) -> dict[str, Any]:
    """Fetch live weather for any city using Open-Meteo (100% free, no API key)."""
    clean_city = (city or "").strip()
    if not clean_city:
        return {"ok": False, "error": "Please provide a city name."}
    try:
        geo_url = (
            "https://geocoding-api.open-meteo.com/v1/search?"
            + urllib.parse.urlencode({"name": clean_city, "count": 1, "language": "en", "format": "json"})
        )
        geo = json.loads(_http_get_text(geo_url, timeout=10.0))
        results = geo.get("results") or []
        if not results:
            return {"ok": False, "error": f"City '{clean_city}' not found."}
        place = results[0]
        lat, lon = place["latitude"], place["longitude"]
        label = ", ".join(p for p in [place.get("name"), place.get("admin1"), place.get("country")] if p)

        wx_url = (
            "https://api.open-meteo.com/v1/forecast?"
            + urllib.parse.urlencode({
                "latitude": lat,
                "longitude": lon,
                "current": "temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m",
                "daily": "temperature_2m_max,temperature_2m_min,precipitation_probability_max",
                "timezone": "auto",
                "forecast_days": 1,
            })
        )
        wx = json.loads(_http_get_text(wx_url, timeout=10.0))
        cur = wx.get("current") or {}
        daily = wx.get("daily") or {}
        wcode = int(cur.get("weather_code", -1))
        condition = _WMO_CODES.get(wcode, "Clear")
        hi = (daily.get("temperature_2m_max") or [None])[0]
        lo = (daily.get("temperature_2m_min") or [None])[0]
        rain = (daily.get("precipitation_probability_max") or [None])[0]
        return {
            "ok": True,
            "location": label,
            "temperature_c": cur.get("temperature_2m"),
            "feels_like_c": cur.get("apparent_temperature"),
            "humidity_pct": cur.get("relative_humidity_2m"),
            "wind_kmh": cur.get("wind_speed_10m"),
            "condition": condition,
            "high_c": hi,
            "low_c": lo,
            "rain_chance_pct": rain,
            "source": "Open-Meteo",
            "sources": [{"title": f"Open-Meteo Weather: {label}", "url": "https://open-meteo.com/"}],
        }
    except Exception as exc:
        return {"ok": False, "error": f"Weather lookup failed: {type(exc).__name__}"}


def summarize_url(url: str) -> dict[str, Any]:
    """Fetch a public webpage or YouTube URL safely and return clean readable text for summarization."""
    clean_url = (url or "").strip()
    ok, reason = _is_safe_public_url(clean_url)
    if not ok:
        return {"ok": False, "error": reason}

    lower = clean_url.lower()
    if "youtube.com/watch" in lower or "youtu.be/" in lower or "youtube.com/shorts/" in lower:
        try:
            oembed_url = "https://www.youtube.com/oembed?" + urllib.parse.urlencode({"url": clean_url, "format": "json"})
            info = json.loads(_http_get_text(oembed_url, timeout=10.0))
            title = str(info.get("title") or "YouTube Video").strip()
            author = str(info.get("author_name") or "").strip()
            return {
                "ok": True,
                "type": "youtube",
                "title": title,
                "author": author,
                "url": clean_url,
                "content": f"YouTube Video Title: {title}\nChannel: {author}\nURL: {clean_url}\n(Full audio transcript is not available via free oEmbed; summarize based on title/channel or ask the user to paste key notes if deeper detail is needed.)",
                "sources": [{"title": title[:70], "url": clean_url}],
            }
        except Exception:
            pass

    try:
        raw_html = _http_get_text(clean_url, timeout=12.0)
        title, text = _strip_html(raw_html)
        if len(text) < 40:
            return {"ok": False, "error": "Could not extract readable text from that page."}
        return {
            "ok": True,
            "type": "webpage",
            "title": title or clean_url,
            "url": clean_url,
            "content": text[:8000],
            "sources": [{"title": (title or clean_url)[:70], "url": clean_url}],
        }
    except Exception as exc:
        return {"ok": False, "error": f"Could not fetch webpage: {type(exc).__name__}"}


def deep_research(query: str) -> dict[str, Any]:
    """Run multi-source DuckDuckGo research returning ranked clickable sources and extracted snippets."""
    clean_q = (query or "").strip()
    if not clean_q:
        return {"ok": False, "error": "Research query cannot be empty."}
    sources: list[dict[str, str]] = []
    notes: list[str] = []
    seen: set[str] = set()

    # 1. DuckDuckGo Instant Answer JSON
    try:
        api_url = "https://api.duckduckgo.com/?" + urllib.parse.urlencode({
            "q": clean_q,
            "format": "json",
            "no_html": "1",
            "skip_disambig": "1",
        })
        data = json.loads(_http_get_text(api_url, timeout=10.0))
        abstract = str(data.get("AbstractText") or "").strip()
        abs_url = str(data.get("AbstractURL") or "").strip()
        if abstract:
            notes.append(f"[1] Summary: {abstract[:600]}")
            if abs_url.startswith(("http://", "https://")) and abs_url not in seen:
                seen.add(abs_url)
                sources.append({"title": str(data.get("Heading") or clean_q)[:70], "url": abs_url})
        for topic in (data.get("RelatedTopics") or [])[:6]:
            if isinstance(topic, dict) and topic.get("FirstURL") and topic.get("Text"):
                u = str(topic["FirstURL"])
                if u.startswith(("http://", "https://")) and u not in seen:
                    seen.add(u)
                    idx = len(sources) + 1
                    t = str(topic["Text"])[:220]
                    sources.append({"title": t[:65], "url": u})
                    notes.append(f"[{idx}] {t}")
    except Exception:
        pass

    # 2. DuckDuckGo HTML lite fallback/enrichment for live web results
    if len(sources) < 5:
        try:
            lite_url = "https://lite.duckduckgo.com/lite/?" + urllib.parse.urlencode({"q": clean_q})
            raw_html = _http_get_text(lite_url, timeout=12.0)
            links = re.findall(r'<a[^>]+href="(https?://[^"]+)"[^>]*class="result-link"[^>]*>(.*?)</a>', raw_html, flags=re.IGNORECASE | re.DOTALL)
            snippets = re.findall(r'<td[^>]*class="result-snippet"[^>]*>(.*?)</td>', raw_html, flags=re.IGNORECASE | re.DOTALL)
            for i, (u, raw_t) in enumerate(links[:8]):
                clean_u = html_lib.unescape(u)
                if "duckduckgo.com" in clean_u or clean_u in seen:
                    continue
                clean_t = html_lib.unescape(re.sub(r"<[^>]+>", "", raw_t)).strip()[:75]
                snip = html_lib.unescape(re.sub(r"<[^>]+>", "", snippets[i])).strip()[:260] if i < len(snippets) else ""
                seen.add(clean_u)
                idx = len(sources) + 1
                sources.append({"title": clean_t or clean_u, "url": clean_u})
                notes.append(f"[{idx}] {clean_t}: {snip}")
                if len(sources) >= 6:
                    break
        except Exception:
            pass

    if not notes:
        return {
            "ok": False,
            "query": clean_q,
            "is_simulated": True,
            "message": "Live web sources were unreachable right now. Answer honestly without fabricating citations.",
            "sources": [],
        }

    return {
        "ok": True,
        "query": clean_q,
        "is_simulated": False,
        "sources": sources[:6],
        "research_notes": "\n".join(notes[:8]),
        "instruction": "Write a structured, well-organized report using inline numbered citations like [1], [2] matching the sources list.",
    }


def analyze_csv_data(filename: str, content: str) -> dict[str, Any]:
    """Analyze CSV text using Python stdlib only — returns row/column stats and summary table."""
    raw = (content or "").strip()
    if not raw:
        return {"ok": False, "error": "CSV content is empty."}
    try:
        reader = csv.DictReader(io.StringIO(raw))
        rows = list(reader)
        headers = list(reader.fieldnames or [])
        if not headers or not rows:
            return {"ok": False, "error": "Could not parse headers or rows from CSV."}
        col_stats: list[dict[str, Any]] = []
        for col in headers[:12]:
            vals = [str(r.get(col) or "").strip() for r in rows]
            non_empty = [v for v in vals if v != ""]
            missing = len(vals) - len(non_empty)
            nums: list[float] = []
            for v in non_empty:
                try:
                    nums.append(float(v.replace(",", "").replace("$", "").replace("₹", "")))
                except ValueError:
                    pass
            if len(nums) >= max(1, int(len(non_empty) * 0.7)) and nums:
                col_stats.append({
                    "column": col,
                    "type": "numeric",
                    "count": len(nums),
                    "missing": missing,
                    "min": round(min(nums), 4),
                    "max": round(max(nums), 4),
                    "avg": round(sum(nums) / len(nums), 4),
                    "sum": round(sum(nums), 4),
                })
            else:
                freq: dict[str, int] = {}
                for v in non_empty:
                    freq[v] = freq.get(v, 0) + 1
                top = sorted(freq.items(), key=lambda x: x[1], reverse=True)[:3]
                col_stats.append({
                    "column": col,
                    "type": "text",
                    "unique": len(freq),
                    "missing": missing,
                    "top_values": [f"{k} ({v})" for k, v in top],
                })
        return {
            "ok": True,
            "filename": filename or "data.csv",
            "row_count": len(rows),
            "column_count": len(headers),
            "columns": col_stats,
            "sample_rows": rows[:5],
        }
    except Exception as exc:
        return {"ok": False, "error": f"CSV analysis failed: {type(exc).__name__}"}

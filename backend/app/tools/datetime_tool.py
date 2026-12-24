"""Date and time utility tool (LOW risk)."""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
from typing import Any
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError


def _resolve_tz(tz_name: str | None) -> timezone | ZoneInfo:
    if not tz_name or tz_name.upper() == "UTC":
        return timezone.utc
    try:
        return ZoneInfo(tz_name)
    except ZoneInfoNotFoundError:
        aliases = {
            "IST": "Asia/Kolkata",
            "EST": "America/New_York",
            "EDT": "America/New_York",
            "PST": "America/Los_Angeles",
            "PDT": "America/Los_Angeles",
            "GMT": "UTC",
            "CET": "Europe/Berlin",
            "JST": "Asia/Tokyo",
        }
        mapped = aliases.get(tz_name.upper())
        if mapped:
            return ZoneInfo(mapped)
        raise ValueError(f"Unknown timezone '{tz_name}'. Use an IANA name like 'Asia/Kolkata' or 'UTC'.")


def get_datetime_info(args: dict[str, Any]) -> dict[str, Any]:
    tz_name = str(args.get("timezone") or "UTC").strip()
    offset_days = int(args.get("offset_days") or 0)
    target_date_str = args.get("target_date")

    tz = _resolve_tz(tz_name)
    now = datetime.now(tz)
    computed = now + timedelta(days=offset_days)

    result: dict[str, Any] = {
        "timezone": tz_name,
        "iso": computed.isoformat(),
        "date": computed.strftime("%Y-%m-%d"),
        "time": computed.strftime("%H:%M:%S"),
        "weekday": computed.strftime("%A"),
        "formatted": computed.strftime("%A, %B %d, %Y at %I:%M %p %Z"),
    }

    if offset_days:
        result["offset_days"] = offset_days

    if target_date_str:
        try:
            target = datetime.fromisoformat(str(target_date_str).strip())
            if target.tzinfo is None:
                target = target.replace(tzinfo=tz)
            delta = target - now
            result["target_date"] = target.isoformat()
            result["days_until_target"] = round(delta.total_seconds() / 86400, 2)
        except ValueError as exc:
            raise ValueError(f"Invalid target_date '{target_date_str}'. Use ISO format YYYY-MM-DD.") from exc

    return result

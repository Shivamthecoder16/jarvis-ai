"""Tool-Result Verifier: validates structural and domain integrity of tool outputs."""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any


@dataclass
class VerificationResult:
    passed: bool
    confidence: str  # high | medium | low
    checks: list[str] = field(default_factory=list)
    note: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "passed": self.passed,
            "confidence": self.confidence,
            "checks": self.checks,
            "note": self.note,
        }


class ToolResultVerifier:
    """Inspects executed tool outputs before returning them to the reasoning engine."""

    def verify(self, tool_name: str, result: dict[str, Any] | None) -> VerificationResult:
        checks: list[str] = []
        if not isinstance(result, dict):
            return VerificationResult(
                passed=False,
                confidence="low",
                checks=["result_is_dict:fail"],
                note=f"Tool '{tool_name}' returned a non-object result.",
            )
        checks.append("result_is_dict:ok")

        if result.get("error"):
            return VerificationResult(
                passed=False,
                confidence="low",
                checks=checks + ["no_error_field:fail"],
                note=f"Tool '{tool_name}' reported an error payload.",
            )

        if tool_name == "calculator":
            val = result.get("result")
            if isinstance(val, bool) or not isinstance(val, (int, float)) or not math.isfinite(val):
                return VerificationResult(
                    passed=False,
                    confidence="low",
                    checks=checks + ["finite_number:fail"],
                    note="Calculator result is not a finite number.",
                )
            return VerificationResult(
                passed=True,
                confidence="high",
                checks=checks + ["finite_number:ok"],
                note=f"Verified numeric result: {val}.",
            )

        if tool_name == "datetime":
            iso = result.get("iso")
            if not iso:
                return VerificationResult(
                    passed=False,
                    confidence="low",
                    checks=checks + ["iso_present:fail"],
                    note="DateTime tool missing ISO timestamp.",
                )
            try:
                datetime.fromisoformat(str(iso))
            except ValueError:
                return VerificationResult(
                    passed=False,
                    confidence="low",
                    checks=checks + ["iso_valid:fail"],
                    note=f"DateTime tool returned invalid ISO string '{iso}'.",
                )
            return VerificationResult(
                passed=True,
                confidence="high",
                checks=checks + ["iso_valid:ok"],
                note=f"Verified ISO timestamp for timezone {result.get('timezone', 'UTC')}.",
            )

        if tool_name == "web_research":
            is_sim = bool(result.get("is_simulated"))
            checks.append("is_simulated_flagged:ok" if "is_simulated" in result else "is_simulated_flagged:missing")
            if is_sim:
                return VerificationResult(
                    passed=True,
                    confidence="low",
                    checks=checks + ["live_web:false"],
                    note="Simulated offline fallback returned — do NOT present as live web data.",
                )
            return VerificationResult(
                passed=True,
                confidence="high",
                checks=checks + ["live_web:true"],
                note=f"Verified live web response ({len(result.get('results', []))} item(s)).",
            )

        if tool_name == "file_analysis":
            for field_name in ("line_count", "word_count", "size_bytes"):
                v = result.get(field_name)
                if not isinstance(v, int) or v < 0:
                    return VerificationResult(
                        passed=False,
                        confidence="low",
                        checks=checks + [f"{field_name}:fail"],
                        note=f"File analysis returned invalid {field_name}.",
                    )
            return VerificationResult(
                passed=True,
                confidence="high",
                checks=checks + ["counts_valid:ok"],
                note=f"Verified file stats for '{result.get('filename', 'file')}'.",
            )

        if tool_name in ("notes_list", "tasks_list"):
            key = "notes" if tool_name == "notes_list" else "tasks"
            items = result.get(key)
            count = result.get("count")
            if not isinstance(items, list) or count != len(items):
                return VerificationResult(
                    passed=False,
                    confidence="low",
                    checks=checks + ["count_matches_items:fail"],
                    note=f"List count mismatch in '{tool_name}'.",
                )
            return VerificationResult(
                passed=True,
                confidence="high",
                checks=checks + ["count_matches_items:ok"],
                note=f"Verified {count} item(s) returned.",
            )

        if tool_name in ("notes_create", "notes_update", "tasks_create", "tasks_update", "tasks_complete", "memory_save"):
            if not result.get("id"):
                return VerificationResult(
                    passed=False,
                    confidence="low",
                    checks=checks + ["id_present:fail"],
                    note=f"Write tool '{tool_name}' did not return a record ID.",
                )
            return VerificationResult(
                passed=True,
                confidence="high",
                checks=checks + ["id_present:ok"],
                note=f"Verified persisted record '{result['id']}'.",
            )

        if tool_name in ("notes_delete", "tasks_delete", "memory_delete"):
            if not result.get("deleted"):
                return VerificationResult(
                    passed=False,
                    confidence="low",
                    checks=checks + ["deleted_flag:fail"],
                    note=f"Delete tool '{tool_name}' did not confirm deletion.",
                )
            return VerificationResult(
                passed=True,
                confidence="high",
                checks=checks + ["deleted_flag:ok"],
                note=f"Verified deletion of '{result.get('id', '?')}'.",
            )

        return VerificationResult(
            passed=True,
            confidence="medium",
            checks=checks,
            note="Basic structural check passed.",
        )

"""Task Planner: converts natural-language requests into ordered multi-step tool plans."""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import Any


@dataclass
class PlannedStep:
    step_index: int
    tool_name: str
    args: dict[str, Any]
    rationale: str
    risk_level: str = "LOW"
    metadata: dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        return {
            "step_index": self.step_index,
            "tool_name": self.tool_name,
            "args": self.args,
            "rationale": self.rationale,
            "risk_level": self.risk_level,
            "metadata": self.metadata,
        }


class TaskPlanner:
    """Deterministic local intent & multi-step planner for JARVIS."""

    def build_plan(
        self,
        user_message: str,
        file_context: dict[str, Any] | None = None,
        default_timezone: str = "UTC",
    ) -> list[PlannedStep]:
        text = user_message.strip()
        lower = text.lower()
        steps: list[PlannedStep] = []

        def add_step(tool_name: str, args: dict[str, Any], rationale: str, risk_level: str) -> None:
            steps.append(
                PlannedStep(
                    step_index=len(steps) + 1,
                    tool_name=tool_name,
                    args=args,
                    rationale=rationale,
                    risk_level=risk_level,
                )
            )

        # 1. File analysis when user attached a file
        if file_context and file_context.get("content"):
            add_step(
                "file_analysis",
                {
                    "filename": str(file_context.get("filename", "upload.txt")),
                    "content": str(file_context.get("content", "")),
                },
                f"Analyze attached file '{file_context.get('filename', 'upload.txt')}'.",
                "LOW",
            )

        # 2. Calculator intent
        calc_expr = self._extract_math_expression(text)
        if calc_expr:
            add_step(
                "calculator",
                {"expression": calc_expr},
                f"Evaluate mathematical expression '{calc_expr}'.",
                "LOW",
            )

        # 3. Date / time intent
        if re.search(r"\b(time|date|today|tomorrow|yesterday|day of the week|weekday|clock)\b", lower):
            tz = default_timezone
            tz_match = re.search(r"\b(ist|utc|gmt|est|edt|pst|pdt|cet|jst|asia/kolkata|america/new_york|america/los_angeles|europe/london)\b", lower)
            if tz_match:
                tz = tz_match.group(1)
            offset_days = 0
            if "tomorrow" in lower:
                offset_days = 1
            elif "yesterday" in lower:
                offset_days = -1
            add_step(
                "datetime",
                {"timezone": tz, "offset_days": offset_days},
                f"Retrieve current date and time ({tz}).",
                "LOW",
            )

        # 4. Notes delete (HIGH)
        note_del = re.search(r"\b(?:delete|remove)\s+note\s+(note_[a-z0-9]+)", lower)
        if note_del:
            add_step(
                "notes_delete",
                {"note_id": note_del.group(1)},
                f"Delete note '{note_del.group(1)}' (requires explicit HIGH risk confirmation).",
                "HIGH",
            )
        # 5. Notes create (MEDIUM)
        elif re.search(r"\b(?:create|add|save|take|write)\s+(?:a\s+)?note\b", lower):
            title, content = self._extract_note_payload(text)
            add_step(
                "notes_create",
                {"title": title, "content": content, "tags": ["assistant"]},
                f"Queue creation of note '{title}' for preview approval.",
                "MEDIUM",
            )
        # 6. Notes list/search (LOW)
        elif re.search(r"\b(?:list|show|find|search|view|read|my)\s+notes\b|\bnotes\b", lower) and "delete" not in lower:
            q_match = re.search(r"notes?\s+(?:about|for|matching)\s+(.+)$", text, re.IGNORECASE)
            add_step(
                "notes_list",
                {"query": q_match.group(1).strip() if q_match else ""},
                "Search and list saved notes.",
                "LOW",
            )

        # 7. Task delete (HIGH)
        task_del = re.search(r"\b(?:delete|remove)\s+task\s+(task_[a-z0-9]+)", lower)
        if task_del:
            add_step(
                "tasks_delete",
                {"task_id": task_del.group(1)},
                f"Delete task '{task_del.group(1)}' (requires explicit HIGH risk confirmation).",
                "HIGH",
            )
        # 8. Task complete (MEDIUM)
        elif re.search(r"\b(?:complete|finish|done)\s+task\s+(task_[a-z0-9]+)", lower):
            t_id = re.search(r"(task_[a-z0-9]+)", lower).group(1)  # type: ignore[union-attr]
            add_step(
                "tasks_complete",
                {"task_id": t_id},
                f"Queue marking task '{t_id}' as completed for preview approval.",
                "MEDIUM",
            )
        # 9. Task create (MEDIUM)
        elif re.search(r"\b(?:create|add|new|remind me to)\s+(?:a\s+)?task\b|\bremind me to\s+", lower):
            title, priority = self._extract_task_payload(text)
            add_step(
                "tasks_create",
                {"title": title, "priority": priority, "description": f"Created from request: {text[:240]}"},
                f"Queue creation of task '{title}' for preview approval.",
                "MEDIUM",
            )
        # 10. Task list (LOW)
        elif re.search(r"\b(?:list|show|view|my)\s+(?:completed\s+|pending\s+)?tasks\b|\btasks\b|\btodo\b", lower) and "delete" not in lower:
            status = "completed" if "completed" in lower else "pending" if "pending" in lower else None
            add_step(
                "tasks_list",
                {"status": status} if status else {},
                "Retrieve saved tasks from SQLite.",
                "LOW",
            )

        # 11. Memory delete (HIGH)
        mem_del = re.search(r"\b(?:delete|forget|remove)\s+memory\s+(mem_[a-z0-9]+)", lower)
        if mem_del:
            add_step(
                "memory_delete",
                {"memory_id": mem_del.group(1)},
                f"Delete memory '{mem_del.group(1)}' (requires explicit HIGH risk confirmation).",
                "HIGH",
            )
        # 12. Memory save preference (MEDIUM)
        elif re.search(r"\b(?:remember that|remember my|save preference)\b", lower):
            key, val = self._extract_memory_payload(text)
            add_step(
                "memory_save",
                {"category": "preference", "key": key, "value": val},
                f"Queue saving preference '{key}' for preview approval.",
                "MEDIUM",
            )

        # 13. Web research (LOW)
        research_match = re.search(
            r"\b(?:research|search the web for|web search|look up|google)\s+(.+)$",
            text,
            re.IGNORECASE,
        )
        if research_match:
            query = research_match.group(1).strip().rstrip("?.!")
            add_step(
                "web_research",
                {"query": query},
                f"Run web research query for '{query}'.",
                "LOW",
            )

        return steps

    @staticmethod
    def _extract_math_expression(text: str) -> str | None:
        m = re.search(r"\b(?:calculate|compute|evaluate|solve|what is|what's)\s+(.+)", text, re.IGNORECASE)
        candidate = m.group(1).strip().rstrip("?.,!") if m else text.strip()
        # Allow expressions with digits, operators, parens, spaces, or known math funcs
        if re.fullmatch(r"[\d\s+\-*/%^().×÷a-zA-Z]+", candidate):
            has_math_signal = bool(re.search(r"[+\-*/%^×÷]|sqrt|sin|cos|tan|log|pow", candidate.lower()))
            has_digit = bool(re.search(r"\d", candidate))
            if has_math_signal and has_digit:
                # Reject obvious prose sentences
                words = [w.lower() for w in re.findall(r"[a-zA-Z]+", candidate)]
                allowed = {"sqrt", "abs", "round", "floor", "ceil", "sin", "cos", "tan", "log", "log10", "exp", "pow", "min", "max", "pi", "e", "tau"}
                if all(w in allowed for w in words):
                    return candidate
        return None

    @staticmethod
    def _extract_note_payload(text: str) -> tuple[str, str]:
        m = re.search(r"(?:titled|called)\s+['\"]?([^'\":]+)['\"]?\s*[:\-]\s*(.+)$", text, re.IGNORECASE)
        if m:
            return m.group(1).strip()[:120], m.group(2).strip()
        m2 = re.search(r"note\s*[:\-]\s*(.+)$", text, re.IGNORECASE)
        if m2:
            body = m2.group(1).strip()
            title = body.split(".")[0][:60].strip() or "Quick Note"
            return title, body
        cleaned = re.sub(r"^(?:please\s+)?(?:create|add|save|take|write)\s+(?:a\s+)?note\s*", "", text, flags=re.IGNORECASE).strip()
        return (cleaned[:50] or "Quick Note"), (cleaned or text)

    @staticmethod
    def _extract_task_payload(text: str) -> tuple[str, str]:
        priority = "medium"
        lower = text.lower()
        if "high priority" in lower or "urgent" in lower or "asap" in lower:
            priority = "high"
        elif "low priority" in lower:
            priority = "low"
        m = re.search(r"(?:task\s*[:\-]|remind me to)\s*(.+)$", text, re.IGNORECASE)
        title = m.group(1).strip() if m else re.sub(r"^(?:please\s+)?(?:create|add|new)\s+(?:a\s+)?task\s*", "", text, flags=re.IGNORECASE).strip()
        title = re.sub(r"\s*\(?(high|medium|low)\s+priority\)?", "", title, flags=re.IGNORECASE).strip(" .")
        return (title[:200] or "New Task"), priority

    @staticmethod
    def _extract_memory_payload(text: str) -> tuple[str, str]:
        cleaned = re.sub(
            r"^(?:please\s+)?(?:remember that|remember my|save preference)\s*[:\-]?\s*",
            "",
            text,
            flags=re.IGNORECASE,
        ).strip()
        if " is " in cleaned:
            left, right = cleaned.split(" is ", 1)
            return left.strip()[:80], right.strip()
        return "user_note", cleaned or text

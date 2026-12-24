"""Error Recovery System: retries transient failures and produces structured diagnostics."""

from __future__ import annotations

import time
import urllib.error
from typing import Any, Callable


class ErrorRecoverySystem:
    def __init__(self, max_retries: int = 2) -> None:
        self.max_retries = max_retries

    @staticmethod
    def is_transient(exc: Exception) -> bool:
        return isinstance(exc, (TimeoutError, ConnectionError, urllib.error.URLError))

    def execute_with_recovery(
        self,
        fn: Callable[[], dict[str, Any]],
        tool_name: str,
    ) -> tuple[bool, dict[str, Any] | None, str | None, int, str | None]:
        """
        Execute a tool callable with bounded retry for transient errors.
        Returns: (success, result, error_message, retry_count, recovery_note)
        """
        retries = 0
        last_error: Exception | None = None

        while retries <= self.max_retries:
            try:
                result = fn()
                note = (
                    f"Recovered on retry #{retries} after transient error."
                    if retries > 0
                    else None
                )
                return True, result, None, retries, note
            except Exception as exc:
                last_error = exc
                if self.is_transient(exc) and retries < self.max_retries:
                    retries += 1
                    time.sleep(0.15 * retries)
                    continue
                break

        err_msg = f"{type(last_error).__name__}: {last_error}" if last_error else "Unknown error"
        if isinstance(last_error, ValueError):
            recovery_note = f"Input validation error in '{tool_name}'. Please verify parameters and try again."
        elif isinstance(last_error, PermissionError):
            recovery_note = f"Blocked by permission manager for '{tool_name}'."
        elif retries > 0:
            recovery_note = f"Exhausted {retries} retry attempt(s) for transient failure in '{tool_name}'."
        else:
            recovery_note = f"Execution halted safely for '{tool_name}' without retrying non-transient error."

        return False, None, err_msg, retries, recovery_note

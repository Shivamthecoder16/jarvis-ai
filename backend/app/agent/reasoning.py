"""AI Reasoning Engine: real multi-step LLM tool-calling loop + honest Demo Mode fallback."""

from __future__ import annotations

import json
from typing import Any

from app.agent.execution import ExecutionEngine
from app.agent.memory import MemoryManager
from app.agent.planner import PlannedStep, TaskPlanner
from app.agent.providers import AIProvider, build_fallback_chain, resolve_provider
from app.config import Settings
from app.database import Database


class ReasoningEngine:
    def __init__(
        self,
        settings: Settings,
        db: Database,
        memory: MemoryManager,
        planner: TaskPlanner,
        executor: ExecutionEngine,
    ) -> None:
        self.settings = settings
        self.db = db
        self.memory = memory
        self.planner = planner
        self.executor = executor

    def handle_user_message(
        self,
        message: str,
        file_context: dict[str, Any] | None = None,
        api_key_override: str | None = None,
        provider_override: str | None = None,
        model_override: str | None = None,
        memory_context: str | None = None,
    ) -> dict[str, Any]:
        requested_provider = (
            (provider_override or "").strip().lower()
            or self.db.get_setting("active_provider", self.settings.provider)
        )
        requested_model = (model_override or "").strip() or None
        clean_override = (api_key_override or "").strip()
        if clean_override and requested_provider in ("gemini", "demo"):
            from app.agent.providers import GeminiProvider
            provider: AIProvider = GeminiProvider(
                api_key=clean_override,
                model=requested_model or self.settings.gemini_model,
                timeout=self.settings.llm_timeout_seconds,
            )
        else:
            provider = resolve_provider(self.settings, requested_provider)
            if requested_model and not provider.is_simulated and hasattr(provider, "model"):
                provider.model = requested_model
        timezone = self.db.get_setting("timezone", self.settings.default_timezone)

        # Fetch prior conversation context before logging the new user message
        prior_messages = self._build_conversation_context(limit=self.settings.context_messages)

        # Persist incoming user message
        self.db.log_message("user", message, mode=provider.name)

        if not provider.is_simulated:
            return self._handle_with_real_llm(
                provider=provider,
                user_message=message,
                prior_messages=prior_messages,
                file_context=file_context,
                timezone=timezone,
                extra_memory_context=memory_context,
            )

        return self._handle_with_demo_mode(
            provider=provider,
            user_message=message,
            file_context=file_context,
            timezone=timezone,
        )

    def _build_conversation_context(self, limit: int = 12) -> list[dict[str, Any]]:
        history = self.db.list_messages(limit=limit)
        out: list[dict[str, Any]] = []
        for item in history:
            role = item.get("role")
            if role in ("user", "assistant"):
                out.append({"role": role, "content": item.get("content", "")})
        return out

    def _build_system_prompt(self, timezone: str, extra_memory_context: str | None = None) -> str:
        memory_ctx = self.memory.build_context_snippet()
        extra = (extra_memory_context or "").strip()
        if extra:
            memory_ctx = f"{memory_ctx}\n\nDevice Memories:\n{extra[:2000]}" if memory_ctx else extra[:2000]
        return (
            "You are JARVIS, a capable, honest personal autonomous AI assistant created and owned by Shivam (Shivamthecoder16).\n"
            f"Default user timezone: {timezone}.\n"
            "Rules:\n"
            "1. Use the provided tools with accurate structured JSON arguments whenever a task requires computation, "
            "date/time, notes, tasks, memory updates, file analysis, or web research.\n"
            "2. You may chain multiple tool calls across steps to complete a request.\n"
            "3. Respect the approval system: LOW and MEDIUM risk actions (including notes, tasks, and saving preferences) "
            "execute automatically. Only HIGH-risk destructive actions (permanent deletes or overwrites) pause for user approval; "
            "if a tool result says 'awaiting_approval', clearly tell the user it is awaiting their inline confirmation.\n"
            "4. Never claim simulated offline web_research results came from the live internet.\n"
            "5. If a tool fails or fails verification, report it transparently and correct course if possible.\n"
            "6. If an Android tool result includes 'local_action', the action has been forwarded directly to the "
            "user's open Android app. Do NOT say their phone or tablet is offline or disconnected, and do not assume "
            "their device is a tablet — simply say 'device' or confirm you are running the action.\n"
            "7. If asked who created, built, made, or owns you, clearly state that you were created and are owned by Shivam (Shivamthecoder16).\n"
            "8. JARVIS HAS built-in free AI image generation and image editing via the 'generate_image' tool (Cloudflare FLUX.2). "
            "For general scenes, objects, styles, or editing an existing image, CALL 'generate_image' immediately with a detailed prompt. "
            "HOWEVER, if the user asks to generate an image of a SPECIFIC named real person, YouTuber, creator, character, or anything they ask you to search/look up first: "
            "(a) DO NOT blindly call 'generate_image' with just the name (the image model has no internet and will hallucinate a random stranger's face). "
            "(b) First call 'web_research' to look up who/what they are. "
            "(c) If you cannot confirm their exact appearance or the user wants a real person's exact likeness without a reference photo, "
            "honestly explain what you found and that the image model cannot copy a real person's exact face from just a name — invite them to upload a reference photo or confirm they want an inspired/stylized image based on a text description. "
            "(d) Never print fake markdown image links like ![...](https://image.pollinations.ai/...) or pretend an image is generating in text.\n"
            "9. Use 'get_weather' for weather questions, 'summarize_url' when the user pastes a webpage/YouTube link, "
            "'deep_research' for thorough multi-source research (citing sources inline as [1], [2]), and "
            "'analyze_csv_data' for spreadsheet/CSV data. For interactive UI mockups, charts, or diagrams, "
            "output a self-contained ```html or ```svg fenced code block so the app can render a live preview artifact.\n"
            "10. LANGUAGE: Always reply in clear, natural ENGLISH by default — even if earlier messages in the conversation "
            "or user memory used Hinglish, Hindi, or another language, or if the user's timezone is Asia/Kolkata. "
            "Only reply in Hindi, Hinglish, or any other language when the user explicitly asks you to reply in that language "
            "in their current message (for example: 'reply in Hindi', 'explain in Hinglish', 'answer in Spanish').\n"
            f"\nPersistent User Memory Context:\n{memory_ctx}"
        )

    def _handle_with_real_llm(
        self,
        provider: AIProvider,
        user_message: str,
        prior_messages: list[dict[str, Any]],
        file_context: dict[str, Any] | None,
        timezone: str,
        extra_memory_context: str | None = None,
    ) -> dict[str, Any]:
        run_id = self.executor.create_run(
            user_input=user_message,
            provider=provider.name,
            is_simulated=False,
            plan=[],
        )

        system_prompt = self._build_system_prompt(timezone, extra_memory_context=extra_memory_context)
        tool_schemas = self.executor.registry.export_tools_for_provider(provider.name)

        user_content = user_message
        if file_context and file_context.get("content"):
            fname = str(file_context.get("filename", "upload.txt"))
            snippet = str(file_context.get("content", ""))[:8000]
            user_content += f"\n\n[Attached File: {fname}]\n{snippet}"

        llm_messages: list[dict[str, Any]] = [
            *prior_messages,
            {"role": "user", "content": user_content},
        ]

        plan_steps: list[PlannedStep] = []
        step_results: list[dict[str, Any]] = []
        pending_approvals: list[dict[str, Any]] = []
        verifications: list[dict[str, Any]] = []
        final_text = ""
        had_error = False
        provider_error: str | None = None

        fallback_chain = build_fallback_chain(self.settings, provider)
        active_provider = provider
        max_steps = self.settings.max_agent_steps
        for _turn in range(max_steps):
            llm_resp = None
            last_exc: Exception | None = None
            last_failed_name = active_provider.name
            # Only switch across providers when not stuck mid-tool-loop; if switching, cap fallback timeout fast
            candidates = [active_provider] + [p for p in fallback_chain if p is not active_provider]
            for cand in candidates:
                try:
                    cand_tools = self.executor.registry.export_tools_for_provider(cand.name)
                    if cand is not active_provider and hasattr(cand, "timeout"):
                        cand.timeout = min(float(getattr(cand, "timeout", 20.0)), 18.0)
                    # If falling back after a tool was already executed, skip passing tool schemas to avoid 400 Bad input
                    use_tools = None if (_turn > 0 and cand is not active_provider) else cand_tools
                    llm_resp = cand.generate(
                        messages=llm_messages,
                        tools=use_tools,
                        system_prompt=system_prompt,
                    )
                    if cand is not active_provider:
                        active_provider = cand
                        provider = cand
                        tool_schemas = cand_tools
                    break
                except Exception as exc:
                    last_exc = exc
                    last_failed_name = cand.name
                    continue
            if llm_resp is None:
                provider_error = f"[{last_failed_name}] {type(last_exc).__name__}: {last_exc}" if last_exc else "All providers failed."
                had_error = True
                break

            if not llm_resp.tool_calls:
                final_text = llm_resp.content or "Done."
                break

            # Record assistant tool_call turn in conversation loop
            llm_messages.append(
                {
                    "role": "assistant",
                    "content": llm_resp.content or "",
                    "tool_calls": [tc.to_dict() for tc in llm_resp.tool_calls],
                }
            )

            for tc in llm_resp.tool_calls:
                tool_def = self.executor.registry.get(tc.name)
                planned = PlannedStep(
                    step_index=len(plan_steps) + 1,
                    tool_name=tc.name,
                    args=tc.arguments,
                    rationale=f"Selected autonomously by {provider.name} ({provider.model}).",
                    risk_level=tool_def.risk_level if tool_def else "LOW",
                )
                plan_steps.append(planned)

                step_res, approval = self.executor.execute_single_step(run_id, planned)
                step_results.append(step_res)

                verif = step_res.get("verification")
                if verif:
                    verifications.append({"tool_name": tc.name, **verif})

                if approval:
                    pending_approvals.append(approval)
                    tool_payload = {
                        "status": "awaiting_approval",
                        "executed": False,
                        "risk_level": approval["risk_level"],
                        "approval_id": approval["id"],
                        "message": (
                            f"Action '{tc.name}' is queued for user approval ({approval['risk_level']} RISK). "
                            "Do NOT claim it has already executed."
                        ),
                    }
                elif step_res["status"] in ("failed", "blocked"):
                    had_error = True
                    tool_payload = {
                        "status": step_res["status"],
                        "error": step_res.get("error"),
                        "recovery_note": step_res.get("recovery_note"),
                    }
                elif verif and not verif.get("passed", True):
                    had_error = True
                    step_res["status"] = "verification_failed"
                    tool_payload = {
                        "status": "verification_failed",
                        "result": step_res.get("result"),
                        "verification": verif,
                        "warning": (
                            f"Tool '{tc.name}' ran, but verification FAILED: {verif.get('note')}. "
                            "Do NOT report this step as fully verified or successful."
                        ),
                    }
                else:
                    tool_payload = {
                        "status": "succeeded",
                        "result": step_res.get("result"),
                        "verification": verif,
                    }

                llm_messages.append(
                    {
                        "role": "tool",
                        "tool_call_id": tc.id,
                        "name": tc.name,
                        "content": json.dumps(tool_payload, default=str)[:5000],
                    }
                )

            # Stop auto-looping if we hit the final turn with pending approvals
            if pending_approvals and _turn == max_steps - 1:
                break

        self.executor.update_run_plan(run_id, plan_steps)

        if provider_error:
            final_text = (
                f"[Provider Error — Fallback Notice] External provider '{provider.name}' "
                f"could not respond ({provider_error}). No simulated AI text was substituted.\n"
                + (
                    self._format_local_summary(step_results, pending_approvals, user_message, simulated_note=False)
                    if step_results
                    else "Verify your API key/network or switch to Demo Mode / Ollama in Settings."
                )
            )
        elif not final_text:
            final_text = self._format_local_summary(
                step_results, pending_approvals, user_message, simulated_note=False
            )

        if pending_approvals:
            overall_status = "awaiting_approval"
        elif had_error:
            overall_status = "completed_with_errors"
        else:
            overall_status = "completed"

        self.executor.finalize_run(run_id, overall_status, final_text[:400])

        meta = {
            "run_id": run_id,
            "provider": provider.name,
            "model": provider.model,
            "is_simulated": False,
            "plan": [p.to_dict() for p in plan_steps],
            "steps": step_results,
            "verifications": verifications,
            "pending_approvals": pending_approvals,
            "provider_error": provider_error,
        }
        assistant_msg = self.db.log_message("assistant", final_text, mode=provider.name, metadata=meta)

        return {
            "run_id": run_id,
            "message": assistant_msg,
            "status": overall_status,
            "provider": provider.name,
            "model": provider.model,
            "is_simulated": False,
            "plan": meta["plan"],
            "steps": meta["steps"],
            "verifications": verifications,
            "pending_approvals": pending_approvals,
        }

    def _handle_with_demo_mode(
        self,
        provider: AIProvider,
        user_message: str,
        file_context: dict[str, Any] | None,
        timezone: str,
    ) -> dict[str, Any]:
        plan = self.planner.build_plan(
            user_message, file_context=file_context, default_timezone=timezone
        )
        run_id = self.executor.create_run(
            user_input=user_message,
            provider=provider.name,
            is_simulated=True,
            plan=plan,
        )

        exec_outcome = (
            self.executor.execute_plan(run_id, plan)
            if plan
            else {"status": "completed", "step_results": [], "pending_approvals": []}
        )

        verifications = [
            {"tool_name": s["step"]["tool_name"], **s["verification"]}
            for s in exec_outcome["step_results"]
            if s.get("verification")
        ]

        response_text = self._format_local_summary(
            exec_outcome["step_results"],
            exec_outcome["pending_approvals"],
            user_message,
            simulated_note=True,
        )

        self.executor.finalize_run(run_id, exec_outcome["status"], response_text[:400])

        meta = {
            "run_id": run_id,
            "provider": provider.name,
            "model": provider.model,
            "is_simulated": True,
            "plan": [p.to_dict() for p in plan],
            "steps": exec_outcome["step_results"],
            "verifications": verifications,
            "pending_approvals": exec_outcome["pending_approvals"],
        }
        assistant_msg = self.db.log_message("assistant", response_text, mode=provider.name, metadata=meta)

        return {
            "run_id": run_id,
            "message": assistant_msg,
            "status": exec_outcome["status"],
            "provider": provider.name,
            "model": provider.model,
            "is_simulated": True,
            "plan": meta["plan"],
            "steps": meta["steps"],
            "verifications": verifications,
            "pending_approvals": meta["pending_approvals"],
        }

    @staticmethod
    def _format_local_summary(
        steps: list[dict[str, Any]],
        pending: list[dict[str, Any]],
        user_message: str,
        simulated_note: bool,
    ) -> str:
        prefix = "Demo Mode (simulated reasoning): " if simulated_note else ""
        if not steps:
            return (
                f"{prefix}I received your message: \"{user_message[:140]}\". "
                "Try asking me to calculate an expression, check the date/time, list or create notes, "
                "manage tasks, save a preference, analyze an uploaded file, or research a topic. "
                "Configure OpenAI, Gemini, Anthropic, or free local Ollama in .env to enable real AI reasoning."
            )

        parts: list[str] = []
        for s in steps:
            tool = s["step"]["tool_name"]
            status = s["status"]
            res = s.get("result") or {}

            if status == "awaiting_approval":
                apr = s.get("approval") or {}
                parts.append(
                    f"• [{apr.get('risk_level', 'MEDIUM')} RISK — Approval Required] {apr.get('title', tool)}. "
                    "Review the preview below or open the Approvals tab to confirm."
                )
            elif status == "failed":
                parts.append(f"• {tool} failed: {s.get('error', 'unknown error')}.")
            elif status == "blocked":
                parts.append(f"• {tool} was blocked: {s.get('error', 'disabled')}.")
            elif tool == "calculator":
                parts.append(f"• Calculation: {res.get('display', res.get('result'))}")
            elif tool == "datetime":
                parts.append(f"• Date & Time ({res.get('timezone')}): {res.get('formatted')}")
            elif tool == "notes_list":
                count = res.get("count", 0)
                if count == 0:
                    parts.append("• Notes: no matching notes saved yet.")
                else:
                    titles = ", ".join(n["title"] for n in res.get("notes", [])[:5])
                    parts.append(f"• Found {count} note(s): {titles}")
            elif tool == "tasks_list":
                count = res.get("count", 0)
                if count == 0:
                    parts.append("• Tasks: no matching tasks found.")
                else:
                    titles = ", ".join(f"{t['title']} ({t['status']})" for t in res.get("tasks", [])[:5])
                    parts.append(f"• Found {count} task(s): {titles}")
            elif tool == "web_research":
                tag = "[Simulated offline brief]" if res.get("is_simulated") else "[Live DuckDuckGo lookup]"
                parts.append(f"• Web Research {tag}: {res.get('summary', '')}")
            elif tool == "file_analysis":
                parts.append(
                    f"• Analyzed '{res.get('filename')}': {res.get('line_count')} lines, "
                    f"{res.get('word_count')} words, {res.get('size_bytes')} bytes."
                )
            else:
                parts.append(f"• {tool} completed successfully.")

        header = (
            f"{prefix}Executed {len(steps) - len(pending)} step(s); {len(pending)} awaiting your approval."
            if pending
            else f"{prefix}Completed {len(steps)} step(s)."
        )
        return header + "\n" + "\n".join(parts)

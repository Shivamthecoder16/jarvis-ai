"""FastAPI application entry point for JARVIS AI."""

from __future__ import annotations

from pathlib import Path
from typing import Any

from fastapi import FastAPI, File, Header, HTTPException, Query, Request, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles

from app.agent.execution import ExecutionEngine
from app.agent.memory import MemoryManager
from app.agent.permissions import PermissionManager
from app.agent.planner import TaskPlanner
from app.agent.reasoning import ReasoningEngine
from app.agent.recovery import ErrorRecoverySystem
from app.config import Settings, settings as default_settings
from app.database import Database
from app.models import (
    ApprovalDecisionRequest,
    ChatRequest,
    MemoryCreateRequest,
    MemoryUpdateRequest,
    NoteCreateRequest,
    NoteUpdateRequest,
    SettingsUpdateRequest,
    TaskCreateRequest,
    TaskUpdateRequest,
    ToolTestRequest,
    ToolToggleRequest,
)
from app.tools import build_default_registry
from app.tools.file_analysis import analyze_file_content
from app.tools.notes import NotesService
from app.tools.tasks import TasksService


def create_app(app_settings: Settings | None = None, db_path: str | None = None) -> FastAPI:
    cfg = app_settings or default_settings
    db = Database(db_path or cfg.db_path)

    from app.devices import DeviceManager, build_devices_router
    from app.agent.agent_engine import AutonomousAgentEngine
    from app.auth import MultiUserService, build_auth_router

    device_manager = DeviceManager(db)
    notes_service = NotesService(db)
    tasks_service = TasksService(db)
    memory = MemoryManager(db)
    registry = build_default_registry(db, notes_service, tasks_service, memory, device_manager=device_manager)
    permissions = PermissionManager(db)
    recovery = ErrorRecoverySystem(max_retries=cfg.max_retries)
    planner = TaskPlanner()
    executor = ExecutionEngine(db, registry, permissions, recovery)
    reasoning = ReasoningEngine(cfg, db, memory, planner, executor)

    app = FastAPI(title="JARVIS AI API", version="1.0.0")

    app.add_middleware(
        CORSMiddleware,
        allow_origins=cfg.cors_origins,
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    from app.security_middleware import (
        DailyFreeQuotaTracker,
        PublicSecurityMiddleware,
        SlidingWindowRateLimiter,
        client_ip_from_request,
    )
    public_limiter = SlidingWindowRateLimiter()
    daily_quota = DailyFreeQuotaTracker()
    app.add_middleware(PublicSecurityMiddleware, limiter=public_limiter, daily_quota=daily_quota)
    app.state.rate_limiter = public_limiter
    app.state.daily_quota = daily_quota

    agent_engine = AutonomousAgentEngine(db, executor)
    multi_user = MultiUserService(db)
    from app.rag import RAGStore
    rag_store = RAGStore(db, gemini_api_key=getattr(cfg, "gemini_api_key", "") or "")

    # Expose services on app.state for testing and extensibility
    app.state.db = db
    app.state.registry = registry
    app.state.device_manager = device_manager
    app.state.permissions = permissions
    app.state.memory = memory
    app.state.notes = notes_service
    app.state.tasks = tasks_service
    app.state.executor = executor
    app.state.reasoning = reasoning
    app.state.settings = cfg
    app.state.devices = device_manager
    app.state.agent_engine = agent_engine
    app.state.multi_user = multi_user
    app.state.rag = rag_store

    app.include_router(build_devices_router(device_manager))
    app.include_router(build_auth_router(multi_user))

    from app.admin import AdminService, build_admin_router
    admin_service = AdminService(db, cfg, multi_user, device_manager, registry)
    app.state.admin_service = admin_service
    app.include_router(build_admin_router(admin_service, multi_user))

    @app.middleware("http")
    async def record_usage_middleware(request: Request, call_next: Any) -> Any:
        import time as _time
        path = request.url.path
        track = path.startswith("/api/") and not path.startswith(("/api/ping", "/api/health", "/api/admin/"))
        t0 = _time.monotonic()
        resp = await call_next(request)
        if track:
            latency_ms = (_time.monotonic() - t0) * 1000.0
            is_ai_route = path.startswith(("/api/chat", "/api/agent/step", "/api/vision/analyze", "/api/media/generate"))
            db.log_usage(
                method=request.method,
                route=path,
                status_code=getattr(resp, "status_code", 200),
                latency_ms=latency_ms,
                provider=cfg.provider if is_ai_route else "",
                model=cfg.gemini_model if is_ai_route else "",
            )
        return resp

    @app.get("/admin")
    def admin_panel() -> FileResponse:
        admin_html = Path(__file__).resolve().parent / "static" / "admin.html"
        return FileResponse(
            admin_html,
            media_type="text/html",
            headers={"Cache-Control": "no-store, no-cache, must-revalidate, max-age=0"},
        )

    @app.get("/api/quota")
    def get_daily_quota(request: Request) -> dict[str, Any]:
        return daily_quota.status(client_ip_from_request(request))

    @app.get("/api/ping")
    def ping() -> dict[str, Any]:
        return {"status": "ok", "pong": True}

    @app.get("/api/health")
    def health() -> dict[str, str]:
        return {"status": "ok", "service": "jarvis-ai"}

    from app.agent.screen_loop import ScreenLoopPlanner
    screen_planner = ScreenLoopPlanner(cfg)
    app.state.screen_planner = screen_planner

    @app.post("/api/agent/step")
    def agent_screen_step(
        payload: dict[str, Any],
        x_gemini_api_key: str | None = Header(default=None, alias="X-Gemini-API-Key"),
    ) -> dict[str, Any]:
        api_key_override = x_gemini_api_key.strip() if (cfg.allow_byok_header and x_gemini_api_key) else None
        mem_ctx = memory.build_context_snippet()
        return screen_planner.plan_next_step(
            goal=str(payload.get("goal", "")),
            current_package=str(payload.get("current_package", "")),
            ui_elements=payload.get("ui_elements") if isinstance(payload.get("ui_elements"), list) else [],
            history=payload.get("history") if isinstance(payload.get("history"), list) else [],
            step_index=int(payload.get("step_index", 0) or 0),
            max_steps=min(max(int(payload.get("max_steps", 8) or 8), 1), 15),
            memory_context=str(payload.get("memory_context", "") or mem_ctx),
            api_key_override=api_key_override,
            provider_override=payload.get("provider"),
            model_override=payload.get("model"),
        )

    @app.get("/api/status")
    def status() -> dict[str, Any]:
        requested = db.get_setting("active_provider", cfg.provider)
        prov = cfg.active_provider_status(requested)
        pending_count = len(permissions.list_approvals(status="pending"))
        mem_overview = memory.get_overview()
        return {
            "provider": prov,
            "pending_approvals": pending_count,
            "tools_total": len(registry.list_tools()),
            "tools_enabled": sum(1 for t in registry.list_tools() if t["enabled"]),
            "memory_counts": {
                "preferences": len(mem_overview["preferences"]),
                "summaries": len(mem_overview["summaries"]),
                "notes": len(mem_overview["notes"]),
                "completed_tasks": len(mem_overview["completed_tasks"]),
            },
            "providers_configured": {
                "demo": True,
                "openai": cfg.has_openai_key(),
                "gemini": cfg.has_gemini_key(),
                "anthropic": cfg.has_anthropic_key(),
                "ollama": cfg.has_ollama_model(),
            },
            "timezone": db.get_setting("timezone", cfg.default_timezone),
        }

    @app.get("/api/models")
    def list_models() -> dict[str, Any]:
        """Dynamic provider-independent model catalog with honest server-side availability."""
        gemini_ready = cfg.has_gemini_key() or cfg.allow_byok_header
        openai_ready = cfg.has_openai_key()
        anthropic_ready = cfg.has_anthropic_key()
        ollama_ready = cfg.has_ollama_model()
        models = [
            {
                "id": cfg.gemini_model,
                "provider": "gemini",
                "display_name": f"Gemini ({cfg.gemini_model})",
                "category": "fast",
                "description": "Low-latency multimodal & tool-calling model.",
                "available": gemini_ready,
                "requires_client_key": (not cfg.has_gemini_key()) and cfg.allow_byok_header,
                "is_simulated": False,
            },
            {
                "id": "gemini-2.5-pro",
                "provider": "gemini",
                "display_name": "Gemini 2.5 Pro",
                "category": "reasoning",
                "description": "Deep reasoning and multi-step planning.",
                "available": gemini_ready,
                "requires_client_key": (not cfg.has_gemini_key()) and cfg.allow_byok_header,
                "is_simulated": False,
            },
            {
                "id": cfg.openai_model,
                "provider": "openai",
                "display_name": f"OpenAI ({cfg.openai_model})",
                "category": "fast",
                "description": "Balanced speed and structured tool calling.",
                "available": openai_ready,
                "requires_client_key": False,
                "is_simulated": False,
            },
            {
                "id": "gpt-4o",
                "provider": "openai",
                "display_name": "GPT-4o",
                "category": "coding",
                "description": "Strong coding, analysis, and multimodal reasoning.",
                "available": openai_ready,
                "requires_client_key": False,
                "is_simulated": False,
            },
            {
                "id": cfg.anthropic_model,
                "provider": "anthropic",
                "display_name": f"Claude ({cfg.anthropic_model})",
                "category": "coding",
                "description": "High-accuracy coding and long-context reasoning.",
                "available": anthropic_ready,
                "requires_client_key": False,
                "is_simulated": False,
            },
            {
                "id": cfg.ollama_model or "llama3.1",
                "provider": "ollama",
                "display_name": f"Ollama Local ({cfg.ollama_model or 'not configured'})",
                "category": "fast",
                "description": "Self-hosted local model via OLLAMA_BASE_URL.",
                "available": ollama_ready,
                "requires_client_key": False,
                "is_simulated": False,
            },
            {
                "id": "jarvis-demo-planner-v1",
                "provider": "demo",
                "display_name": "Demo Mode (Simulated)",
                "category": "fast",
                "description": "Deterministic local tool planner (not a live LLM).",
                "available": True,
                "requires_client_key": False,
                "is_simulated": True,
            },
        ]
        return {"models": models, "active_provider": db.get_setting("active_provider", cfg.provider)}

    # --- Chat & Messages ---
    @app.get("/api/messages")
    def list_messages(limit: int = Query(default=100, ge=1, le=500)) -> dict[str, Any]:
        return {"messages": db.list_messages(limit=limit)}

    @app.delete("/api/messages")
    def clear_messages(confirm_high_risk: bool = Query(default=False)) -> dict[str, Any]:
        if not confirm_high_risk:
            raise HTTPException(
                status_code=403,
                detail="HIGH RISK clear blocked: explicit confirm_high_risk=true required.",
            )
        with db.connect() as conn:
            if getattr(db, "_json_conn", None) is not None:
                db._json_conn._data["messages"] = []  # type: ignore[union-attr]
            else:
                conn.execute("DELETE FROM messages")
        return {"cleared": True}

    @app.post("/api/chat")
    def chat(
        payload: ChatRequest,
        x_gemini_api_key: str | None = Header(default=None, alias="X-Gemini-API-Key"),
    ) -> dict[str, Any]:
        override_key = x_gemini_api_key if cfg.allow_byok_header else None
        rag_ctx = rag_store.build_context_snippet(payload.message)
        merged_mem = "\n\n".join(p for p in [payload.memory_context or "", rag_ctx] if p.strip())
        return reasoning.handle_user_message(
            payload.message,
            file_context=payload.file_context,
            api_key_override=override_key,
            provider_override=payload.provider,
            model_override=payload.model,
            memory_context=merged_mem,
        )

    @app.post("/api/providers/test")
    def test_provider(
        x_gemini_api_key: str | None = Header(default=None, alias="X-Gemini-API-Key"),
    ) -> dict[str, Any]:
        from app.agent.providers import GeminiProvider
        if x_gemini_api_key and not cfg.allow_byok_header:
            raise HTTPException(
                status_code=403,
                detail="Client-supplied API key headers are disabled. Configure GEMINI_API_KEY server-side in .env.",
            )
        key = (cfg.gemini_api_key if not cfg.allow_byok_header else (x_gemini_api_key or cfg.gemini_api_key)).strip()
        if not key:
            raise HTTPException(status_code=400, detail="No server-side GEMINI_API_KEY configured.")
        provider = GeminiProvider(api_key=key, model=cfg.gemini_model, timeout=15.0)
        try:
            resp = provider.generate(
                messages=[{"role": "user", "content": "Reply with exactly: OK"}],
                tools=None,
                system_prompt="You are a connectivity check. Reply concisely.",
            )
            return {"ok": True, "provider": "gemini", "model": cfg.gemini_model, "reply": resp.content[:120]}
        except Exception as exc:
            raise HTTPException(status_code=400, detail=f"Gemini test failed ({type(exc).__name__}): {exc}") from exc

    @app.post("/api/memory/summarize-conversation")
    def summarize_conversation(limit: int = Query(default=12, ge=2, le=50)) -> dict[str, Any]:
        try:
            item = memory.summarize_recent_messages(limit=limit)
            return {"memory": item}
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    # --- Timeline & Runs ---
    @app.get("/api/runs")
    def list_runs(limit: int = Query(default=30, ge=1, le=200)) -> dict[str, Any]:
        return {"runs": executor.list_runs(limit=limit)}

    @app.get("/api/timeline")
    def timeline(limit: int = Query(default=80, ge=1, le=300)) -> dict[str, Any]:
        return {"events": executor.get_timeline(limit=limit)}

    # --- Approvals ---
    @app.get("/api/approvals")
    def list_approvals(status_filter: str | None = Query(default=None, alias="status")) -> dict[str, Any]:
        return {"approvals": permissions.list_approvals(status=status_filter)}

    @app.post("/api/approvals/{approval_id}/decide")
    def decide_approval(approval_id: str, payload: ApprovalDecisionRequest) -> dict[str, Any]:
        try:
            updated = executor.resolve_approval(
                approval_id=approval_id,
                decision=payload.decision,
                confirm_high_risk=payload.confirm_high_risk,
                note=payload.note,
            )
            return {"approval": updated}
        except PermissionError as exc:
            raise HTTPException(status_code=403, detail=str(exc)) from exc
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    # --- Memory ---
    @app.get("/api/memory")
    def get_memory_overview() -> dict[str, Any]:
        return memory.get_overview()

    @app.post("/api/memory")
    def create_memory(payload: MemoryCreateRequest) -> dict[str, Any]:
        try:
            item = memory.save_memory(payload.category, payload.key, payload.value, source=payload.source)
            return {"memory": item}
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.put("/api/memory/{memory_id}")
    def update_memory(memory_id: str, payload: MemoryUpdateRequest) -> dict[str, Any]:
        try:
            item = memory.update_memory(memory_id, key=payload.key, value=payload.value)
            return {"memory": item}
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.delete("/api/memory/{memory_id}")
    def delete_memory(memory_id: str, confirm_high_risk: bool = Query(default=False)) -> dict[str, Any]:
        if not confirm_high_risk:
            raise HTTPException(
                status_code=403,
                detail="HIGH RISK deletion blocked: explicit confirm_high_risk=true required.",
            )
        try:
            return memory.delete_memory(memory_id)
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    # --- Notes ---
    @app.get("/api/notes")
    def list_notes(query: str = Query(default="")) -> dict[str, Any]:
        return notes_service.list_notes(query=query)

    @app.post("/api/notes")
    def create_note(payload: NoteCreateRequest) -> dict[str, Any]:
        try:
            return {"note": notes_service.create_note(payload.title, payload.content, payload.tags)}
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.put("/api/notes/{note_id}")
    def update_note(note_id: str, payload: NoteUpdateRequest) -> dict[str, Any]:
        try:
            return {"note": notes_service.update_note(note_id, payload.title, payload.content, payload.tags)}
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.delete("/api/notes/{note_id}")
    def delete_note(note_id: str, confirm_high_risk: bool = Query(default=False)) -> dict[str, Any]:
        if not confirm_high_risk:
            raise HTTPException(
                status_code=403,
                detail="HIGH RISK deletion blocked: explicit confirm_high_risk=true required.",
            )
        try:
            return notes_service.delete_note(note_id)
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    # --- Tasks ---
    @app.get("/api/tasks")
    def list_tasks(status_filter: str | None = Query(default=None, alias="status")) -> dict[str, Any]:
        return tasks_service.list_tasks(status=status_filter)

    @app.post("/api/tasks")
    def create_task(payload: TaskCreateRequest) -> dict[str, Any]:
        try:
            return {
                "task": tasks_service.create_task(
                    payload.title, payload.description, payload.priority, payload.due_date
                )
            }
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.put("/api/tasks/{task_id}")
    def update_task(task_id: str, payload: TaskUpdateRequest) -> dict[str, Any]:
        try:
            return {
                "task": tasks_service.update_task(
                    task_id,
                    title=payload.title,
                    description=payload.description,
                    priority=payload.priority,
                    due_date=payload.due_date,
                    status=payload.status,
                )
            }
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.delete("/api/tasks/{task_id}")
    def delete_task(task_id: str, confirm_high_risk: bool = Query(default=False)) -> dict[str, Any]:
        if not confirm_high_risk:
            raise HTTPException(
                status_code=403,
                detail="HIGH RISK deletion blocked: explicit confirm_high_risk=true required.",
            )
        try:
            return tasks_service.delete_task(task_id)
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    # --- Tools ---
    @app.get("/api/tools")
    def list_tools() -> dict[str, Any]:
        return {"tools": registry.list_tools()}

    @app.put("/api/tools/{tool_name}/toggle")
    def toggle_tool(tool_name: str, payload: ToolToggleRequest) -> dict[str, Any]:
        if not registry.set_enabled(tool_name, payload.enabled):
            raise HTTPException(status_code=404, detail=f"Tool '{tool_name}' not found.")
        return {"tool_name": tool_name, "enabled": payload.enabled}

    @app.post("/api/tools/{tool_name}/test")
    def test_tool(tool_name: str, payload: ToolTestRequest) -> dict[str, Any]:
        try:
            return executor.execute_direct_tool_with_policy(
                tool_name=tool_name,
                args=payload.args,
                confirm_high_risk=payload.confirm_high_risk,
            )
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        except RuntimeError as exc:
            raise HTTPException(status_code=403, detail=str(exc)) from exc

    # --- File Upload Analysis ---
    @app.post("/api/files/analyze")
    async def analyze_upload(file: UploadFile = File(...)) -> dict[str, Any]:
        from app.tools.file_analysis import extract_pdf_text_bytes
        raw = await file.read()
        max_bytes = max(cfg.max_file_bytes, 5 * 1024 * 1024)
        if len(raw) > max_bytes:
            raise HTTPException(status_code=413, detail=f"File exceeds size limit ({max_bytes} bytes).")
        fname = file.filename or "upload.txt"
        is_pdf = fname.lower().endswith(".pdf") or (raw[:4] == b"%PDF")
        page_count: int | None = None
        if is_pdf:
            try:
                content, page_count = extract_pdf_text_bytes(raw)
            except ValueError as exc:
                raise HTTPException(status_code=400, detail=str(exc)) from exc
        else:
            try:
                content = raw.decode("utf-8")
            except UnicodeDecodeError as exc:
                raise HTTPException(status_code=400, detail="Only UTF-8 text/data/code or PDF files are supported.") from exc
        try:
            result = analyze_file_content(fname, content)
            if page_count is not None:
                result["page_count"] = page_count
            result["content_preview_raw"] = content[:16000]
            return {"analysis": result}
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    # --- Settings ---
    @app.get("/api/settings")
    def get_settings() -> dict[str, Any]:
        raw = db.get_all_settings()
        active = cfg.active_provider_status(raw.get("active_provider", cfg.provider))
        return {
            "settings": {
                "active_provider": raw.get("active_provider", "demo"),
                "voice_enabled": raw.get("voice_enabled", "true") == "true",
                "auto_speak": raw.get("auto_speak", "false") == "true",
                "timezone": raw.get("timezone", cfg.default_timezone),
            },
            "provider_status": active,
            "env_keys_configured": {
                "OPENAI_API_KEY": cfg.has_openai_key(),
                "GEMINI_API_KEY": cfg.has_gemini_key(),
                "ANTHROPIC_API_KEY": cfg.has_anthropic_key(),
                "OLLAMA_MODEL": cfg.has_ollama_model(),
            },
            "models": {
                "demo": "jarvis-demo-planner-v1",
                "openai": cfg.openai_model,
                "gemini": cfg.gemini_model,
                "anthropic": cfg.anthropic_model,
                "ollama": cfg.ollama_model or "(not configured)",
            },
            "allow_byok_header": cfg.allow_byok_header,
        }

    @app.put("/api/settings")
    def update_settings(payload: SettingsUpdateRequest) -> dict[str, Any]:
        if payload.active_provider is not None:
            db.set_setting("active_provider", payload.active_provider)
        if payload.voice_enabled is not None:
            db.set_setting("voice_enabled", "true" if payload.voice_enabled else "false")
        if payload.auto_speak is not None:
            db.set_setting("auto_speak", "true" if payload.auto_speak else "false")
        if payload.timezone is not None:
            db.set_setting("timezone", payload.timezone)
        return get_settings()

    # --- Phase 2A: Autonomous Goals, Stop, Routing, and SSE Streaming ---
    @app.get("/api/agent/goals")
    def list_agent_goals(limit: int = Query(default=30, ge=1, le=100)) -> dict[str, Any]:
        goals = agent_engine.list_goals(limit=limit)
        return {"count": len(goals), "goals": goals}

    @app.post("/api/agent/goals")
    def create_agent_goal(payload: dict[str, Any]) -> dict[str, Any]:
        try:
            goal = agent_engine.create_goal(
                goal=str(payload.get("goal") or ""),
                steps=payload.get("steps"),
                model_route=str(payload.get("model_route") or "auto"),
                max_steps=int(payload.get("max_steps") or 10),
            )
            return {"goal": goal}
        except PermissionError as exc:
            raise HTTPException(status_code=403, detail=str(exc)) from exc
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.get("/api/agent/goals/{goal_id}")
    def get_agent_goal(goal_id: str) -> dict[str, Any]:
        goal = agent_engine.get_goal(goal_id)
        if not goal:
            raise HTTPException(status_code=404, detail=f"Goal '{goal_id}' not found.")
        return {"goal": goal}

    @app.post("/api/agent/goals/{goal_id}/step")
    def step_agent_goal(goal_id: str) -> dict[str, Any]:
        try:
            return {"goal": agent_engine.execute_next_step(goal_id)}
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.post("/api/agent/goals/{goal_id}/stop")
    def stop_agent_goal(goal_id: str) -> dict[str, Any]:
        try:
            return {"goal": agent_engine.stop_goal(goal_id), "stopped": True}
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.post("/api/agent/goals/{goal_id}/replan")
    def replan_agent_goal(goal_id: str) -> dict[str, Any]:
        try:
            return {"goal": agent_engine.replan_goal(goal_id)}
        except PermissionError as exc:
            raise HTTPException(status_code=403, detail=str(exc)) from exc
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.post("/api/runs/{run_id}/stop")
    def stop_run(run_id: str) -> dict[str, Any]:
        try:
            return agent_engine.stop_run(run_id)
        except ValueError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc

    @app.get("/api/routing")
    def get_model_routing() -> dict[str, Any]:
        return agent_engine.resolve_model_route()

    @app.put("/api/routing")
    def update_model_routing(payload: dict[str, Any]) -> dict[str, Any]:
        try:
            return agent_engine.set_model_route(str(payload.get("route") or "auto"))
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.post("/api/chat/stream")
    def chat_stream(
        payload: ChatRequest,
        x_gemini_api_key: str | None = Header(default=None, alias="X-Gemini-API-Key"),
    ) -> Any:
        import json as _json
        from fastapi.responses import StreamingResponse

        override_key = x_gemini_api_key if cfg.allow_byok_header else None

        def _events():
            yield f"data: {_json.dumps({'type': 'status', 'message': 'Thinking...'})}\n\n"
            try:
                rag_ctx = rag_store.build_context_snippet(payload.message)
                merged_mem = "\n\n".join(p for p in [payload.memory_context or "", rag_ctx] if p.strip())
                result = reasoning.handle_user_message(
                    payload.message,
                    file_context=payload.file_context,
                    api_key_override=override_key,
                    provider_override=payload.provider,
                    model_override=payload.model,
                    memory_context=merged_mem,
                )
            except Exception as exc:
                yield f"data: {_json.dumps({'type': 'error', 'message': f'{type(exc).__name__}: {exc}'})}\n\n"
                return
            plan = result.get("plan") or []
            if plan:
                yield f"data: {_json.dumps({'type': 'plan', 'steps': plan})}\n\n"
            # Forward any local Android actions so the open app executes them directly without pairing
            seen_actions: set[str] = set()
            def _collect_local_actions(obj: Any) -> list[dict[str, Any]]:
                found: list[dict[str, Any]] = []
                if isinstance(obj, dict):
                    la = obj.get("local_action")
                    if isinstance(la, dict) and la.get("type"):
                        cid = str(la.get("command_id") or "")
                        if cid not in seen_actions:
                            seen_actions.add(cid)
                            found.append(la)
                    for v in obj.values():
                        found.extend(_collect_local_actions(v))
                elif isinstance(obj, list):
                    for item in obj:
                        found.extend(_collect_local_actions(item))
                return found
            for la in _collect_local_actions(result):
                yield f"data: {_json.dumps({'type': 'device_action', 'action': la})}\n\n"
            # Forward native LLM image_action calls so Android generates/edits the real image
            seen_img: set[str] = set()
            def _collect_image_actions(obj: Any) -> list[dict[str, Any]]:
                found: list[dict[str, Any]] = []
                if isinstance(obj, dict):
                    ia = obj.get("image_action")
                    if isinstance(ia, dict) and ia.get("prompt"):
                        key = str(ia.get("prompt"))
                        if key not in seen_img:
                            seen_img.add(key)
                            found.append(ia)
                    for v in obj.values():
                        found.extend(_collect_image_actions(v))
                elif isinstance(obj, list):
                    for item in obj:
                        found.extend(_collect_image_actions(item))
                return found
            for ia in _collect_image_actions(result):
                yield f"data: {_json.dumps({'type': 'image_action', 'action': ia})}\n\n"
            # Collect clickable source chips from web_research tool results
            collected_sources: list[dict[str, str]] = []
            seen_urls: set[str] = set()
            def _collect_sources(obj: Any) -> None:
                if isinstance(obj, dict):
                    for s_key in ("sources", "results"):
                        arr = obj.get(s_key)
                        if isinstance(arr, list):
                            for item in arr:
                                if isinstance(item, dict):
                                    url = str(item.get("url") or item.get("link") or "").strip()
                                    if url.startswith(("http://", "https://")) and url not in seen_urls:
                                        seen_urls.add(url)
                                        title = str(item.get("title") or item.get("name") or url).strip()[:80]
                                        collected_sources.append({"title": title, "url": url})
                    for v in obj.values():
                        _collect_sources(v)
                elif isinstance(obj, list):
                    for item in obj:
                        _collect_sources(item)
            _collect_sources(result)
            if collected_sources:
                yield f"data: {_json.dumps({'type': 'sources', 'sources': collected_sources[:8]})}\n\n"
            msg_obj = result.get("message") or {}
            reply = str(msg_obj.get("content") or result.get("reply") or "").strip()
            if reply:
                for i in range(0, len(reply), 48):
                    yield f"data: {_json.dumps({'type': 'token', 'delta': reply[i:i+48]})}\n\n"
            result_with_reply = {**result, "reply": reply, "sources": collected_sources[:8]}
            yield f"data: {_json.dumps({'type': 'done', 'result': result_with_reply})}\n\n"

        return StreamingResponse(_events(), media_type="text/event-stream")

    # --- Phase 2C: Storage Status & Unified Searchable Memory/History ---
    from app.storage_adapter import resolve_storage_adapter, search_memory_and_history
    from app.tools.docs_agent import SafeFileAgent, fetch_webpage_safe
    from app.agent.multimodal import analyze_image_metadata_or_unavailable
    from app.agent.media_providers import MediaGenerationService

    storage_adapter = resolve_storage_adapter(db)
    docs_root = (Path(db.db_path).parent / "docs_sandbox") if db.db_path != ":memory:" else Path("/tmp/jarvis_docs_sandbox")
    file_agent = SafeFileAgent(docs_root)
    media_service = MediaGenerationService()
    app.state.storage_adapter = storage_adapter
    app.state.file_agent = file_agent
    app.state.media_service = media_service

    @app.get("/api/storage/status")
    def get_storage_status() -> dict[str, Any]:
        return storage_adapter.status()

    @app.get("/api/memory/search")
    def unified_memory_search(q: str = Query(default=""), limit: int = Query(default=25, ge=1, le=100)) -> dict[str, Any]:
        return search_memory_and_history(db, q, limit=limit)

    # --- Phase 3A: Safe File Agent & SSRF-protected Web Fetch ---
    @app.post("/api/docs/create")
    def docs_create(payload: dict[str, Any]) -> dict[str, Any]:
        try:
            return file_agent.create_document(
                rel_path=str(payload.get("path") or ""),
                content=str(payload.get("content") or ""),
                overwrite=bool(payload.get("overwrite", False)),
            )
        except PermissionError as exc:
            raise HTTPException(status_code=403, detail=str(exc)) from exc
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.get("/api/docs/read")
    def docs_read(path: str = Query(...)) -> dict[str, Any]:
        try:
            return file_agent.read_document(path)
        except FileNotFoundError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.get("/api/docs/search")
    def docs_search(q: str = Query(default=""), limit: int = Query(default=20, ge=1, le=100)) -> dict[str, Any]:
        return file_agent.search_documents(q, limit=limit)

    @app.post("/api/web/fetch")
    def web_fetch(payload: dict[str, Any]) -> dict[str, Any]:
        try:
            return fetch_webpage_safe(str(payload.get("url") or ""))
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    # --- Phase 3B / Phase 4: Multimodal Vision, Image & Video Generation ---
    @app.post("/api/vision/analyze")
    def vision_analyze(
        payload: dict[str, Any],
        x_gemini_api_key: str | None = Header(default=None, alias="X-Gemini-API-Key"),
    ) -> dict[str, Any]:
        from app.agent.multimodal import analyze_image_with_gemini
        override_key = x_gemini_api_key.strip() if (cfg.allow_byok_header and x_gemini_api_key) else ""
        active_key = override_key or (cfg.gemini_api_key or "").strip()
        try:
            return analyze_image_with_gemini(
                image_base64=str(payload.get("image_base64") or ""),
                mime_type=str(payload.get("mime_type") or "image/png"),
                prompt=str(payload.get("prompt") or ""),
                api_key=active_key,
                model=str(payload.get("model") or cfg.gemini_model or "gemini-2.5-flash"),
                timeout=cfg.llm_timeout_seconds,
            )
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.get("/api/media/capabilities")
    def media_capabilities() -> dict[str, Any]:
        return media_service.capabilities()

    @app.post("/api/media/generate")
    def media_generate(
        payload: dict[str, Any],
        request: Request,
        x_gemini_api_key: str | None = Header(default=None, alias="X-Gemini-API-Key"),
    ) -> dict[str, Any]:
        from app.rate_limit import check_ai_rate_limit
        client_ip = (request.headers.get("x-forwarded-for") or "").split(",")[0].strip() or (
            request.client.host if request.client else "unknown"
        )
        allowed, retry_after = check_ai_rate_limit(client_ip, kind="image")
        if not allowed:
            raise HTTPException(
                status_code=429,
                detail=f"Image rate limit reached. Please retry in {retry_after}s.",
            )
        override_key = x_gemini_api_key.strip() if (cfg.allow_byok_header and x_gemini_api_key) else ""
        active_key = override_key or (cfg.gemini_api_key or "").strip()
        try:
            return media_service.generate_image(
                prompt=str(payload.get("prompt") or ""),
                aspect_ratio=str(payload.get("aspect_ratio") or "1:1"),
                quality=str(payload.get("quality") or "standard"),
                gemini_api_key=active_key,
                timeout=max(cfg.llm_timeout_seconds, 45.0),
                input_image_base64=str(payload.get("input_image_base64") or ""),
                input_image_mime=str(payload.get("input_image_mime") or "image/png"),
            )
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.post("/api/providers/verify")
    def verify_provider_key(payload: dict[str, Any]) -> dict[str, Any]:
        """Real lightweight online check for user-supplied Gemini or OpenAI API keys."""
        import urllib.error
        import urllib.request
        provider = str(payload.get("provider") or "").strip().lower()
        api_key = str(payload.get("api_key") or "").strip()
        if not api_key or len(api_key) < 16:
            return {"ok": False, "status": "invalid", "message": "API key is empty or too short."}
        if provider == "gemini":
            req = urllib.request.Request(
                "https://generativelanguage.googleapis.com/v1beta/models",
                headers={"x-goog-api-key": api_key},
                method="GET",
            )
        elif provider == "openai":
            req = urllib.request.Request(
                "https://api.openai.com/v1/models",
                headers={"Authorization": f"Bearer {api_key}"},
                method="GET",
            )
        else:
            return {"ok": False, "status": "unsupported", "message": f"Online verification is not supported for '{provider}'."}
        try:
            with urllib.request.urlopen(req, timeout=12) as resp:
                if 200 <= resp.status < 300:
                    return {"ok": True, "status": "connected", "message": f"Connected! {provider.title()} API key verified online."}
                return {"ok": False, "status": "error", "message": f"Provider returned HTTP {resp.status}."}
        except urllib.error.HTTPError as exc:
            if exc.code in (401, 403):
                return {"ok": False, "status": "invalid", "message": f"Key rejected by {provider.title()} (HTTP {exc.code}). Check the key and permissions."}
            return {"ok": False, "status": "error", "message": f"{provider.title()} returned HTTP {exc.code}."}
        except Exception as exc:
            return {"ok": False, "status": "error", "message": f"Could not reach {provider.title()} servers: {exc}"}

    @app.post("/api/media/video/generate")
    def video_generate(payload: dict[str, Any]) -> dict[str, Any]:
        try:
            return media_service.create_video_job(
                prompt=str(payload.get("prompt") or ""),
                aspect_ratio=str(payload.get("aspect_ratio") or "16:9"),
                duration_seconds=int(payload.get("duration_seconds") or 4),
            )
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.get("/api/media/video/{job_id}")
    def video_job_status(job_id: str) -> dict[str, Any]:
        job = media_service.get_video_job(job_id)
        if not job:
            raise HTTPException(status_code=404, detail=f"Video job '{job_id}' not found.")
        return job

    @app.get("/api/rag/status")
    def rag_status(owner_user_id: str = "public") -> dict[str, Any]:
        return rag_store.status(owner_user_id=owner_user_id)

    @app.get("/api/rag/documents")
    def rag_list_documents(owner_user_id: str = "public", limit: int = 100) -> dict[str, Any]:
        docs = rag_store.list_documents(owner_user_id=owner_user_id, limit=limit)
        return {"documents": docs, "count": len(docs)}

    @app.post("/api/rag/documents")
    def rag_index_text(payload: dict[str, Any]) -> dict[str, Any]:
        title = str(payload.get("title") or "Untitled Note")
        content = str(payload.get("content") or "")
        owner = str(payload.get("owner_user_id") or "public")
        source_type = str(payload.get("source_type") or "text")
        try:
            doc = rag_store.index_document(title=title, content=content, owner_user_id=owner, source_type=source_type)
            return {"ok": True, "document": doc}
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.post("/api/rag/upload")
    async def rag_upload_file(file: UploadFile = File(...), owner_user_id: str = "public") -> dict[str, Any]:
        from app.tools.file_analysis import extract_pdf_text_bytes
        raw = await file.read()
        max_bytes = max(cfg.max_file_bytes, 5 * 1024 * 1024)
        if len(raw) > max_bytes:
            raise HTTPException(status_code=413, detail=f"File exceeds size limit ({max_bytes} bytes).")
        fname = file.filename or "document.txt"
        is_pdf = fname.lower().endswith(".pdf") or (raw[:4] == b"%PDF")
        if is_pdf:
            try:
                content, _pages = extract_pdf_text_bytes(raw)
                source_type = "pdf"
            except ValueError as exc:
                raise HTTPException(status_code=400, detail=str(exc)) from exc
        else:
            try:
                content = raw.decode("utf-8")
                source_type = "file"
            except UnicodeDecodeError as exc:
                raise HTTPException(status_code=400, detail="Only UTF-8 text or PDF files are supported.") from exc
        try:
            doc = rag_store.index_document(
                title=fname,
                content=content,
                owner_user_id=owner_user_id,
                source_type=source_type,
            )
            return {"ok": True, "document": doc}
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

    @app.post("/api/rag/search")
    def rag_search(payload: dict[str, Any]) -> dict[str, Any]:
        query = str(payload.get("query") or "")
        owner = str(payload.get("owner_user_id") or "public")
        top_k = int(payload.get("top_k") or 4)
        hits = rag_store.search(query=query, owner_user_id=owner, top_k=top_k)
        return {"query": query, "results": hits, "count": len(hits)}

    @app.delete("/api/rag/documents/{doc_id}")
    def rag_delete_document(doc_id: str, owner_user_id: str = "public") -> dict[str, Any]:
        deleted = rag_store.delete_document(doc_id=doc_id, owner_user_id=owner_user_id)
        if not deleted:
            raise HTTPException(status_code=404, detail=f"Document '{doc_id}' not found.")
        return {"ok": True, "deleted_id": doc_id}

    # Serve built React frontend if available, otherwise serve live zero-build web UI
    dist_dir = Path(__file__).resolve().parents[2] / "frontend" / "dist"
    fallback_static = Path(__file__).resolve().parent / "static"
    web_root = dist_dir if dist_dir.is_dir() else fallback_static

    if web_root.is_dir():
        assets_dir = web_root / "assets"
        if assets_dir.is_dir():
            app.mount("/assets", StaticFiles(directory=str(assets_dir)), name="assets")

        @app.get("/{full_path:path}")
        def serve_spa(full_path: str) -> FileResponse:
            if full_path.startswith("api/"):
                raise HTTPException(status_code=404, detail="API endpoint not found.")
            target = web_root / full_path
            if full_path and target.is_file():
                return FileResponse(str(target))
            return FileResponse(
                str(web_root / "index.html"),
                headers={"Cache-Control": "no-store, no-cache, must-revalidate, max-age=0"},
            )

    return app


app = create_app()

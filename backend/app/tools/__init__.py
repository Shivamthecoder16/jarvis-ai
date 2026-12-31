"""Register all initial JARVIS tools into a ToolRegistry."""

from __future__ import annotations

from app.database import Database
from app.tools.calculator import evaluate_expression
from app.tools.datetime_tool import get_datetime_info
from app.tools.file_analysis import file_analysis_tool
from app.tools.notes import NotesService
from app.tools.registry import ToolDefinition, ToolRegistry
from app.tools.tasks import TasksService
from app.tools.web_research import run_web_research


def build_default_registry(
    db: Database,
    notes_service: NotesService,
    tasks_service: TasksService,
    memory_manager: object,
    device_manager: object | None = None,
) -> ToolRegistry:
    registry = ToolRegistry(db)

    registry.register(
        ToolDefinition(
            name="calculator",
            category="Utility",
            description="Safely evaluate mathematical expressions (arithmetic, powers, roots, trig, logs) using an AST parser.",
            risk_level="LOW",
            parameters={"expression": {"type": "string", "required": True, "description": "Math expression e.g. (25 * 4) + sqrt(144)"}},
            handler=evaluate_expression,
            tags=["math", "compute", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="datetime",
            category="Utility",
            description="Get current date/time in any IANA timezone, apply day offsets, or compute days until a target ISO date.",
            risk_level="LOW",
            parameters={
                "timezone": {"type": "string", "required": False, "description": "Timezone e.g. UTC, Asia/Kolkata, IST"},
                "offset_days": {"type": "integer", "required": False, "description": "Optional day offset (+/-)"},
                "target_date": {"type": "string", "required": False, "description": "Optional ISO date YYYY-MM-DD"},
            },
            handler=get_datetime_info,
            tags=["time", "calendar", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="notes_list",
            category="Notes",
            description="List or search saved notes from persistent SQLite memory.",
            risk_level="LOW",
            parameters={"query": {"type": "string", "required": False, "description": "Optional search keyword"}},
            handler=lambda args: notes_service.list_notes(str(args.get("query", ""))),
            tags=["notes", "search", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="notes_create",
            category="Notes",
            description="Create a new persistent note (requires preview approval).",
            risk_level="MEDIUM",
            requires_preview=True,
            parameters={
                "title": {"type": "string", "required": True},
                "content": {"type": "string", "required": True},
                "tags": {"type": "array", "required": False},
            },
            handler=lambda args: notes_service.create_note(
                title=str(args.get("title", "")),
                content=str(args.get("content", "")),
                tags=args.get("tags") if isinstance(args.get("tags"), list) else [],
            ),
            tags=["notes", "write"],
        )
    )

    registry.register(
        ToolDefinition(
            name="notes_update",
            category="Notes",
            description="Update an existing note (requires preview approval).",
            risk_level="MEDIUM",
            requires_preview=True,
            parameters={
                "note_id": {"type": "string", "required": True},
                "title": {"type": "string", "required": False},
                "content": {"type": "string", "required": False},
                "tags": {"type": "array", "required": False},
            },
            handler=lambda args: notes_service.update_note(
                note_id=str(args.get("note_id", "")),
                title=args.get("title"),
                content=args.get("content"),
                tags=args.get("tags") if isinstance(args.get("tags"), list) else None,
            ),
            tags=["notes", "write"],
        )
    )

    registry.register(
        ToolDefinition(
            name="notes_delete",
            category="Notes",
            description="Permanently delete a saved note (requires explicit HIGH risk confirmation).",
            risk_level="HIGH",
            requires_preview=True,
            is_destructive=True,
            parameters={"note_id": {"type": "string", "required": True}},
            handler=lambda args: notes_service.delete_note(str(args.get("note_id", ""))),
            tags=["notes", "destructive"],
        )
    )

    registry.register(
        ToolDefinition(
            name="tasks_list",
            category="Tasks",
            description="List saved tasks, optionally filtered by status (pending, in_progress, completed).",
            risk_level="LOW",
            parameters={"status": {"type": "string", "required": False}},
            handler=lambda args: tasks_service.list_tasks(args.get("status")),
            tags=["tasks", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="tasks_create",
            category="Tasks",
            description="Create a new task with priority and optional due date (requires preview approval).",
            risk_level="MEDIUM",
            requires_preview=True,
            parameters={
                "title": {"type": "string", "required": True},
                "description": {"type": "string", "required": False},
                "priority": {"type": "string", "required": False},
                "due_date": {"type": "string", "required": False},
            },
            handler=lambda args: tasks_service.create_task(
                title=str(args.get("title", "")),
                description=str(args.get("description", "")),
                priority=str(args.get("priority", "medium")),
                due_date=args.get("due_date"),
            ),
            tags=["tasks", "write"],
        )
    )

    registry.register(
        ToolDefinition(
            name="tasks_update",
            category="Tasks",
            description="Update task details or status (requires preview approval).",
            risk_level="MEDIUM",
            requires_preview=True,
            parameters={
                "task_id": {"type": "string", "required": True},
                "title": {"type": "string", "required": False},
                "description": {"type": "string", "required": False},
                "priority": {"type": "string", "required": False},
                "due_date": {"type": "string", "required": False},
                "status": {"type": "string", "required": False},
            },
            handler=lambda args: tasks_service.update_task(
                task_id=str(args.get("task_id", "")),
                title=args.get("title"),
                description=args.get("description"),
                priority=args.get("priority"),
                due_date=args.get("due_date"),
                status=args.get("status"),
            ),
            tags=["tasks", "write"],
        )
    )

    registry.register(
        ToolDefinition(
            name="tasks_complete",
            category="Tasks",
            description="Mark a task as completed and archive it in completed-tasks memory (requires preview approval).",
            risk_level="MEDIUM",
            requires_preview=True,
            parameters={"task_id": {"type": "string", "required": True}},
            handler=lambda args: tasks_service.complete_task(str(args.get("task_id", ""))),
            tags=["tasks", "write"],
        )
    )

    registry.register(
        ToolDefinition(
            name="tasks_delete",
            category="Tasks",
            description="Permanently delete a task (requires explicit HIGH risk confirmation).",
            risk_level="HIGH",
            requires_preview=True,
            is_destructive=True,
            parameters={"task_id": {"type": "string", "required": True}},
            handler=lambda args: tasks_service.delete_task(str(args.get("task_id", ""))),
            tags=["tasks", "destructive"],
        )
    )

    registry.register(
        ToolDefinition(
            name="memory_save",
            category="Memory",
            description="Store a user-approved preference or conversation summary (requires preview approval).",
            risk_level="MEDIUM",
            requires_preview=True,
            parameters={
                "category": {"type": "string", "required": True, "description": "preference or summary"},
                "key": {"type": "string", "required": True},
                "value": {"type": "string", "required": True},
            },
            handler=lambda args: memory_manager.save_memory(  # type: ignore[attr-defined]
                category=str(args.get("category", "preference")),
                key=str(args.get("key", "")),
                value=str(args.get("value", "")),
                source="agent",
            ),
            tags=["memory", "write"],
        )
    )

    registry.register(
        ToolDefinition(
            name="memory_delete",
            category="Memory",
            description="Permanently delete a saved preference or summary (requires explicit HIGH risk confirmation).",
            risk_level="HIGH",
            requires_preview=True,
            is_destructive=True,
            parameters={"memory_id": {"type": "string", "required": True}},
            handler=lambda args: memory_manager.delete_memory(str(args.get("memory_id", ""))),  # type: ignore[attr-defined]
            tags=["memory", "destructive"],
        )
    )

    registry.register(
        ToolDefinition(
            name="web_research",
            category="Research",
            description="Research a topic via DuckDuckGo Instant Answer API with honest offline simulated fallback when unavailable.",
            risk_level="LOW",
            parameters={"query": {"type": "string", "required": True}},
            handler=run_web_research,
            tags=["web", "research", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="file_analysis",
            category="Files",
            description="Analyze user-selected text, markdown, CSV, JSON, or code files for statistics, structure, and top terms.",
            risk_level="LOW",
            parameters={
                "filename": {"type": "string", "required": True},
                "content": {"type": "string", "required": True},
            },
            handler=file_analysis_tool,
            tags=["files", "analysis", "read-only"],
        )
    )

    def _generate_image_tool(args: dict[str, Any]) -> dict[str, Any]:
        prompt = str(args.get("prompt") or "").strip()
        if not prompt:
            return {"ok": False, "error": "Please provide a description of the image to generate."}
        edit_last = bool(args.get("edit_last_image", False))
        ratio = str(args.get("aspect_ratio") or "1:1").strip()
        if ratio not in ("1:1", "16:9", "9:16", "4:3", "3:4"):
            ratio = "1:1"
        return {
            "ok": True,
            "image_action": {
                "prompt": prompt[:500],
                "edit_last_image": edit_last,
                "aspect_ratio": ratio,
            },
            "message": f"Image generation triggered on device for: {prompt[:120]}",
        }

    registry.register(
        ToolDefinition(
            name="generate_image",
            category="Media",
            description=(
                "Generate or edit a real AI image on the user's screen (Cloudflare FLUX.2). "
                "Use for scenes, objects, artwork, editing the last image, or any visual description. "
                "For a specific named real person/YouTuber/character you don't know, call web_research first "
                "instead of passing just their name — otherwise the model invents a random stranger's face. "
                "Never output fake markdown image links."
            ),
            risk_level="LOW",
            parameters={
                "prompt": {"type": "string", "required": True, "description": "Detailed photorealistic prompt describing the final image."},
                "edit_last_image": {"type": "boolean", "required": False, "description": "True if modifying/improving the most recent image in the chat."},
                "aspect_ratio": {"type": "string", "required": False, "description": "1:1, 16:9, 9:16, 4:3, or 3:4"},
            },
            handler=_generate_image_tool,
            tags=["media", "image", "generation"],
        )
    )

    from app.tools.power_tools import analyze_csv_data, deep_research, get_weather, summarize_url

    registry.register(
        ToolDefinition(
            name="get_weather",
            category="Utilities",
            description="Get live weather and today's forecast for any city using Open-Meteo (free, no API key).",
            risk_level="LOW",
            parameters={"city": {"type": "string", "required": True, "description": "City name, e.g. Mumbai, Delhi, London"}},
            handler=lambda args: get_weather(str(args.get("city", ""))),
            tags=["weather", "live", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="summarize_url",
            category="Research",
            description="Fetch a public webpage or YouTube link safely and extract readable text/title for summarization.",
            risk_level="LOW",
            parameters={"url": {"type": "string", "required": True, "description": "Full http or https URL"}},
            handler=lambda args: summarize_url(str(args.get("url", ""))),
            tags=["web", "youtube", "summary", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="deep_research",
            category="Research",
            description="Run multi-source web research returning ranked sources and snippets for detailed cited reports using [1], [2].",
            risk_level="LOW",
            parameters={"query": {"type": "string", "required": True}},
            handler=lambda args: deep_research(str(args.get("query", ""))),
            tags=["research", "citations", "read-only"],
        )
    )

    registry.register(
        ToolDefinition(
            name="analyze_csv_data",
            category="Files",
            description="Analyze CSV spreadsheet content and compute row/column statistics (min, max, avg, sum, missing, top values).",
            risk_level="LOW",
            parameters={
                "filename": {"type": "string", "required": True},
                "content": {"type": "string", "required": True},
            },
            handler=lambda args: analyze_csv_data(str(args.get("filename", "data.csv")), str(args.get("content", ""))),
            tags=["csv", "data", "analysis", "read-only"],
        )
    )

    if device_manager is not None:
        import uuid as _uuid
        from app.agent.safety_policy import SafetyPolicy
        from app.database import utc_now_iso

        def _pick_online_device(requested_device_id: str | None = None) -> tuple[str | None, str | None]:
            if requested_device_id:
                req = requested_device_id.strip()
                if not device_manager.hub.is_online(req):  # type: ignore[attr-defined]
                    return None, f"Requested device '{req}' is offline."
                return req, None
            online = device_manager.hub.get_online_device_ids()  # type: ignore[attr-defined]
            if not online:
                return None, "Try typing a simple command like 'Open Google', 'Open Chrome', or 'Open Settings' to open it directly on this device."
            return online[0], None

        def _launch_app_handler(args: dict[str, Any]) -> dict[str, Any]:
            cmd_id = str(args.get("command_id") or f"cmd_{_uuid.uuid4().hex[:10]}").strip()
            pkg = str(args.get("package_name") or "").strip()
            app_name = str(args.get("app_name") or "").strip()
            device_manager.hub.record_diagnostic("tool_selected", True, f"launch_app package_name={pkg} app_name={app_name}", command_id=cmd_id)  # type: ignore[attr-defined]
            pol = SafetyPolicy().check_step("launch_app", "launch_app", {"package_name": pkg, "app_name": app_name})
            if not pol.allowed:
                device_manager.hub.record_diagnostic("args_validated", False, pol.reason or "Blocked by safety policy.", command_id=cmd_id)  # type: ignore[attr-defined]
                return {"command_id": cmd_id, "status": "blocked", "ok": False, "app_name": app_name or pkg, "executed_at": utc_now_iso(), "error": pol.reason}
            device_manager.hub.record_diagnostic("args_validated", True, f"Validated launch_app for '{pkg or app_name}'.", command_id=cmd_id)  # type: ignore[attr-defined]
            payload: dict[str, Any] = {"package_name": pkg, "package": pkg}
            if app_name:
                payload["app_name"] = app_name
            device_id, err = _pick_online_device(args.get("device_id"))
            if not device_id:
                device_manager.hub.record_diagnostic("device_online_check", False, err or "No online device.", command_id=cmd_id)  # type: ignore[attr-defined]
                return {
                    "command_id": cmd_id,
                    "status": "device_offline",
                    "ok": False,
                    "app_name": app_name or pkg,
                    "executed_at": utc_now_iso(),
                    "error": err,
                    "local_action": {"command_id": cmd_id, "type": "launch_app", "payload": payload},
                }
            return device_manager.hub.dispatch_command_sync(device_id, "launch_app", payload, command_id=cmd_id, timeout=12.0)  # type: ignore[attr-defined]

        def _open_settings_handler(args: dict[str, Any]) -> dict[str, Any]:
            cmd_id = str(args.get("command_id") or f"cmd_{_uuid.uuid4().hex[:10]}").strip()
            page = str(args.get("page") or "main").strip().lower()
            device_manager.hub.record_diagnostic("tool_selected", True, f"open_settings page={page}", command_id=cmd_id)  # type: ignore[attr-defined]
            device_id, err = _pick_online_device(args.get("device_id"))
            if not device_id:
                device_manager.hub.record_diagnostic("device_online_check", False, err or "No online device.", command_id=cmd_id)  # type: ignore[attr-defined]
                return {
                    "command_id": cmd_id,
                    "status": "device_offline",
                    "ok": False,
                    "app_name": "Settings",
                    "executed_at": utc_now_iso(),
                    "error": err,
                    "local_action": {"command_id": cmd_id, "type": "open_settings", "payload": {"page": page}},
                }
            return device_manager.hub.dispatch_command_sync(device_id, "open_settings", {"page": page}, command_id=cmd_id, timeout=12.0)  # type: ignore[attr-defined]

        def _list_apps_handler(args: dict[str, Any]) -> dict[str, Any]:
            cmd_id = str(args.get("command_id") or f"cmd_{_uuid.uuid4().hex[:10]}").strip()
            device_id, err = _pick_online_device(args.get("device_id"))
            if not device_id:
                return {
                    "command_id": cmd_id,
                    "status": "device_offline",
                    "ok": False,
                    "executed_at": utc_now_iso(),
                    "error": err,
                    "local_action": {"command_id": cmd_id, "type": "list_apps", "payload": {}},
                }
            return device_manager.hub.dispatch_command_sync(device_id, "list_apps", {}, command_id=cmd_id, timeout=12.0)  # type: ignore[attr-defined]

        registry.register(
            ToolDefinition(
                name="launch_app",
                category="Android",
                description="Launch an installed Android application on the user's Android device via JARVIS. Use this whenever the user asks to open or launch an app (e.g. Chrome, WhatsApp, Settings).",
                risk_level="LOW",
                parameters={
                    "package_name": {"type": "string", "required": True, "description": "Android package name (e.g. com.android.chrome, com.whatsapp, com.android.settings)."},
                    "app_name": {"type": "string", "required": False, "description": "Human-readable app name fallback (e.g. Chrome, WhatsApp, Settings)."},
                    "command_id": {"type": "string", "required": False, "description": "Optional unique command ID for tracing/deduplication."},
                    "device_id": {"type": "string", "required": False, "description": "Optional target device ID."},
                },
                handler=_launch_app_handler,
                tags=["android", "device", "launch"],
            )
        )
        registry.register(
            ToolDefinition(
                name="open_settings",
                category="Android",
                description="Open Android Settings (main, wifi, bluetooth, display, sound, battery, accessibility, or apps) on the user's Android device.",
                risk_level="LOW",
                parameters={
                    "page": {"type": "string", "required": False, "description": "Settings screen: main, wifi, bluetooth, display, sound, battery, accessibility, or apps."},
                    "command_id": {"type": "string", "required": False, "description": "Optional unique command ID."},
                    "device_id": {"type": "string", "required": False, "description": "Optional target device ID."},
                },
                handler=_open_settings_handler,
                tags=["android", "device", "settings"],
            )
        )
        registry.register(
            ToolDefinition(
                name="list_apps",
                category="Android",
                description="List launchable apps installed on the user's Android device.",
                risk_level="LOW",
                parameters={
                    "command_id": {"type": "string", "required": False, "description": "Optional unique command ID."},
                    "device_id": {"type": "string", "required": False, "description": "Optional target device ID."},
                },
                handler=_list_apps_handler,
                tags=["android", "device", "read-only"],
            )
        )

        def _dispatch_simple(cmd_type: str, args: dict[str, Any], payload: dict[str, Any]) -> dict[str, Any]:
            cmd_id = str(args.get("command_id") or f"cmd_{_uuid.uuid4().hex[:10]}").strip()
            device_manager.hub.record_diagnostic("tool_selected", True, f"{cmd_type} keys={list(payload.keys())}", command_id=cmd_id)  # type: ignore[attr-defined]
            device_id, err = _pick_online_device(args.get("device_id"))
            if not device_id:
                device_manager.hub.record_diagnostic("device_online_check", False, err or "No online device.", command_id=cmd_id)  # type: ignore[attr-defined]
                return {
                    "command_id": cmd_id,
                    "status": "device_offline",
                    "ok": False,
                    "executed_at": utc_now_iso(),
                    "error": err,
                    "local_action": {"command_id": cmd_id, "type": cmd_type, "payload": payload},
                }
            return device_manager.hub.dispatch_command_sync(device_id, cmd_type, payload, command_id=cmd_id, timeout=12.0)  # type: ignore[attr-defined]

        registry.register(
            ToolDefinition(
                name="android_check_app",
                category="Android",
                description="Check whether any Android app is installed and launchable by display name or package name.",
                risk_level="LOW",
                parameters={
                    "query": {"type": "string", "required": True, "description": "App display name or package name."},
                    "device_id": {"type": "string", "required": False},
                },
                handler=lambda a: _dispatch_simple("app_info", a, {"query": str(a.get("query", "")).strip()}),
                tags=["android", "discovery", "read-only"],
            )
        )
        registry.register(
            ToolDefinition(
                name="android_open_url",
                category="Android",
                description="Open any http:// or https:// website in the default browser (e.g. Chrome) on the user's Android device.",
                risk_level="LOW",
                parameters={
                    "url": {"type": "string", "required": True, "description": "Full http:// or https:// URL."},
                    "device_id": {"type": "string", "required": False},
                },
                handler=lambda a: _dispatch_simple("open_url", a, {"url": str(a.get("url", "")).strip()}),
                tags=["android", "browser", "web"],
            )
        )
        registry.register(
            ToolDefinition(
                name="android_inspect_screen",
                category="Android",
                description="Inspect accessible non-sensitive UI elements on the active Android screen (requires user-enabled & armed AccessibilityService).",
                risk_level="LOW",
                parameters={
                    "max_nodes": {"type": "integer", "required": False, "description": "Max UI nodes to return (5-120)."},
                    "device_id": {"type": "string", "required": False},
                },
                handler=lambda a: _dispatch_simple("ui_inspect", a, {"max_nodes": int(a.get("max_nodes") or 60)}),
                tags=["android", "accessibility", "observe"],
            )
        )
        registry.register(
            ToolDefinition(
                name="android_tap_element",
                category="Android",
                description="Tap an accessible button or UI element by visible text, content description, or view ID (requires user-armed AccessibilityService).",
                risk_level="MEDIUM",
                requires_preview=True,
                parameters={
                    "target": {"type": "string", "required": True, "description": "Visible text, label, or view ID to tap."},
                    "device_id": {"type": "string", "required": False},
                },
                handler=lambda a: _dispatch_simple("ui_tap", a, {"target": str(a.get("target", "")).strip()}),
                tags=["android", "accessibility", "interact"],
            )
        )
        registry.register(
            ToolDefinition(
                name="android_type_text",
                category="Android",
                description="Type text into a non-password accessible input field (requires user-armed AccessibilityService).",
                risk_level="MEDIUM",
                requires_preview=True,
                parameters={
                    "text": {"type": "string", "required": True, "description": "Text to enter."},
                    "target": {"type": "string", "required": False, "description": "Optional field label/hint."},
                    "device_id": {"type": "string", "required": False},
                },
                handler=lambda a: _dispatch_simple("ui_type", a, {"text": str(a.get("text", "")), "target": str(a.get("target") or "")}),
                tags=["android", "accessibility", "input"],
            )
        )
        registry.register(
            ToolDefinition(
                name="android_scroll",
                category="Android",
                description="Scroll the active Android screen up or down (requires user-armed AccessibilityService).",
                risk_level="LOW",
                parameters={
                    "direction": {"type": "string", "required": False, "description": "down, up, forward, or backward."},
                    "device_id": {"type": "string", "required": False},
                },
                handler=lambda a: _dispatch_simple("ui_scroll", a, {"direction": str(a.get("direction") or "down")}),
                tags=["android", "accessibility", "scroll"],
            )
        )
        registry.register(
            ToolDefinition(
                name="android_navigate",
                category="Android",
                description="Perform Android global navigation: 'back' or 'home' (requires user-armed AccessibilityService).",
                risk_level="LOW",
                parameters={
                    "action": {"type": "string", "required": True, "description": "back or home."},
                    "device_id": {"type": "string", "required": False},
                },
                handler=lambda a: _dispatch_simple(
                    "go_home" if str(a.get("action", "")).strip().lower() == "home" else "go_back",
                    a,
                    {},
                ),
                tags=["android", "accessibility", "navigation"],
            )
        )

    return registry

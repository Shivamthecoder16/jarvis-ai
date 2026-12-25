package com.jarvis.companion.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.jarvis.companion.safety.AndroidSafetyPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class DiagnosticEvent(
    val timestamp: String,
    val stage: String,
    val ok: Boolean,
    val detail: String,
    val commandId: String = ""
)

/**
 * Sanitized in-memory ring buffer for Agent Diagnostics visibility on the device.
 * Never stores API keys, passwords, OTPs, or bearer tokens.
 */
object AgentDiagnosticsLog {
    private val _events = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val events: StateFlow<List<DiagnosticEvent>> = _events.asStateFlow()
    private const val MAX_EVENTS = 60

    @Synchronized
    fun record(stage: String, ok: Boolean, detail: String, commandId: String = "") {
        val next = (_events.value + DiagnosticEvent(
            timestamp = Instant.now().toString(),
            stage = stage,
            ok = ok,
            detail = detail.take(260),
            commandId = commandId
        )).takeLast(MAX_EVENTS)
        _events.value = next
    }

    @Synchronized
    fun clear() {
        _events.value = emptyList()
    }
}

/**
 * Local Android command executor for authenticated commands received over WebSocket.
 * Enforces AndroidSafetyPolicy, deduplicates command IDs, and returns exact execution metadata.
 */
class AndroidDeviceExecutor(private val context: Context) {

    private val seenIds = LinkedHashSet<String>()
    private val maxSeen = 200

    @Synchronized
    private fun markSeen(commandId: String): Boolean {
        if (commandId.isBlank()) return true
        if (seenIds.contains(commandId)) return false
        seenIds.add(commandId)
        while (seenIds.size > maxSeen) {
            val first = seenIds.first()
            seenIds.remove(first)
        }
        return true
    }

    fun execute(commandId: String, type: String, payload: JSONObject): JSONObject {
        AgentDiagnosticsLog.record("command_received", true, "type=$type payload_keys=${payload.keys().asSequence().joinToString(",")}", commandId)

        if (!markSeen(commandId)) {
            AgentDiagnosticsLog.record("duplicate_ignored", true, "Duplicate command ignored.", commandId)
            return result(
                commandId = commandId,
                status = "duplicate",
                ok = true,
                appName = "",
                packageName = "",
                message = "Duplicate command ignored."
            )
        }

        AgentDiagnosticsLog.record("android_execution_started", true, "Executing '$type' on Android device.", commandId)
        val res = when (type.lowercase().trim()) {
            "ping" -> result(commandId, "ok", true, "", "", "pong")

            "cancel_task" -> {
                JarvisAccessibilityService.emergencyStop()
                result(commandId, "ok", true, "", "", "Agent tasks stopped on device.")
            }

            "list_apps" -> handleListApps(commandId)

            "app_info" -> handleAppInfo(commandId, payload)

            "launch_app" -> handleLaunchApp(commandId, payload)

            "open_settings" -> handleOpenSettings(commandId, payload)

            "open_url" -> handleOpenUrl(commandId, payload)

            "ui_inspect", "ui_inspect_request" -> handleUiInspect(commandId, payload)

            "ui_tap" -> handleUiTap(commandId, payload)

            "ui_type" -> handleUiType(commandId, payload)

            "ui_scroll" -> handleUiScroll(commandId, payload)

            "go_back" -> handleGlobalNav(commandId, "back")

            "go_home" -> handleGlobalNav(commandId, "home")

            else -> result(
                commandId, "unsupported", false, "", "",
                "Unsupported local command: $type",
                error = "Unsupported local command: $type"
            )
        }

        val ok = res.optBoolean("ok", false)
        val status = res.optString("status", "")
        val msg = res.optString("error").ifBlank { res.optString("message") }
        AgentDiagnosticsLog.record("android_execution_result", ok, "status=$status $msg".trim(), commandId)
        return res
    }

    private fun handleListApps(commandId: String): JSONObject {
        return runCatching {
            val pm = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(launcher, 0)
            val arr = JSONArray()
            val seenPkg = HashSet<String>()
            resolved.forEach { ri ->
                val pkg = ri.activityInfo?.packageName.orEmpty()
                if (pkg.isNotBlank() && seenPkg.add(pkg) && !AndroidSafetyPolicy.isPackageBlocked(pkg)) {
                    val label = ri.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
                    arr.put(JSONObject().put("name", label).put("package_name", pkg))
                }
            }
            JSONObject()
                .put("type", "command_result")
                .put("command_id", commandId)
                .put("status", "ok")
                .put("ok", true)
                .put("executed_at", Instant.now().toString())
                .put("count", arr.length())
                .put("apps", arr)
                .put("message", "Discovered ${arr.length()} launchable apps.")
        }.getOrElse {
            result(commandId, "failed", false, "", "", "Failed to list apps.", error = it.message ?: "PackageManager error")
        }
    }

    private fun handleLaunchApp(commandId: String, payload: JSONObject): JSONObject {
        val requestedPkg = payload.optString("package_name", payload.optString("package", "")).trim()
        val requestedName = payload.optString("app_name", payload.optString("name", "")).trim()
        val pm = context.packageManager

        val targetPkg = if (requestedPkg.isNotBlank() && requestedPkg.contains(".")) {
            requestedPkg
        } else {
            val lookupQuery = requestedName.ifBlank { requestedPkg }
            if (lookupQuery.isBlank()) {
                return result(
                    commandId, "invalid_args", false, "", "",
                    "Missing package_name or app_name.",
                    error = "Missing 'package_name' or 'app_name' in launch_app payload."
                )
            }
            findPackageByName(lookupQuery) ?: return result(
                commandId, "not_found", false, lookupQuery, requestedPkg,
                "App '$lookupQuery' was not found or is not launchable.",
                error = "Could not find an installed launchable app matching '$lookupQuery'."
            )
        }

        if (AndroidSafetyPolicy.isPackageBlocked(targetPkg)) {
            return result(
                commandId, "blocked", false, requestedName.ifBlank { targetPkg }, targetPkg,
                "Blocked by safety policy.",
                error = "Blocked by safety policy: '$targetPkg' cannot be launched automatically."
            )
        }

        val launchIntent = pm.getLaunchIntentForPackage(targetPkg)
            ?: return result(
                commandId, "not_launchable", false, requestedName.ifBlank { targetPkg }, targetPkg,
                "App '$targetPkg' is not installed or has no launchable activity.",
                error = "PackageManager returned null launch intent for '$targetPkg'."
            )

        val resolvedLabel = runCatching {
            val info = pm.getApplicationInfo(targetPkg, 0)
            pm.getApplicationLabel(info)?.toString().orEmpty()
        }.getOrDefault("").ifBlank { requestedName.ifBlank { targetPkg } }

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            context.startActivity(launchIntent)
            result(
                commandId = commandId,
                status = "launched",
                ok = true,
                appName = resolvedLabel,
                packageName = targetPkg,
                message = "Launched $resolvedLabel ($targetPkg)."
            )
        }.getOrElse {
            result(
                commandId, "failed", false, resolvedLabel, targetPkg,
                "Failed to launch $resolvedLabel.",
                error = "${it.javaClass.simpleName}: ${it.message}"
            )
        }
    }

    private fun handleOpenSettings(commandId: String, payload: JSONObject): JSONObject {
        val page = payload.optString("page", "main").trim().lowercase()
        val action = when (page) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return runCatching {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            result(
                commandId = commandId,
                status = "launched",
                ok = true,
                appName = "Settings ($page)",
                packageName = "com.android.settings",
                message = "Opened Android Settings ($page)."
            )
        }.getOrElse {
            result(
                commandId, "failed", false, "Settings ($page)", "com.android.settings",
                "Could not open Android Settings ($page).",
                error = "${it.javaClass.simpleName}: ${it.message}"
            )
        }
    }

    private fun findPackageByName(query: String): String? {
        val q = query.lowercase()
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(launcher, 0)
        var partialMatch: String? = null
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName.orEmpty()
            val label = ri.loadLabel(pm)?.toString()?.lowercase().orEmpty()
            if (label == q) return pkg
            if (partialMatch == null && (label.contains(q) || pkg.lowercase().contains(q))) {
                partialMatch = pkg
            }
        }
        return partialMatch
    }

    private fun handleAppInfo(commandId: String, payload: JSONObject): JSONObject {
        val query = payload.optString("query", payload.optString("package_name", payload.optString("app_name", ""))).trim()
        if (query.isEmpty()) {
            return result(commandId, "invalid_args", false, "", "", "Missing app query.", error = "Provide 'query' or 'package_name'.")
        }
        val pm = context.packageManager
        val pkg = if (query.contains(".") && pm.getLaunchIntentForPackage(query) != null) query else findPackageByName(query)
        if (pkg.isNullOrBlank()) {
            return result(commandId, "not_found", false, query, "", "App '$query' is not installed or not launchable.", error = "No launchable app matched '$query'.")
        }
        val label = runCatching {
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info)?.toString().orEmpty()
        }.getOrDefault(pkg)
        val blocked = AndroidSafetyPolicy.isPackageBlocked(pkg)
        return result(
            commandId = commandId,
            status = if (blocked) "blocked" else "ok",
            ok = !blocked,
            appName = label,
            packageName = pkg,
            message = if (blocked) "Installed ($label), blocked by safety policy." else "Installed and launchable: $label ($pkg).",
            error = if (blocked) "Protected banking/payment/security package." else null
        )
    }

    private fun handleOpenUrl(commandId: String, payload: JSONObject): JSONObject {
        val rawUrl = payload.optString("url", "").trim()
        val parsed = runCatching { Uri.parse(rawUrl) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase().orEmpty()
        if (parsed == null || scheme !in setOf("http", "https")) {
            return result(commandId, "invalid_args", false, "", "", "Only http/https URLs are permitted.", error = "Invalid URL: '$rawUrl'.")
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            result(commandId, "launched", true, "Browser", "", "Opened $rawUrl.")
        }.getOrElse {
            result(commandId, "failed", false, "Browser", "", "Failed to open URL.", error = "${it.javaClass.simpleName}: ${it.message}")
        }
    }

    private fun requireAccessibility(commandId: String): Pair<JarvisAccessibilityService?, JSONObject?> {
        val svc = JarvisAccessibilityService.getInstance()
        if (svc == null) {
            return null to result(
                commandId, "permission_required", false, "", "",
                "JARVIS Accessibility Service is not enabled.",
                error = "Enable JARVIS Companion in Android Settings → Accessibility first."
            )
        }
        if (!JarvisAccessibilityService.isArmed()) {
            return null to result(
                commandId, "permission_required", false, "", svc.getCurrentPackage(),
                "Accessibility control is not armed for this session.",
                error = "Arm screen control in JARVIS Companion before UI interaction."
            )
        }
        return svc to null
    }

    private fun handleUiInspect(commandId: String, payload: JSONObject): JSONObject {
        val (svc, err) = requireAccessibility(commandId)
        if (svc == null) return err!!
        val maxNodes = payload.optInt("max_nodes", 60).coerceIn(5, 120)
        val pkg = svc.getCurrentPackage()
        val elements = svc.inspectUiElements(maxNodes)
        return JSONObject()
            .put("type", "command_result")
            .put("command_id", commandId)
            .put("status", "ok")
            .put("ok", true)
            .put("app_name", pkg)
            .put("package_name", pkg)
            .put("executed_at", Instant.now().toString())
            .put("element_count", elements.length())
            .put("elements", elements)
            .put("message", "Inspected ${elements.length()} accessible UI elements on $pkg.")
    }

    private fun handleUiTap(commandId: String, payload: JSONObject): JSONObject {
        val (svc, err) = requireAccessibility(commandId)
        if (svc == null) return err!!
        val target = payload.optString("target", payload.optString("text", "")).trim()
        val (ok, msg) = svc.tapElement(target)
        val pkg = svc.getCurrentPackage()
        return result(
            commandId, if (ok) "ok" else "failed", ok, pkg, pkg, msg,
            error = if (ok) null else msg
        )
    }

    private fun handleUiType(commandId: String, payload: JSONObject): JSONObject {
        val (svc, err) = requireAccessibility(commandId)
        if (svc == null) return err!!
        val text = payload.optString("text", "")
        val target = payload.optString("target", "").trim()
        val (ok, msg) = svc.typeText(text, target)
        val pkg = svc.getCurrentPackage()
        return result(
            commandId, if (ok) "ok" else "failed", ok, pkg, pkg, msg,
            error = if (ok) null else msg
        )
    }

    private fun handleUiScroll(commandId: String, payload: JSONObject): JSONObject {
        val (svc, err) = requireAccessibility(commandId)
        if (svc == null) return err!!
        val direction = payload.optString("direction", "down").trim()
        val (ok, msg) = svc.scrollScreen(direction)
        val pkg = svc.getCurrentPackage()
        return result(
            commandId, if (ok) "ok" else "failed", ok, pkg, pkg, msg,
            error = if (ok) null else msg
        )
    }

    private fun handleGlobalNav(commandId: String, action: String): JSONObject {
        val (svc, err) = requireAccessibility(commandId)
        if (svc == null) return err!!
        val ok = if (action == "home") svc.performHome() else svc.performBack()
        val msg = if (ok) "Performed Android global action: $action." else "Android refused global action: $action."
        return result(commandId, if (ok) "ok" else "failed", ok, "System", "android", msg, error = if (ok) null else msg)
    }

    /**
     * Handles straightforward local device requests directly on this phone/tablet
     * (e.g. "open google", "open settings", "open youtube", "go home") so users never
     * need pairing codes or a WebSocket connection just to launch an app on their own device.
     * Returns null when the message is a normal AI chat prompt.
     */
    fun tryHandleLocalUserAction(rawText: String): JSONObject? {
        val text = rawText.trim()
        if (text.length > 140) return null
        val stripped = text.lowercase()
            .trimEnd('.', '!', '?')
            .replace(Regex("^(?:(?:hey|hi|ok|okay)\\s+)?jarvis[,\\s]+"), "")
            .replace(Regex("^(?:please\\s+|can you\\s+|could you\\s+|would you\\s+|i want to\\s+|help me\\s+)+"), "")
            .replace(Regex("\\s+please$"), "")
            .trim()
        val low = stripped
        val cmdId = "local_${System.currentTimeMillis()}"

        if (low in setOf("go home", "home screen", "open home", "home")) {
            return handleGlobalNav(cmdId, "home")
        }
        if (low in setOf("go back", "navigate back", "back")) {
            return handleGlobalNav(cmdId, "back")
        }

        // Direct YouTube search (instant, zero pairing, works with or without Accessibility)
        val ytMatch = Regex("^(?:open|launch|start)?\\s*(?:youtube|yt)\\s+(?:and\\s+|then\\s+)?search(?:\\s+for)?\\s+(.+)$").find(low)
            ?: Regex("^search\\s+(?:youtube|yt)\\s+(?:for\\s+)?(.+)$").find(low)
            ?: Regex("^search\\s+(?:for\\s+)?(.+?)\\s+on\\s+(?:youtube|yt)$").find(low)
        if (ytMatch != null) {
            val query = ytMatch.groupValues[1].trim()
            if (query.isNotEmpty()) {
                return handleOpenSearchUrl(
                    cmdId,
                    "https://www.youtube.com/results?search_query=${Uri.encode(query)}",
                    appName = "YouTube",
                    preferredPackage = "com.google.android.youtube",
                    query = query
                )
            }
        }

        // Direct Google / Chrome search
        val googleMatch = Regex("^(?:open|launch|start)?\\s*(?:google|chrome|goggle)\\s+(?:and\\s+|then\\s+)?search(?:\\s+for)?\\s+(.+)$").find(low)
            ?: Regex("^search\\s+(?:google|chrome)\\s+(?:for\\s+)?(.+)$").find(low)
            ?: Regex("^search\\s+(?:for\\s+)?(.+?)\\s+on\\s+(?:google|chrome)$").find(low)
        if (googleMatch != null) {
            val query = googleMatch.groupValues[1].trim()
            if (query.isNotEmpty()) {
                return handleOpenSearchUrl(
                    cmdId,
                    "https://www.google.com/search?q=${Uri.encode(query)}",
                    appName = "Google Search",
                    preferredPackage = "com.android.chrome",
                    query = query
                )
            }
        }

        // Safe local dialer support (ACTION_DIAL opens the Phone app; user confirms before placing a call)
        if (low == "call" || low == "dial" || low == "phone") {
            return handleOpenDialer(cmdId, "")
        }
        val callMatch = Regex("^(?:call|dial|phone)\\s+(.+)$").find(low)
        if (callMatch != null && !Regex("\\b(?:and|then)\\b").containsMatchIn(callMatch.groupValues[1])) {
            return handleOpenDialer(cmdId, callMatch.groupValues[1].trim())
        }

        val match = Regex("^(?:open|launch|start|show)\\s+(?:the\\s+)?(?:my\\s+)?(.+?)(?:\\s+app)?$").find(low) ?: return null
        var target = match.groupValues[1].trim()
        // Never treat multi-step instructions as a single app name — hand off to ScreenAgentRunner
        if (Regex("\\b(?:and|then|search|type|tap|click|scroll|play|send|message|find|reply)\\b").containsMatchIn(target)) {
            return null
        }
        if (target.isEmpty() || target in setOf("it", "that", "this", "a", "an", "file", "link", "url")) {
            return null
        }

        // Common spelling aliases
        val aliases = mapOf(
            "goggle" to "google",
            "ggle" to "google",
            "googl" to "google",
            "yt" to "youtube",
            "watsapp" to "whatsapp",
            "whatapp" to "whatsapp",
            "wa" to "whatsapp",
            "calc" to "calculator",
            "setting" to "settings",
            "wi-fi" to "wifi",
            "wifi settings" to "wifi",
            "bluetooth settings" to "bluetooth"
        )
        target = aliases[target] ?: target

        if (target in setOf("settings", "wifi", "bluetooth", "display", "sound", "battery", "accessibility", "apps")) {
            val page = if (target == "settings") "main" else target
            return execute(cmdId, "open_settings", JSONObject().put("page", page))
        }

        val knownPackages = mapOf(
            "google" to "com.google.android.googlequicksearchbox",
            "chrome" to "com.android.chrome",
            "google chrome" to "com.android.chrome",
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "play store" to "com.android.vending",
            "calculator" to "com.google.android.calculator",
            "camera" to "com.android.camera"
        )
        val pkg = knownPackages[target].orEmpty()
        val payload = JSONObject().put("app_name", target)
        if (pkg.isNotEmpty() && context.packageManager.getLaunchIntentForPackage(pkg) != null) {
            payload.put("package_name", pkg).put("package", pkg)
        } else if (target == "google" && context.packageManager.getLaunchIntentForPackage("com.android.chrome") != null) {
            payload.put("package_name", "com.android.chrome").put("package", "com.android.chrome").put("app_name", "Chrome")
        }
        return execute(cmdId, "launch_app", payload)
    }

    private fun handleOpenSearchUrl(
        commandId: String,
        url: String,
        appName: String,
        preferredPackage: String,
        query: String
    ): JSONObject {
        return runCatching {
            val uri = Uri.parse(url)
            val targeted = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (preferredPackage.isNotBlank()) {
                    setPackage(preferredPackage)
                }
            }
            val startedTargeted = runCatching {
                context.startActivity(targeted)
                true
            }.getOrDefault(false)
            if (!startedTargeted) {
                val fallback = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(fallback)
            }
            val msg = "Searching $appName for \"$query\"."
            AgentDiagnosticsLog.record("android_execution_result", true, msg, commandId)
            result(commandId, "launched", true, appName, preferredPackage, msg)
        }.getOrElse {
            result(
                commandId, "failed", false, appName, preferredPackage,
                "Could not open $appName search for \"$query\".",
                error = "${it.javaClass.simpleName}: ${it.message}"
            )
        }
    }

    private fun handleOpenDialer(commandId: String, target: String): JSONObject {
        val cleanedNumber = target.filter { it.isDigit() || it == '+' }
        val isPhoneNumber = cleanedNumber.length >= 3 && target.all { it.isDigit() || it in "+-() " }
        return runCatching {
            val intent = if (isPhoneNumber) {
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(cleanedNumber)}"))
            } else {
                Intent(Intent.ACTION_DIAL)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            val msg = when {
                isPhoneNumber -> "Opened the Phone dialer for $cleanedNumber. Tap Call when ready."
                target.isNotBlank() -> "Opened the Phone dialer. To dial '$target' automatically, please say the phone number (like 'call 9876543210') or pick them in Phone."
                else -> "Opened the Phone dialer."
            }
            result(commandId, "launched", true, "Phone", "", msg)
        }.getOrElse {
            result(
                commandId, "failed", false, "Phone", "",
                "Could not open the Phone dialer on this device.",
                error = "${it.javaClass.simpleName}: ${it.message}"
            )
        }
    }

    private fun result(
        commandId: String,
        status: String,
        ok: Boolean,
        appName: String,
        packageName: String,
        message: String,
        error: String? = null
    ): JSONObject {
        return JSONObject().apply {
            put("type", "command_result")
            put("command_id", commandId)
            put("status", status)
            put("ok", ok)
            put("app_name", appName)
            put("package_name", packageName)
            put("executed_at", Instant.now().toString())
            put("message", message)
            if (!error.isNullOrBlank()) {
                put("error", error)
            }
        }
    }
}

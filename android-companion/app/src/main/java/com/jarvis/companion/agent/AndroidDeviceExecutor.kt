package com.jarvis.companion.agent

import android.content.Context
import android.content.Intent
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

            "launch_app" -> handleLaunchApp(commandId, payload)

            "open_settings" -> handleOpenSettings(commandId, payload)

            "ui_inspect_request" -> {
                val armed = JarvisAccessibilityService.isArmed()
                if (!armed) {
                    result(
                        commandId, "permission_required", false, "", "",
                        "Accessibility inspection is not armed on this device.",
                        error = "Enable and arm AccessibilityService in Agent settings first."
                    )
                } else {
                    result(
                        commandId, "requires_foreground", false, "", "",
                        "Interactive UI inspection requires a foreground user-armed session.",
                        error = "Foreground session required."
                    )
                }
            }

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

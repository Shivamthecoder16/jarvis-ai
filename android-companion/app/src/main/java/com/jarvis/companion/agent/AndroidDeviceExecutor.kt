package com.jarvis.companion.agent

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.jarvis.companion.safety.AndroidSafetyPolicy
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local Android command executor for authenticated commands received over WebSocket.
 * Enforces AndroidSafetyPolicy, deduplicates command IDs, and never bypasses OS permissions.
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
        if (!markSeen(commandId)) {
            return JSONObject()
                .put("type", "command_result")
                .put("command_id", commandId)
                .put("ok", true)
                .put("duplicate", true)
                .put("message", "Duplicate command ignored.")
        }

        return when (type.lowercase().trim()) {
            "ping" -> result(commandId, true, "pong")

            "cancel_task" -> {
                JarvisAccessibilityService.emergencyStop()
                result(commandId, true, "Agent tasks stopped on device.")
            }

            "list_apps" -> handleListApps(commandId)

            "launch_app" -> handleLaunchApp(commandId, payload)

            "open_settings" -> handleOpenSettings(commandId, payload)

            "ui_inspect_request" -> {
                val armed = JarvisAccessibilityService.isArmed()
                if (!armed) {
                    result(commandId, false, "Accessibility inspection is not armed on this device. Enable and arm it in Agent settings first.")
                } else {
                    result(commandId, false, "Interactive UI inspection requires foreground user-armed session.")
                }
            }

            else -> result(commandId, false, "Unsupported local command: $type")
        }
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
                    arr.put(JSONObject().put("name", label).put("package", pkg))
                }
            }
            JSONObject()
                .put("type", "command_result")
                .put("command_id", commandId)
                .put("ok", true)
                .put("count", arr.length())
                .put("apps", arr)
                .put("message", "Discovered ${arr.length()} launchable apps.")
        }.getOrElse {
            result(commandId, false, "Failed to list apps: ${it.message}")
        }
    }

    private fun handleLaunchApp(commandId: String, payload: JSONObject): JSONObject {
        val requestedPkg = payload.optString("package", "").trim()
        val requestedName = payload.optString("app_name", payload.optString("name", "")).trim()
        val pm = context.packageManager

        val targetPkg = if (requestedPkg.isNotBlank()) {
            requestedPkg
        } else if (requestedName.isNotBlank()) {
            findPackageByName(requestedName) ?: return result(
                commandId,
                false,
                "Could not find an installed launchable app matching '$requestedName'."
            )
        } else {
            return result(commandId, false, "Missing 'package' or 'app_name' in launch_app payload.")
        }

        if (AndroidSafetyPolicy.isPackageBlocked(targetPkg)) {
            return result(commandId, false, "Blocked by safety policy: '$targetPkg' cannot be launched automatically.")
        }

        val launchIntent = pm.getLaunchIntentForPackage(targetPkg)
            ?: return result(commandId, false, "App '$targetPkg' is not installed or has no launchable activity.")

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            JSONObject()
                .put("type", "command_result")
                .put("command_id", commandId)
                .put("ok", true)
                .put("package", targetPkg)
                .put("message", "Launched $targetPkg.")
        }.getOrElse {
            result(commandId, false, "Failed to launch '$targetPkg': ${it.message}")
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
            result(commandId, true, "Opened Android Settings ($page).")
        }.getOrElse {
            result(commandId, false, "Could not open Settings ($page): ${it.message}")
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
            if (partialMatch == null && label.contains(q)) partialMatch = pkg
        }
        return partialMatch
    }

    private fun result(commandId: String, ok: Boolean, message: String): JSONObject {
        return JSONObject()
            .put("type", "command_result")
            .put("command_id", commandId)
            .put("ok", ok)
            .put("message", message)
    }
}

package com.jarvis.companion.agent

import android.content.Context
import com.jarvis.companion.data.JarvisApiClient
import com.jarvis.companion.safety.AndroidSafetyPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class ScreenStepUpdate(
    val stepNumber: Int,
    val phase: String, // Observing, Thinking, Acting, Verifying, Waiting for approval, Done, Failed, Stopped
    val detail: String,
    val ok: Boolean = true
)

data class ScreenLoopResult(
    val completed: Boolean,
    val summary: String,
    val stepsTaken: Int,
    val blockedBySafety: Boolean = false
)

/**
 * Genuine Observe -> Think -> Act -> Verify multi-step Android screen-control loop.
 *
 * Uses JarvisAccessibilityService (when user-enabled) to inspect the live screen,
 * calls the backend /api/agent/step LLM planner for the next atomic action,
 * pauses for explicit user approval on consequential actions, executes via
 * AndroidDeviceExecutor / JarvisAccessibilityService, and verifies whether the screen changed.
 */
class ScreenAgentRunner(
    private val context: Context,
    private val api: JarvisApiClient,
    private val executor: AndroidDeviceExecutor
) {
    suspend fun runGoal(
        serverUrl: String,
        goal: String,
        maxSteps: Int = 8,
        memoryContext: String = "",
        apiKeyOverride: String? = null,
        provider: String? = null,
        model: String? = null,
        onStep: (ScreenStepUpdate) -> Unit,
        requestConfirm: suspend (prompt: String, reason: String) -> Boolean
    ): ScreenLoopResult {
        val history = JSONArray()
        val accessibilityEnabled = JarvisAccessibilityService.isServiceEnabled()
        if (accessibilityEnabled) {
            JarvisAccessibilityService.arm()
        }

        try {
        for (step in 0 until maxSteps) {
            if (!coroutineContext.isActive) {
                return ScreenLoopResult(false, "Stopped by user.", step)
            }

            // 1. OBSERVE
            onStep(ScreenStepUpdate(step + 1, "Observing", "Reading current screen..."))
            val svc = JarvisAccessibilityService.getInstance()
            val currentPkg = svc?.getCurrentPackage().orEmpty()
            if (currentPkg.isNotBlank() && AndroidSafetyPolicy.isPackageBlocked(currentPkg)) {
                JarvisAccessibilityService.emergencyStop()
                return ScreenLoopResult(
                    false,
                    "Stopped for your safety: JARVIS never interacts with banking, payment, or password screens ($currentPkg).",
                    step,
                    blockedBySafety = true
                )
            }

            val uiElements = if (svc != null && JarvisAccessibilityService.isArmed()) {
                svc.inspectUiElements(maxNodes = 60)
            } else {
                JSONArray()
            }
            val beforeSig = "$currentPkg|${uiElements.length()}|${uiElements.toString().hashCode()}"

            // 2. THINK (ask backend LLM planner for next single atomic action)
            onStep(ScreenStepUpdate(step + 1, "Thinking", "Planning next step..."))
            val planResult = api.planScreenStep(
                serverUrl = serverUrl,
                goal = goal,
                currentPackage = currentPkg,
                uiElements = uiElements,
                history = history,
                stepIndex = step,
                maxSteps = maxSteps,
                memoryContext = memoryContext,
                apiKeyOverride = apiKeyOverride,
                provider = provider,
                model = model
            )

            val plan = planResult.getOrElse { err ->
                val msg = err.message ?: "Could not reach planner."
                onStep(ScreenStepUpdate(step + 1, "Failed", msg, ok = false))
                return ScreenLoopResult(false, "Could not plan next step: $msg", step)
            }

            var action = plan.optString("action", "fail").lowercase().trim()
            val reason = plan.optString("reason", "")

            if (action == "done") {
                val summary = plan.optString("summary", "Goal completed.")
                onStep(ScreenStepUpdate(step + 1, "Done", summary, ok = true))
                return ScreenLoopResult(true, summary, step + 1)
            }

            if (action == "fail") {
                val blocked = plan.optBoolean("blocked_by_safety", false)
                val failReason = reason.ifBlank { "Could not complete this goal on screen." }
                onStep(ScreenStepUpdate(step + 1, "Failed", failReason, ok = false))
                return ScreenLoopResult(false, failReason, step + 1, blockedBySafety = blocked)
            }

            // 3. SAFETY / APPROVAL GATE
            var actionObj = plan
            if (action == "ask_confirm") {
                val prompt = plan.optString("prompt", "Allow JARVIS to continue with this action?")
                onStep(ScreenStepUpdate(step + 1, "Waiting for approval", prompt))
                val approved = requestConfirm(prompt, reason)
                if (!approved) {
                    onStep(ScreenStepUpdate(step + 1, "Stopped", "Action cancelled by user.", ok = false))
                    return ScreenLoopResult(false, "Cancelled: you chose not to run \"$prompt\".", step + 1)
                }
                val proposed = plan.optJSONObject("proposed_action")
                if (proposed != null) {
                    actionObj = proposed
                    action = proposed.optString("action", "fail").lowercase().trim()
                } else {
                    history.put(JSONObject().put("step", step + 1).put("action", "user_approved").put("ok", true).put("detail", prompt))
                    continue
                }
            }

            if (!coroutineContext.isActive) {
                return ScreenLoopResult(false, "Stopped by user.", step)
            }

            // 4. ACT
            val actDesc = buildActionDescription(action, actionObj)
            onStep(ScreenStepUpdate(step + 1, "Acting", actDesc))
            val execRes = executeAtomicAction(action, actionObj, accessibilityEnabled)
            val ok = execRes.optBoolean("ok", false)
            val detail = execRes.optString("error").ifBlank { execRes.optString("message", actDesc) }

            // 5. VERIFY
            onStep(ScreenStepUpdate(step + 1, "Verifying", "Checking if the screen updated..."))
            delay(if (action == "launch_app" || action == "open_url" || action == "open_settings") 1100L else 650L)

            val afterSvc = JarvisAccessibilityService.getInstance()
            val afterPkg = afterSvc?.getCurrentPackage().orEmpty()
            val afterElements = if (afterSvc != null && JarvisAccessibilityService.isArmed()) {
                afterSvc.inspectUiElements(maxNodes = 60)
            } else {
                JSONArray()
            }
            val afterSig = "$afterPkg|${afterElements.length()}|${afterElements.toString().hashCode()}"
            val screenChanged = afterSig != beforeSig

            history.put(
                JSONObject()
                    .put("step", step + 1)
                    .put("action", action)
                    .put("ok", ok)
                    .put("screen_changed", screenChanged)
                    .put("package_after", afterPkg)
                    .put("detail", detail.take(200))
            )

            AgentDiagnosticsLog.record(
                stage = "screen_loop_step_${step + 1}",
                ok = ok,
                detail = "$action -> ${if (screenChanged) "screen changed" else "no change"}: $detail"
            )

            if (!ok && !accessibilityEnabled && action in setOf("tap", "type", "scroll", "back", "home")) {
                return ScreenLoopResult(
                    false,
                    "To tap, type, or scroll inside apps, please enable JARVIS in Android Settings -> Accessibility first.",
                    step + 1
                )
            }
        }

        return ScreenLoopResult(
            false,
            "Reached $maxSteps steps without confirming completion. You can inspect the screen and try a narrower instruction.",
            maxSteps
        )
        } finally {
            if (accessibilityEnabled) {
                JarvisAccessibilityService.emergencyStop()
            }
        }
    }

    private suspend fun executeAtomicAction(action: String, obj: JSONObject, accessibilityEnabled: Boolean): JSONObject {
        val cmdId = "loop_${UUID.randomUUID().toString().take(8)}"
        return when (action) {
            "launch_app" -> executor.execute(
                cmdId, "launch_app",
                JSONObject()
                    .put("package_name", obj.optString("package_name", ""))
                    .put("app_name", obj.optString("app_name", ""))
            )
            "open_settings" -> executor.execute(
                cmdId, "open_settings",
                JSONObject().put("page", obj.optString("page", "main"))
            )
            "open_url" -> executor.execute(
                cmdId, "open_url",
                JSONObject().put("url", obj.optString("url", ""))
            )
            "tap" -> {
                if (!accessibilityEnabled) return failResult("Accessibility Service is not enabled.")
                JarvisAccessibilityService.arm()
                executor.execute(cmdId, "ui_tap", JSONObject().put("target", obj.optString("text", "")))
            }
            "type" -> {
                if (!accessibilityEnabled) return failResult("Accessibility Service is not enabled.")
                JarvisAccessibilityService.arm()
                executor.execute(cmdId, "ui_type", JSONObject().put("text", obj.optString("text", "")))
            }
            "scroll" -> {
                if (!accessibilityEnabled) return failResult("Accessibility Service is not enabled.")
                JarvisAccessibilityService.arm()
                executor.execute(cmdId, "ui_scroll", JSONObject().put("direction", obj.optString("direction", "down")))
            }
            "back" -> {
                if (!accessibilityEnabled) return failResult("Accessibility Service is not enabled.")
                JarvisAccessibilityService.arm()
                executor.execute(cmdId, "go_back", JSONObject())
            }
            "home" -> executor.execute(cmdId, "go_home", JSONObject())
            "wait" -> {
                val ms = obj.optLong("ms", 700L).coerceIn(200L, 2500L)
                delay(ms)
                JSONObject().put("ok", true).put("message", "Waited ${ms}ms.")
            }
            else -> failResult("Unsupported action: $action")
        }
    }

    private fun buildActionDescription(action: String, obj: JSONObject): String = when (action) {
        "launch_app" -> "Opening ${obj.optString("app_name").ifBlank { obj.optString("package_name", "app") }}"
        "open_settings" -> "Opening Settings (${obj.optString("page", "main")})"
        "open_url" -> "Opening ${obj.optString("url", "link")}"
        "tap" -> "Tapping \"${obj.optString("text", "item")}\""
        "type" -> "Typing \"${obj.optString("text", "").take(30)}\""
        "scroll" -> "Scrolling ${obj.optString("direction", "down")}"
        "back" -> "Going back"
        "home" -> "Going home"
        "wait" -> "Waiting for screen..."
        else -> "Running $action"
    }

    private fun failResult(msg: String): JSONObject =
        JSONObject().put("ok", false).put("status", "failed").put("error", msg)
}

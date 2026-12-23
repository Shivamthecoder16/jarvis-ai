package com.jarvis.companion.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.companion.safety.AndroidSafetyPolicy
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phase 4: Permission-gated, opt-in Accessibility UI inspector for realme Pad 2 (Android 14).
 *
 * SAFETY GUARANTEES:
 * - Disabled by default; user must explicitly enable in Android Settings.
 * - No hidden background monitoring: `userArmed` must be toggled on explicitly per session.
 * - Immediately ignores banking/UPI/payment apps and password/OTP fields.
 * - Supports instant global `emergencyStop()`.
 */
class JarvisAccessibilityService : AccessibilityService() {

    companion object {
        private val userArmed = AtomicBoolean(false)

        fun arm() {
            userArmed.set(true)
        }

        fun emergencyStop() {
            userArmed.set(false)
        }

        fun isArmed(): Boolean = userArmed.get()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!userArmed.get() || event == null) return
        val pkg = event.packageName?.toString()
        if (AndroidSafetyPolicy.isPackageBlocked(pkg)) {
            emergencyStop()
        }
    }

    override fun onInterrupt() {
        emergencyStop()
    }

    /**
     * Returns a sanitized snapshot of visible non-sensitive UI nodes when explicitly armed.
     */
    fun captureSafeUiSnapshot(maxNodes: Int = 60): List<String> {
        if (!userArmed.get()) return emptyList()
        val root: AccessibilityNodeInfo = rootInActiveWindow ?: return emptyList()
        val pkg = root.packageName?.toString()
        if (AndroidSafetyPolicy.isPackageBlocked(pkg)) {
            emergencyStop()
            return emptyList()
        }
        val out = mutableListOf<String>()
        collectSafeNodes(root, pkg, out, maxNodes)
        return out
    }

    private fun collectSafeNodes(
        node: AccessibilityNodeInfo?,
        pkg: String?,
        out: MutableList<String>,
        maxNodes: Int
    ) {
        if (node == null || out.size >= maxNodes || !userArmed.get()) return
        if (!AndroidSafetyPolicy.canInspectOrAct(pkg, node.isPassword, userArmed.get())) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (text.isNotEmpty() && !AndroidSafetyPolicy.isSensitiveScreenText(text)) {
            out.add(text.take(80))
        } else if (desc.isNotEmpty() && !AndroidSafetyPolicy.isSensitiveScreenText(desc)) {
            out.add("[desc] ${desc.take(80)}")
        }
        for (i in 0 until node.childCount) {
            collectSafeNodes(node.getChild(i), pkg, out, maxNodes)
            if (out.size >= maxNodes) break
        }
    }
}

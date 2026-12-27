package com.jarvis.companion.agent

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.companion.safety.AndroidSafetyPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Permission-gated, opt-in universal Accessibility action engine for Android 14.
 *
 * SAFETY GUARANTEES:
 * - Disabled by default; user must explicitly enable in Android Settings.
 * - No hidden background monitoring: `userArmed` must be enabled explicitly.
 * - Immediately stops & refuses banking/UPI/payment apps and password/OTP fields.
 * - Supports instant global `emergencyStop()`.
 */
class JarvisAccessibilityService : AccessibilityService() {

    companion object {
        private val userArmed = AtomicBoolean(false)
        @Volatile
        private var instanceRef: WeakReference<JarvisAccessibilityService>? = null
        @Volatile
        var activePackageName: String = ""
            private set

        fun arm() {
            userArmed.set(true)
        }

        fun emergencyStop() {
            userArmed.set(false)
        }

        fun isArmed(): Boolean = userArmed.get()

        fun isServiceEnabled(): Boolean = instanceRef?.get() != null

        fun getInstance(): JarvisAccessibilityService? = instanceRef?.get()
    }

    private var shortcutCallback: android.accessibilityservice.AccessibilityButtonController.AccessibilityButtonCallback? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            runCatching {
                val cb = object : android.accessibilityservice.AccessibilityButtonController.AccessibilityButtonCallback() {
                    override fun onClicked(controller: android.accessibilityservice.AccessibilityButtonController?) {
                        com.jarvis.companion.activation.ActivationManager(this@JarvisAccessibilityService)
                            .activateScreenIntelligence(
                                source = com.jarvis.companion.activation.ActivationSource.ACCESSIBILITY_SHORTCUT,
                                method = com.jarvis.companion.activation.ActivationMethod.ACCESSIBILITY_SHORTCUT
                            )
                    }
                }
                shortcutCallback = cb
                accessibilityButtonController.registerAccessibilityButtonCallback(cb)
            }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            shortcutCallback?.let { cb ->
                runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(cb) }
            }
            shortcutCallback = null
        }
        instanceRef = null
        userArmed.set(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            shortcutCallback?.let { cb ->
                runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(cb) }
            }
            shortcutCallback = null
        }
        instanceRef = null
        userArmed.set(false)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotBlank()) {
            activePackageName = pkg
        }
        if (!userArmed.get()) return
        if (AndroidSafetyPolicy.isPackageBlocked(pkg)) {
            emergencyStop()
        }
    }

    override fun onInterrupt() {
        emergencyStop()
    }

    /**
     * Returns structured, sanitized JSON array of visible non-sensitive UI elements.
     */
    fun inspectUiElements(maxNodes: Int = 60): JSONArray {
        val out = JSONArray()
        if (!userArmed.get()) return out
        val root = rootInActiveWindow ?: return out
        val pkg = root.packageName?.toString()
        if (AndroidSafetyPolicy.isPackageBlocked(pkg)) {
            emergencyStop()
            return out
        }
        collectStructuredNodes(root, pkg, out, maxNodes)
        return out
    }

    /**
     * Backwards-compatible string snapshot helper.
     */
    fun captureSafeUiSnapshot(maxNodes: Int = 60): List<String> {
        val arr = inspectUiElements(maxNodes)
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val t = obj.optString("text").ifBlank { obj.optString("desc") }
                if (t.isNotBlank()) add(t)
            }
        }
    }

    fun getCurrentPackage(): String {
        val rootPkg = runCatching { rootInActiveWindow?.packageName?.toString().orEmpty() }.getOrDefault("")
        return rootPkg.ifBlank { activePackageName }
    }

    fun performBack(): Boolean {
        if (!userArmed.get()) return false
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun performHome(): Boolean {
        if (!userArmed.get()) return false
        return performGlobalAction(GLOBAL_ACTION_HOME)
    }

    fun tapElement(target: String): Pair<Boolean, String> {
        if (!userArmed.get()) return false to "Accessibility control is not armed."
        val clean = target.trim()
        if (clean.isEmpty()) return false to "Target element text/label is empty."
        val root = rootInActiveWindow ?: return false to "No active window available."
        val pkg = root.packageName?.toString()
        if (AndroidSafetyPolicy.isPackageBlocked(pkg)) {
            emergencyStop()
            return false to "Blocked on protected banking/payment app."
        }
        val match = findNodeMatching(root, pkg, clean)
            ?: return false to "No accessible UI element matching '$clean' was found on screen."
        val clickable = findClickableAncestor(match)
            ?: return false to "Found '$clean' but neither it nor its parent is clickable."
        val clicked = clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return if (clicked) {
            true to "Tapped '$clean' on $pkg."
        } else {
            false to "Android refused ACTION_CLICK on '$clean'."
        }
    }

    fun typeText(text: String, targetHint: String = ""): Pair<Boolean, String> {
        if (!userArmed.get()) return false to "Accessibility control is not armed."
        val root = rootInActiveWindow ?: return false to "No active window available."
        val pkg = root.packageName?.toString()
        if (AndroidSafetyPolicy.isPackageBlocked(pkg)) {
            emergencyStop()
            return false to "Blocked on protected banking/payment app."
        }
        val editable = if (targetHint.isNotBlank()) {
            findNodeMatching(root, pkg, targetHint)?.takeIf { it.isEditable && !it.isPassword }
                ?: findFirstEditable(root, pkg)
        } else {
            findFirstEditable(root, pkg)
        } ?: return false to "No accessible non-password editable text field found on screen."

        if (!AndroidSafetyPolicy.canInspectOrAct(pkg, editable.isPassword, userArmed.get())) {
            return false to "Refused to type into a protected or password field."
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            true to "Entered text into field on $pkg."
        } else {
            false to "Android refused ACTION_SET_TEXT on this input field."
        }
    }

    fun scrollScreen(direction: String): Pair<Boolean, String> {
        if (!userArmed.get()) return false to "Accessibility control is not armed."
        val root = rootInActiveWindow ?: return false to "No active window available."
        val pkg = root.packageName?.toString()
        if (AndroidSafetyPolicy.isPackageBlocked(pkg)) {
            emergencyStop()
            return false to "Blocked on protected banking/payment app."
        }
        val scrollable = findFirstScrollable(root, pkg)
            ?: return false to "No scrollable container found on current screen."
        val d = direction.trim().lowercase()
        val action = if (d in setOf("up", "backward", "back", "left")) {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        val ok = scrollable.performAction(action)
        return if (ok) {
            true to "Scrolled $d on $pkg."
        } else {
            false to "Could not scroll $d (may be at boundary)."
        }
    }

    private fun collectStructuredNodes(
        node: AccessibilityNodeInfo?,
        pkg: String?,
        out: JSONArray,
        maxNodes: Int
    ) {
        if (node == null || out.length() >= maxNodes || !userArmed.get()) return
        if (!AndroidSafetyPolicy.canInspectOrAct(pkg, node.isPassword, userArmed.get())) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
        val hasUsefulInfo = (text.isNotEmpty() && !AndroidSafetyPolicy.isSensitiveScreenText(text)) ||
            (desc.isNotEmpty() && !AndroidSafetyPolicy.isSensitiveScreenText(desc)) ||
            node.isEditable ||
            node.isScrollable

        if (hasUsefulInfo) {
            out.put(
                JSONObject()
                    .put("text", if (AndroidSafetyPolicy.isSensitiveScreenText(text)) "" else text.take(80))
                    .put("desc", if (AndroidSafetyPolicy.isSensitiveScreenText(desc)) "" else desc.take(80))
                    .put("view_id", viewId.take(60))
                    .put("class", node.className?.toString()?.substringAfterLast('.').orEmpty())
                    .put("clickable", node.isClickable)
                    .put("editable", node.isEditable)
                    .put("scrollable", node.isScrollable)
            )
        }
        for (i in 0 until node.childCount) {
            collectStructuredNodes(node.getChild(i), pkg, out, maxNodes)
            if (out.length() >= maxNodes) break
        }
    }

    private fun findNodeMatching(
        node: AccessibilityNodeInfo?,
        pkg: String?,
        query: String
    ): AccessibilityNodeInfo? {
        if (node == null || !userArmed.get()) return null
        if (!AndroidSafetyPolicy.canInspectOrAct(pkg, node.isPassword, userArmed.get())) return null
        val q = query.lowercase()
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
        if (!AndroidSafetyPolicy.isSensitiveScreenText(text) && !AndroidSafetyPolicy.isSensitiveScreenText(desc)) {
            if (text.lowercase() == q || desc.lowercase() == q || viewId.lowercase() == q) {
                return node
            }
            if (text.lowercase().contains(q) || desc.lowercase().contains(q)) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val found = findNodeMatching(node.getChild(i), pkg, query)
            if (found != null) return found
        }
        return null
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth += 1
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?, pkg: String?): AccessibilityNodeInfo? {
        if (node == null || !userArmed.get()) return null
        if (!AndroidSafetyPolicy.canInspectOrAct(pkg, node.isPassword, userArmed.get())) return null
        if (node.isEditable && !node.isPassword) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i), pkg)
            if (found != null) return found
        }
        return null
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?, pkg: String?): AccessibilityNodeInfo? {
        if (node == null || !userArmed.get()) return null
        if (!AndroidSafetyPolicy.canInspectOrAct(pkg, node.isPassword, userArmed.get())) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstScrollable(node.getChild(i), pkg)
            if (found != null) return found
        }
        return null
    }
}

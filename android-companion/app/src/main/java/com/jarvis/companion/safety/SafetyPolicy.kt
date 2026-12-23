package com.jarvis.companion.safety

/**
 * Phase 4: Hard code-level safety policy mirroring backend/app/agent/safety_policy.py.
 * Cannot be bypassed by LLM output or accessibility commands.
 */
object AndroidSafetyPolicy {

    val BLOCKED_PACKAGE_PREFIXES: List<String> = listOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp", // BHIM
        "com.sbi.",
        "com.icicibank.",
        "com.hdfcbank.",
        "com.axis.mobile",
        "com.android.settings.password"
    )

    private val SENSITIVE_TEXT_HINTS: List<String> = listOf(
        "one-time password", "enter otp", "otp code", "cvv", "card number",
        "netbanking", "upi pin", "enter pin", "enter password", "biometric"
    )

    fun isPackageBlocked(packageName: String?): Boolean {
        val pkg = packageName?.trim()?.lowercase().orEmpty()
        if (pkg.isEmpty()) return false
        return BLOCKED_PACKAGE_PREFIXES.any { pkg.startsWith(it) }
    }

    fun isSensitiveScreenText(text: String?): Boolean {
        val lower = text?.trim()?.lowercase().orEmpty()
        if (lower.isEmpty()) return false
        return SENSITIVE_TEXT_HINTS.any { lower.contains(it) }
    }

    fun canInspectOrAct(packageName: String?, isPasswordField: Boolean, userArmed: Boolean): Boolean {
        if (!userArmed) return false
        if (isPasswordField) return false
        if (isPackageBlocked(packageName)) return false
        return true
    }
}

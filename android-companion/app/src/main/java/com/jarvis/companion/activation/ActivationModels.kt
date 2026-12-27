package com.jarvis.companion.activation

/**
 * Pure Kotlin models and state logic for JARVIS Universal Assistant Activation.
 * Kept free of Android framework imports so it is fully unit-testable on the JVM.
 */
enum class ActivationMethod(val id: String, val displayName: String) {
    DEFAULT_ASSISTANT("default_assistant", "Default Digital Assistant"),
    HOME_LONG_PRESS("home_long_press", "Long-Press Home Button"),
    GESTURE_ASSISTANT("gesture_assistant", "Corner-Swipe Gesture"),
    POWER_BUTTON("power_button", "Power Button Shortcut"),
    QUICK_SETTINGS_TILE("quick_settings_tile", "Quick Settings Tile"),
    ACCESSIBILITY_SHORTCUT("accessibility_shortcut", "Accessibility Shortcut"),
    FLOATING_BUBBLE("floating_bubble", "Floating Activation Bubble")
}

enum class MethodSupport {
    SUPPORTED,
    CONDITIONAL,
    UNSUPPORTED
}

enum class NavigationMode(val label: String) {
    THREE_BUTTON("Three-button navigation"),
    TWO_BUTTON("Two-button navigation"),
    GESTURE("Gesture navigation"),
    UNKNOWN("Unknown navigation mode")
}

enum class ActivationSource(val label: String) {
    DEFAULT_ASSISTANT("Default Assistant"),
    QUICK_SETTINGS_TILE("Quick Settings Tile"),
    ACCESSIBILITY_SHORTCUT("Accessibility Shortcut"),
    FLOATING_BUBBLE("Floating Bubble"),
    IN_APP_TEST("In-App Test"),
    DIRECT_INTENT("Assist Intent")
}

enum class ActivationOutcome {
    ACTIVATED,
    ALREADY_ACTIVE,
    PERMISSION_REQUIRED,
    UNSUPPORTED,
    FAILED
}

data class ActivationResult(
    val outcome: ActivationOutcome,
    val method: ActivationMethod,
    val message: String,
    val fallbackUsed: ActivationMethod? = null
)

data class ManufacturerProfile(
    val manufacturerKey: String,
    val displayName: String,
    val powerButtonSupport: MethodSupport,
    val powerButtonNote: String,
    val gestureNote: String,
    val bubbleNote: String,
    val troubleshootingTip: String
)

data class DeviceEnvironment(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val sdkInt: Int,
    val isTablet: Boolean,
    val navigationMode: NavigationMode,
    val roleAssistantAvailable: Boolean,
    val isDefaultAssistant: Boolean,
    val hasOverlayPermission: Boolean,
    val hasAccessibilityEnabled: Boolean,
    val hasMicPermission: Boolean,
    val hasNotificationPermission: Boolean,
    val bubbleEnabled: Boolean,
    val isScreenIntelligenceActive: Boolean
)

data class ActivationMethodStatus(
    val method: ActivationMethod,
    val title: String,
    val description: String,
    val support: MethodSupport,
    val isReady: Boolean,
    val isEnabled: Boolean,
    val permissionLabel: String?,
    val limitationNote: String?,
    val setupHint: String
)

/**
 * Pure Kotlin manufacturer compatibility matrix.
 * Honest about OS and OEM restrictions — never claims locked hardware shortcuts work.
 */
object ManufacturerCompatibility {

    fun resolve(manufacturer: String, brand: String = ""): ManufacturerProfile {
        val raw = "$manufacturer $brand".trim().lowercase()
        return when {
            raw.contains("google") || raw.contains("pixel") -> ManufacturerProfile(
                manufacturerKey = "google",
                displayName = "Google Pixel",
                powerButtonSupport = MethodSupport.CONDITIONAL,
                powerButtonNote = "Pixel lets you set long-press Power to 'Digital Assistant' in Settings > System > Gestures > Press and hold power button. It launches whichever app is your Default Digital Assistant.",
                gestureNote = "Swipe diagonally from either bottom corner when JARVIS is your Default Digital Assistant.",
                bubbleNote = "Works cleanly over most apps once Display over other apps is allowed.",
                troubleshootingTip = "If corner swipe still opens Google, open Default Apps > Digital assistant app and re-select JARVIS."
            )
            raw.contains("samsung") -> ManufacturerProfile(
                manufacturerKey = "samsung",
                displayName = "Samsung Galaxy",
                powerButtonSupport = MethodSupport.CONDITIONAL,
                powerButtonNote = "One UI supports setting Side button press-and-hold to Digital Assistant on newer models (Settings > Advanced features > Side button), but older versions may lock it to Bixby or Power menu.",
                gestureNote = "Enable 'Swipe for assistant' in Settings > Display > Navigation bar after selecting JARVIS as your Default Digital Assistant.",
                bubbleNote = "Allow JARVIS in 'Appear on top' and disable aggressive battery optimization if the bubble closes.",
                troubleshootingTip = "On Samsung, set Battery usage to 'Unrestricted' for JARVIS so Android keeps the optional floating bubble alive."
            )
            raw.contains("oneplus") -> ManufacturerProfile(
                manufacturerKey = "oneplus",
                displayName = "OnePlus (OxygenOS)",
                powerButtonSupport = MethodSupport.CONDITIONAL,
                powerButtonNote = "OxygenOS lets you assign Power button press-and-hold to Voice Assistant in Settings > Additional settings > Power button on supported versions.",
                gestureNote = "Set JARVIS as Default Digital Assistant to use bottom-corner swipe or long-press Home.",
                bubbleNote = "Enable 'Display over other apps' and allow auto-launch if OxygenOS stops the bubble.",
                troubleshootingTip = "If the bubble disappears after locking the screen, lock JARVIS in the Recents screen or turn off 'Pause app activity if unused'."
            )
            raw.contains("realme") -> ManufacturerProfile(
                manufacturerKey = "realme",
                displayName = "realme (realme UI)",
                powerButtonSupport = MethodSupport.CONDITIONAL,
                powerButtonNote = "realme UI may offer 'Wake Google Assistant' or 'Voice Assistant' under Settings > Additional settings > Power button. Some builds restrict this to Google Assistant only.",
                gestureNote = "Corner-swipe and long-press Home work when JARVIS is set as Default Digital Assistant. Quick Settings Tile and Accessibility Shortcut work reliably on realme Pad 2.",
                bubbleNote = "Turn on 'Display over other apps' in App Info. realme UI may pause overlays unless battery optimization is disabled.",
                troubleshootingTip = "If realme UI resets the bubble or Accessibility Shortcut, disable 'Auto optimize' in Battery settings for JARVIS."
            )
            raw.contains("oppo") -> ManufacturerProfile(
                manufacturerKey = "oppo",
                displayName = "OPPO (ColorOS)",
                powerButtonSupport = MethodSupport.CONDITIONAL,
                powerButtonNote = "ColorOS varies by version — some builds let Power-button hold launch the Default Assistant, while others restrict it to the system assistant.",
                gestureNote = "Use Default Digital Assistant for corner swipe / Home long-press, or use the Quick Settings Tile if your build blocks third-party gestures.",
                bubbleNote = "Requires 'Display over other apps' permission in Settings > Apps.",
                troubleshootingTip = "If ColorOS stops the bubble in the background, allow 'Allow background activity' in App Info > Battery usage."
            )
            raw.contains("xiaomi") || raw.contains("redmi") || raw.contains("poco") -> ManufacturerProfile(
                manufacturerKey = "xiaomi",
                displayName = "Xiaomi / Redmi / POCO (MIUI / HyperOS)",
                powerButtonSupport = MethodSupport.CONDITIONAL,
                powerButtonNote = "MIUI / HyperOS includes Settings > Additional settings > Gesture shortcuts > Launch Digital Assistant on many models, though some regional ROMs limit it to Google/XiaoAI.",
                gestureNote = "Default Digital Assistant enables Home long-press or bottom-corner swipe depending on navigation style.",
                bubbleNote = "MIUI/HyperOS also requires enabling 'Display pop-up windows while running in the background' in App Permissions.",
                troubleshootingTip = "On HyperOS/MIUI, turn on 'Autostart' and 'No restrictions' under Battery saver if the floating bubble closes."
            )
            else -> ManufacturerProfile(
                manufacturerKey = "generic",
                displayName = manufacturer.ifBlank { "Android Device" },
                powerButtonSupport = MethodSupport.UNSUPPORTED,
                powerButtonNote = "Many Android devices reserve the Power button for the system power menu or built-in assistant. If your phone has a 'Press and hold power button' setting for Digital Assistant, it will launch JARVIS when JARVIS is your default assistant.",
                gestureNote = "Corner-swipe and long-press Home depend on your device allowing third-party Digital Assistant apps.",
                bubbleNote = "Available on Android 8+ once 'Display over other apps' is granted.",
                troubleshootingTip = "If hardware shortcuts don't launch JARVIS, use the Quick Settings Tile or Floating Bubble — they work on nearly all Android 10+ devices."
            )
        }
    }
}

/**
 * Pure Kotlin activation state engine & fallback evaluator.
 * Handles deduplication, status evaluation, and safe fallback selection.
 */
object ActivationEvaluator {

    const val DEFAULT_COOLDOWN_MS = 1200L

    fun evaluateAll(env: DeviceEnvironment): List<ActivationMethodStatus> {
        val profile = ManufacturerCompatibility.resolve(env.manufacturer, env.brand)
        val hasApi29 = env.sdkInt >= 29
        val supportsQuickTile = env.sdkInt >= 24
        val supportsAccessibilityBtn = env.sdkInt >= 26

        val defaultSupport = when {
            hasApi29 && env.roleAssistantAvailable -> MethodSupport.SUPPORTED
            env.sdkInt >= 26 -> MethodSupport.CONDITIONAL
            else -> MethodSupport.UNSUPPORTED
        }

        val homeSupport = when (env.navigationMode) {
            NavigationMode.THREE_BUTTON, NavigationMode.TWO_BUTTON -> defaultSupport
            NavigationMode.GESTURE -> MethodSupport.UNSUPPORTED
            NavigationMode.UNKNOWN -> MethodSupport.CONDITIONAL
        }

        val gestureSupport = when (env.navigationMode) {
            NavigationMode.GESTURE -> defaultSupport
            NavigationMode.THREE_BUTTON, NavigationMode.TWO_BUTTON -> MethodSupport.UNSUPPORTED
            NavigationMode.UNKNOWN -> MethodSupport.CONDITIONAL
        }

        return listOf(
            ActivationMethodStatus(
                method = ActivationMethod.DEFAULT_ASSISTANT,
                title = "Default Digital Assistant",
                description = "Lets JARVIS respond when Android triggers your assistant.",
                support = defaultSupport,
                isReady = env.isDefaultAssistant,
                isEnabled = env.isDefaultAssistant,
                permissionLabel = if (env.isDefaultAssistant) null else "Default assistant role",
                limitationNote = if (defaultSupport == MethodSupport.SUPPORTED) null else "Some Android builds restrict third-party assistant roles.",
                setupHint = "Tap 'Set as Default' and pick JARVIS in Digital assistant app."
            ),
            ActivationMethodStatus(
                method = ActivationMethod.HOME_LONG_PRESS,
                title = "Long-Press Home Button",
                description = "Press and hold the Home button to launch JARVIS Screen Intelligence.",
                support = homeSupport,
                isReady = homeSupport != MethodSupport.UNSUPPORTED && env.isDefaultAssistant,
                isEnabled = env.isDefaultAssistant && env.navigationMode != NavigationMode.GESTURE,
                permissionLabel = if (env.isDefaultAssistant) null else "Requires Default Assistant",
                limitationNote = if (env.navigationMode == NavigationMode.GESTURE) "Not used while Gesture navigation is active — use Corner-Swipe Gesture instead." else null,
                setupHint = "Works automatically in 3-button navigation once JARVIS is your Default Digital Assistant."
            ),
            ActivationMethodStatus(
                method = ActivationMethod.GESTURE_ASSISTANT,
                title = "Corner-Swipe Gesture",
                description = "Swipe up diagonally from a bottom corner to summon JARVIS.",
                support = gestureSupport,
                isReady = gestureSupport != MethodSupport.UNSUPPORTED && env.isDefaultAssistant,
                isEnabled = env.isDefaultAssistant && env.navigationMode == NavigationMode.GESTURE,
                permissionLabel = if (env.isDefaultAssistant) null else "Requires Default Assistant",
                limitationNote = if (env.navigationMode == NavigationMode.THREE_BUTTON) "Turn on Gesture navigation in Android Settings to use corner-swipe." else profile.gestureNote,
                setupHint = "Works in Gesture navigation once JARVIS is your Default Digital Assistant."
            ),
            ActivationMethodStatus(
                method = ActivationMethod.POWER_BUTTON,
                title = "Power Button Activation",
                description = "Hold the Power button to launch your Default Digital Assistant (when supported by your device).",
                support = profile.powerButtonSupport,
                isReady = profile.powerButtonSupport != MethodSupport.UNSUPPORTED && env.isDefaultAssistant,
                isEnabled = false, // OS-managed; cannot be read reliably by third-party apps
                permissionLabel = if (env.isDefaultAssistant) null else "Requires Default Assistant",
                limitationNote = profile.powerButtonNote,
                setupHint = "Open System Settings > Gestures / Power button to check if your device allows assigning the Digital Assistant."
            ),
            ActivationMethodStatus(
                method = ActivationMethod.QUICK_SETTINGS_TILE,
                title = "Quick Settings Tile",
                description = "Pull down the top shade and tap JARVIS to start Screen Intelligence from any app.",
                support = if (supportsQuickTile) MethodSupport.SUPPORTED else MethodSupport.UNSUPPORTED,
                isReady = supportsQuickTile,
                isEnabled = supportsQuickTile,
                permissionLabel = null,
                limitationNote = null,
                setupHint = "Swipe down twice from the top of your screen, tap Edit (pencil icon), and drag the JARVIS tile into your quick panel."
            ),
            ActivationMethodStatus(
                method = ActivationMethod.ACCESSIBILITY_SHORTCUT,
                title = "Accessibility Shortcut",
                description = "Optional system shortcut button (or volume keys) to open JARVIS Screen Intelligence.",
                support = if (supportsAccessibilityBtn) MethodSupport.SUPPORTED else MethodSupport.UNSUPPORTED,
                isReady = env.hasAccessibilityEnabled,
                isEnabled = env.hasAccessibilityEnabled,
                permissionLabel = if (env.hasAccessibilityEnabled) null else "Accessibility Service (optional)",
                limitationNote = "Never enabled automatically and never monitors your screen in the background. Banking, UPI, OTP, and password screens are strictly blocked.",
                setupHint = "Open Android Settings > Accessibility > JARVIS Companion, turn it on, and enable the Accessibility shortcut."
            ),
            ActivationMethodStatus(
                method = ActivationMethod.FLOATING_BUBBLE,
                title = "Floating Activation Bubble",
                description = "An optional draggable glass orb on the edge of your screen for instant access.",
                support = MethodSupport.SUPPORTED,
                isReady = env.hasOverlayPermission,
                isEnabled = env.bubbleEnabled && env.hasOverlayPermission,
                permissionLabel = if (env.hasOverlayPermission) null else "Display over other apps",
                limitationNote = profile.bubbleNote,
                setupHint = "Allow 'Display over other apps', then toggle the Floating Bubble on. Drag it anywhere or hide it anytime."
            )
        )
    }

    /**
     * Picks the most reliable available fallback activation method when the primary method is unavailable.
     */
    fun chooseFallback(env: DeviceEnvironment, failed: ActivationMethod): ActivationMethod {
        val candidates = listOf(
            ActivationMethod.QUICK_SETTINGS_TILE,
            ActivationMethod.FLOATING_BUBBLE,
            ActivationMethod.ACCESSIBILITY_SHORTCUT,
            ActivationMethod.DEFAULT_ASSISTANT
        )
        for (c in candidates) {
            if (c == failed) continue
            val ok = when (c) {
                ActivationMethod.QUICK_SETTINGS_TILE -> env.sdkInt >= 24
                ActivationMethod.FLOATING_BUBBLE -> env.hasOverlayPermission && env.bubbleEnabled
                ActivationMethod.ACCESSIBILITY_SHORTCUT -> env.hasAccessibilityEnabled
                ActivationMethod.DEFAULT_ASSISTANT -> env.isDefaultAssistant
                else -> false
            }
            if (ok) return c
        }
        return ActivationMethod.QUICK_SETTINGS_TILE
    }

    fun shouldDebounce(lastActivationMs: Long, nowMs: Long, cooldownMs: Long = DEFAULT_COOLDOWN_MS): Boolean {
        if (lastActivationMs <= 0L) return false
        return (nowMs - lastActivationMs) in 0 until cooldownMs
    }

    fun isQuickTileActive(isScreenIntelligenceActive: Boolean, isBubbleRunning: Boolean): Boolean {
        return isScreenIntelligenceActive || isBubbleRunning
    }
}

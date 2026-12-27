package com.jarvis.companion.activation

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.jarvis.companion.agent.JarvisAccessibilityService
import com.jarvis.companion.bubble.FloatingBubbleService
import com.jarvis.companion.quick.JarvisTileService
import com.jarvis.companion.screenintel.ScreenIntelligenceActivity
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Persistent preferences for Universal Assistant Activation.
 */
class ActivationPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_activation_prefs", Context.MODE_PRIVATE)

    fun isBubbleEnabled(): Boolean = prefs.getBoolean("bubble_enabled", false)
    fun setBubbleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("bubble_enabled", enabled).apply()
    }

    fun getBubbleFractionY(): Float = prefs.getFloat("bubble_fraction_y", 0.38f).coerceIn(0.1f, 0.85f)
    fun setBubbleFractionY(value: Float) {
        prefs.edit().putFloat("bubble_fraction_y", value.coerceIn(0.1f, 0.85f)).apply()
    }

    fun isBubbleOnRight(): Boolean = prefs.getBoolean("bubble_on_right", true)
    fun setBubbleOnRight(onRight: Boolean) {
        prefs.edit().putBoolean("bubble_on_right", onRight).apply()
    }

    fun isOnboardingDismissed(): Boolean = prefs.getBoolean("onboarding_dismissed", false)
    fun setOnboardingDismissed(dismissed: Boolean) {
        prefs.edit().putBoolean("onboarding_dismissed", dismissed).apply()
    }

    fun getLastActivationSource(): String = prefs.getString("last_activation_source", "") ?: ""
    fun setLastActivationSource(source: String) {
        prefs.edit().putString("last_activation_source", source).apply()
    }
}

/**
 * Centralized Universal Assistant Activation Manager.
 *
 * Responsibilities:
 * - Detect Android version, manufacturer profile, phone/tablet form factor, and navigation mode.
 * - Check Default Digital Assistant role, Overlay, Accessibility, Microphone, and Notification permissions.
 * - Debounce & prevent duplicate concurrent Screen Intelligence launches.
 * - Start / stop the optional Floating Activation Bubble.
 * - Refresh Quick Settings Tile active/inactive state.
 * - Provide safe, version-aware Intents to official Android settings screens (never bypasses OS security).
 */
class ActivationManager(private val context: Context) {

    val prefs = ActivationPreferences(context)

    companion object {
        private val lastActivationTimeMs = AtomicLong(0L)
        private val screenIntelligenceActive = AtomicBoolean(false)
        private val bubbleServiceRunning = AtomicBoolean(false)

        fun setScreenIntelligenceActive(active: Boolean, context: Context? = null) {
            screenIntelligenceActive.set(active)
            if (context != null) {
                requestQuickTileRefresh(context)
            }
        }

        fun isScreenIntelligenceActive(): Boolean = screenIntelligenceActive.get()

        fun setBubbleRunning(running: Boolean, context: Context? = null) {
            bubbleServiceRunning.set(running)
            if (context != null) {
                requestQuickTileRefresh(context)
            }
        }

        fun isBubbleRunning(): Boolean = bubbleServiceRunning.get()

        fun requestQuickTileRefresh(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching {
                    TileService.requestListeningState(
                        context.applicationContext,
                        ComponentName(context.applicationContext, JarvisTileService::class.java)
                    )
                }
            }
        }
    }

    fun detectEnvironment(): DeviceEnvironment {
        val isTablet = (context.resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >=
            Configuration.SCREENLAYOUT_SIZE_LARGE
        val navMode = detectNavigationMode()
        val roleAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)
            }.getOrDefault(false)
        } else {
            false
        }
        val isDefault = isDefaultDigitalAssistant()
        val hasOverlay = canDrawOverlays()
        val hasA11y = JarvisAccessibilityService.isServiceEnabled()
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return DeviceEnvironment(
            manufacturer = Build.MANUFACTURER ?: "",
            brand = Build.BRAND ?: "",
            model = Build.MODEL ?: "",
            sdkInt = Build.VERSION.SDK_INT,
            isTablet = isTablet,
            navigationMode = navMode,
            roleAssistantAvailable = roleAvailable,
            isDefaultAssistant = isDefault,
            hasOverlayPermission = hasOverlay,
            hasAccessibilityEnabled = hasA11y,
            hasMicPermission = hasMic,
            hasNotificationPermission = hasNotif,
            bubbleEnabled = prefs.isBubbleEnabled(),
            isScreenIntelligenceActive = isScreenIntelligenceActive()
        )
    }

    fun getManufacturerProfile(): ManufacturerProfile =
        ManufacturerCompatibility.resolve(Build.MANUFACTURER ?: "", Build.BRAND ?: "")

    fun getMethodStatuses(): List<ActivationMethodStatus> =
        ActivationEvaluator.evaluateAll(detectEnvironment())

    fun canDrawOverlays(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }

    fun isDefaultDigitalAssistant(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val held = runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                rm != null && rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
            }.getOrDefault(false)
            if (held) return true
        }
        return runCatching {
            val assistant = Settings.Secure.getString(context.contentResolver, "assistant").orEmpty()
            val voice = Settings.Secure.getString(context.contentResolver, "voice_interaction_service").orEmpty()
            assistant.contains(context.packageName) || voice.contains(context.packageName)
        }.getOrDefault(false)
    }

    private fun detectNavigationMode(): NavigationMode {
        return runCatching {
            val resId = context.resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
            if (resId == 0) return@runCatching NavigationMode.UNKNOWN
            when (context.resources.getInteger(resId)) {
                0 -> NavigationMode.THREE_BUTTON
                1 -> NavigationMode.TWO_BUTTON
                2 -> NavigationMode.GESTURE
                else -> NavigationMode.UNKNOWN
            }
        }.getOrDefault(NavigationMode.UNKNOWN)
    }

    /**
     * Centralized entry point to activate JARVIS Screen Intelligence from any supported trigger.
     * Enforces duplicate-activation debouncing and reports honest outcomes.
     */
    fun activateScreenIntelligence(
        source: ActivationSource,
        method: ActivationMethod = ActivationMethod.QUICK_SETTINGS_TILE
    ): ActivationResult {
        val now = System.currentTimeMillis()
        if (isScreenIntelligenceActive()) {
            return ActivationResult(
                outcome = ActivationOutcome.ALREADY_ACTIVE,
                method = method,
                message = "Screen Intelligence is already open."
            )
        }
        val prev = lastActivationTimeMs.get()
        if (ActivationEvaluator.shouldDebounce(prev, now)) {
            return ActivationResult(
                outcome = ActivationOutcome.ALREADY_ACTIVE,
                method = method,
                message = "Activation ignored (already opening)."
            )
        }
        lastActivationTimeMs.set(now)
        prefs.setLastActivationSource(source.label)

        return runCatching {
            val intent = Intent(context, ScreenIntelligenceActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(ScreenIntelligenceActivity.EXTRA_ACTIVATION_SOURCE, source.label)
            }
            context.startActivity(intent)
            ActivationResult(
                outcome = ActivationOutcome.ACTIVATED,
                method = method,
                message = "Opened Screen Intelligence via ${source.label}."
            )
        }.getOrElse { err ->
            val fallback = ActivationEvaluator.chooseFallback(detectEnvironment(), method)
            ActivationResult(
                outcome = ActivationOutcome.FAILED,
                method = method,
                message = "Could not launch Screen Intelligence: ${err.message ?: err.javaClass.simpleName}",
                fallbackUsed = fallback
            )
        }
    }

    fun startFloatingBubble(): ActivationResult {
        if (!canDrawOverlays()) {
            return ActivationResult(
                outcome = ActivationOutcome.PERMISSION_REQUIRED,
                method = ActivationMethod.FLOATING_BUBBLE,
                message = "Allow 'Display over other apps' first to show the Floating Bubble."
            )
        }
        prefs.setBubbleEnabled(true)
        return runCatching {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = FloatingBubbleService.ACTION_SHOW
            }
            ContextCompat.startForegroundService(context, intent)
            ActivationResult(
                outcome = ActivationOutcome.ACTIVATED,
                method = ActivationMethod.FLOATING_BUBBLE,
                message = "Floating Bubble enabled."
            )
        }.getOrElse { err ->
            ActivationResult(
                outcome = ActivationOutcome.FAILED,
                method = ActivationMethod.FLOATING_BUBBLE,
                message = "Could not start Floating Bubble: ${err.message ?: err.javaClass.simpleName}"
            )
        }
    }

    fun stopFloatingBubble() {
        prefs.setBubbleEnabled(false)
        runCatching {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = FloatingBubbleService.ACTION_STOP
            }
            context.startService(intent)
        }
        setBubbleRunning(false, context)
    }

    fun createRoleAssistantRequestIntent(): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
                } else null
            }.getOrNull()
        }
        return null
    }

    fun openDefaultAssistantSettings() {
        val candidates = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        launchFirstSupported(candidates)
    }

    fun openOverlayPermissionSettings() {
        val candidates = listOf(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_SETTINGS)
        )
        launchFirstSupported(candidates)
    }

    fun openAccessibilitySettings() {
        launchFirstSupported(
            listOf(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                Intent(Settings.ACTION_SETTINGS)
            )
        )
    }

    fun openAppInfoSettings() {
        launchFirstSupported(
            listOf(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                Intent(Settings.ACTION_SETTINGS)
            )
        )
    }

    fun openSystemGestureSettings() {
        launchFirstSupported(
            listOf(
                Intent("android.settings.GESTURE_SETTINGS"),
                Intent(Settings.ACTION_SETTINGS)
            )
        )
    }

    private fun launchFirstSupported(intents: List<Intent>) {
        for (intent in intents) {
            val started = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return
        }
    }
}

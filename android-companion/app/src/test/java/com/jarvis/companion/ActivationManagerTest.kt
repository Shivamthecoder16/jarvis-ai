package com.jarvis.companion

import com.jarvis.companion.activation.ActivationEvaluator
import com.jarvis.companion.activation.ActivationMethod
import com.jarvis.companion.activation.DeviceEnvironment
import com.jarvis.companion.activation.ManufacturerCompatibility
import com.jarvis.companion.activation.MethodSupport
import com.jarvis.companion.activation.NavigationMode
import com.jarvis.companion.screenintel.ScreenPoint
import com.jarvis.companion.screenintel.SelectionMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivationManagerTest {

    private fun baseEnv(
        manufacturer: String = "realme",
        brand: String = "realme",
        model: String = "realme Pad 2",
        sdkInt: Int = 34,
        isTablet: Boolean = true,
        navigationMode: NavigationMode = NavigationMode.GESTURE,
        roleAssistantAvailable: Boolean = true,
        isDefaultAssistant: Boolean = false,
        hasOverlayPermission: Boolean = false,
        hasAccessibilityEnabled: Boolean = false,
        hasMicPermission: Boolean = true,
        hasNotificationPermission: Boolean = true,
        bubbleEnabled: Boolean = false,
        isScreenIntelligenceActive: Boolean = false
    ) = DeviceEnvironment(
        manufacturer = manufacturer,
        brand = brand,
        model = model,
        sdkInt = sdkInt,
        isTablet = isTablet,
        navigationMode = navigationMode,
        roleAssistantAvailable = roleAssistantAvailable,
        isDefaultAssistant = isDefaultAssistant,
        hasOverlayPermission = hasOverlayPermission,
        hasAccessibilityEnabled = hasAccessibilityEnabled,
        hasMicPermission = hasMicPermission,
        hasNotificationPermission = hasNotificationPermission,
        bubbleEnabled = bubbleEnabled,
        isScreenIntelligenceActive = isScreenIntelligenceActive
    )

    @Test
    fun manufacturerCompatibility_resolvesKnownOems() {
        assertEquals("google", ManufacturerCompatibility.resolve("Google", "google").manufacturerKey)
        assertEquals("samsung", ManufacturerCompatibility.resolve("samsung", "Samsung").manufacturerKey)
        assertEquals("oneplus", ManufacturerCompatibility.resolve("OnePlus", "OnePlus").manufacturerKey)
        assertEquals("realme", ManufacturerCompatibility.resolve("realme", "realme").manufacturerKey)
        assertEquals("oppo", ManufacturerCompatibility.resolve("OPPO", "OPPO").manufacturerKey)
        assertEquals("xiaomi", ManufacturerCompatibility.resolve("Xiaomi", "Redmi").manufacturerKey)
        assertEquals("xiaomi", ManufacturerCompatibility.resolve("Xiaomi", "POCO").manufacturerKey)

        val generic = ManufacturerCompatibility.resolve("AcmePhone", "acme")
        assertEquals("generic", generic.manufacturerKey)
        assertEquals(MethodSupport.UNSUPPORTED, generic.powerButtonSupport)
    }

    @Test
    fun evaluateAll_gestureNavigationEnablesCornerSwipeAndDisablesHomeLongPress() {
        val statuses = ActivationEvaluator.evaluateAll(
            baseEnv(navigationMode = NavigationMode.GESTURE, isDefaultAssistant = true)
        ).associateBy { it.method }

        assertEquals(MethodSupport.SUPPORTED, statuses[ActivationMethod.DEFAULT_ASSISTANT]?.support)
        assertTrue(statuses[ActivationMethod.DEFAULT_ASSISTANT]?.isReady == true)

        assertEquals(MethodSupport.SUPPORTED, statuses[ActivationMethod.GESTURE_ASSISTANT]?.support)
        assertTrue(statuses[ActivationMethod.GESTURE_ASSISTANT]?.isEnabled == true)

        assertEquals(MethodSupport.UNSUPPORTED, statuses[ActivationMethod.HOME_LONG_PRESS]?.support)
        assertFalse(statuses[ActivationMethod.HOME_LONG_PRESS]?.isEnabled == true)
    }

    @Test
    fun evaluateAll_threeButtonNavigationEnablesHomeLongPressAndDisablesCornerSwipe() {
        val statuses = ActivationEvaluator.evaluateAll(
            baseEnv(navigationMode = NavigationMode.THREE_BUTTON, isDefaultAssistant = true)
        ).associateBy { it.method }

        assertEquals(MethodSupport.SUPPORTED, statuses[ActivationMethod.HOME_LONG_PRESS]?.support)
        assertTrue(statuses[ActivationMethod.HOME_LONG_PRESS]?.isEnabled == true)

        assertEquals(MethodSupport.UNSUPPORTED, statuses[ActivationMethod.GESTURE_ASSISTANT]?.support)
        assertFalse(statuses[ActivationMethod.GESTURE_ASSISTANT]?.isEnabled == true)
    }

    @Test
    fun evaluateAll_android10RoleUnavailableFallsBackToConditional() {
        val statuses = ActivationEvaluator.evaluateAll(
            baseEnv(sdkInt = 29, roleAssistantAvailable = false, isDefaultAssistant = false)
        ).associateBy { it.method }

        val defaultStatus = statuses[ActivationMethod.DEFAULT_ASSISTANT]
        assertNotNull(defaultStatus)
        assertEquals(MethodSupport.CONDITIONAL, defaultStatus?.support)
        assertFalse(defaultStatus?.isReady == true)
        assertEquals("Default assistant role", defaultStatus?.permissionLabel)
    }

    @Test
    fun evaluateAll_bubbleAndAccessibilityReflectPermissionStates() {
        val off = ActivationEvaluator.evaluateAll(
            baseEnv(hasOverlayPermission = false, bubbleEnabled = true, hasAccessibilityEnabled = false)
        ).associateBy { it.method }
        assertFalse(off[ActivationMethod.FLOATING_BUBBLE]?.isReady == true)
        assertFalse(off[ActivationMethod.FLOATING_BUBBLE]?.isEnabled == true)
        assertFalse(off[ActivationMethod.ACCESSIBILITY_SHORTCUT]?.isEnabled == true)

        val on = ActivationEvaluator.evaluateAll(
            baseEnv(hasOverlayPermission = true, bubbleEnabled = true, hasAccessibilityEnabled = true)
        ).associateBy { it.method }
        assertTrue(on[ActivationMethod.FLOATING_BUBBLE]?.isReady == true)
        assertTrue(on[ActivationMethod.FLOATING_BUBBLE]?.isEnabled == true)
        assertTrue(on[ActivationMethod.ACCESSIBILITY_SHORTCUT]?.isEnabled == true)
    }

    @Test
    fun chooseFallback_skipsFailedMethodAndPrefersAvailableReliableOption() {
        val env = baseEnv(hasOverlayPermission = true, bubbleEnabled = true, isDefaultAssistant = true)
        assertEquals(
            ActivationMethod.QUICK_SETTINGS_TILE,
            ActivationEvaluator.chooseFallback(env, failed = ActivationMethod.POWER_BUTTON)
        )
        assertEquals(
            ActivationMethod.FLOATING_BUBBLE,
            ActivationEvaluator.chooseFallback(env, failed = ActivationMethod.QUICK_SETTINGS_TILE)
        )
    }

    @Test
    fun shouldDebounce_preventsDuplicateActivationWithinCooldown() {
        assertFalse(ActivationEvaluator.shouldDebounce(lastActivationMs = 0L, nowMs = 500L))
        assertTrue(ActivationEvaluator.shouldDebounce(lastActivationMs = 1000L, nowMs = 1500L, cooldownMs = 1200L))
        assertFalse(ActivationEvaluator.shouldDebounce(lastActivationMs = 1000L, nowMs = 2500L, cooldownMs = 1200L))
    }

    @Test
    fun isQuickTileActive_reflectsScreenIntelOrBubbleState() {
        assertFalse(ActivationEvaluator.isQuickTileActive(false, false))
        assertTrue(ActivationEvaluator.isQuickTileActive(true, false))
        assertTrue(ActivationEvaluator.isQuickTileActive(false, true))
        assertTrue(ActivationEvaluator.isQuickTileActive(true, true))
    }

    @Test
    fun selectionMath_computesClampedBoundsAndRejectsTinyTaps() {
        val bounds = SelectionMath.computeCropBounds(
            points = listOf(ScreenPoint(100f, 200f), ScreenPoint(300f, 600f)),
            viewWidth = 500f,
            viewHeight = 1000f,
            bitmapWidth = 1000,
            bitmapHeight = 2000
        )
        assertNotNull(bounds)
        assertEquals(200, bounds!!.left)
        assertEquals(400, bounds.top)
        assertEquals(400, bounds.width)
        assertEquals(800, bounds.height)

        // Out-of-bounds drag gets clamped safely
        val clamped = SelectionMath.computeCropBounds(
            points = listOf(ScreenPoint(-50f, -50f), ScreenPoint(999f, 999f)),
            viewWidth = 500f,
            viewHeight = 500f,
            bitmapWidth = 1000,
            bitmapHeight = 1000
        )
        assertNotNull(clamped)
        assertEquals(0, clamped!!.left)
        assertEquals(0, clamped.top)
        assertEquals(1000, clamped.width)
        assertEquals(1000, clamped.height)

        // Tiny accidental tap is rejected
        val tiny = SelectionMath.computeCropBounds(
            points = listOf(ScreenPoint(100f, 100f), ScreenPoint(105f, 105f)),
            viewWidth = 500f,
            viewHeight = 1000f,
            bitmapWidth = 1000,
            bitmapHeight = 2000
        )
        assertNull(tiny)
    }
}

package com.jarvis.companion.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jarvis.companion.activation.ActivationManager
import com.jarvis.companion.activation.ActivationMethod
import com.jarvis.companion.activation.ActivationOutcome
import com.jarvis.companion.activation.ActivationSource
import com.jarvis.companion.activation.MethodSupport
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisAmber
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet

@Composable
fun AssistantActivationScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val manager = remember { ActivationManager(context) }

    var env by remember { mutableStateOf(manager.detectEnvironment()) }
    var statuses by remember { mutableStateOf(manager.getMethodStatuses()) }
    val profile = remember { manager.getManufacturerProfile() }
    var onboardingDismissed by remember { mutableStateOf(manager.prefs.isOnboardingDismissed()) }
    var showTroubleshooting by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        env = manager.detectEnvironment()
        statuses = manager.getMethodStatuses()
    }

    // Re-check permissions & roles whenever the user returns from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refresh()
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        feedback = if (granted) "Microphone permission granted for voice questions." else "Microphone denied — you can still type questions anytime."
        refresh()
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        refresh()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Onboarding privacy banner
        if (!onboardingDismissed) {
            LiquidGlassSurface(
                cornerRadius = 20.dp,
                tintAlpha = 0.62f,
                borderAlpha = 0.28f,
                accentGlow = JarvisViolet,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(20.dp))
                        Text(
                            "Summon JARVIS From Anywhere",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        "Pick whichever shortcut works best on your device — Default Assistant, Home button, Gesture, Quick Settings Tile, Accessibility Shortcut, or the optional Floating Bubble.\n\nPrivacy first: JARVIS never watches or captures your screen in the background. It only takes a single frame when you tap Capture Screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            manager.prefs.setOnboardingDismissed(true)
                            onboardingDismissed = true
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Got it", color = JarvisCyan)
                    }
                }
            }
        }

        // Device compatibility summary card
        LiquidGlassSurface(
            cornerRadius = 20.dp,
            tintAlpha = 0.56f,
            borderAlpha = 0.24f,
            accentGlow = JarvisCyan,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${profile.displayName} · ${if (env.isTablet) "Tablet" else "Phone"}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "${env.model} · Android API ${env.sdkInt} · ${env.navigationMode.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { refresh() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status", tint = JarvisCyan)
                }
            }
        }

        // Test Screen Intelligence button
        Button(
            onClick = {
                val res = manager.activateScreenIntelligence(
                    source = ActivationSource.IN_APP_TEST,
                    method = ActivationMethod.QUICK_SETTINGS_TILE
                )
                feedback = res.message
            },
            colors = ButtonDefaults.buttonColors(containerColor = JarvisViolet),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Test Screen Intelligence Now", fontWeight = FontWeight.SemiBold)
        }

        if (!feedback.isNullOrBlank()) {
            LiquidGlassSurface(
                cornerRadius = 14.dp,
                tintAlpha = 0.54f,
                borderAlpha = 0.22f,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    feedback!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = JarvisCyan,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Individual activation method cards
        statuses.forEach { st ->
            val badgeText = when {
                st.isEnabled && st.isReady -> "Active"
                st.support == MethodSupport.UNSUPPORTED -> "Unsupported"
                st.permissionLabel != null -> "Setup Needed"
                st.support == MethodSupport.CONDITIONAL -> "Device Dependent"
                else -> "Ready"
            }
            val badgeColor = when {
                st.isEnabled && st.isReady -> JarvisEmerald
                st.support == MethodSupport.UNSUPPORTED -> JarvisRose
                st.permissionLabel != null || st.support == MethodSupport.CONDITIONAL -> JarvisAmber
                else -> JarvisCyan
            }

            LiquidGlassSurface(
                cornerRadius = 20.dp,
                tintAlpha = 0.55f,
                borderAlpha = 0.22f,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            st.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Text(
                        st.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!st.limitationNote.isNullOrBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = JarvisAmber, modifier = Modifier.size(15.dp).padding(top = 1.dp))
                            Text(
                                st.limitationNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        st.setupHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisCyan
                    )

                    when (st.method) {
                        ActivationMethod.DEFAULT_ASSISTANT -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val req = manager.createRoleAssistantRequestIntent()
                                        if (req != null) {
                                            runCatching { roleLauncher.launch(req) }
                                                .onFailure { manager.openDefaultAssistantSettings() }
                                        } else {
                                            manager.openDefaultAssistantSettings()
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(if (env.isDefaultAssistant) "Manage Default" else "Set as Default")
                                }
                            }
                        }

                        ActivationMethod.HOME_LONG_PRESS,
                        ActivationMethod.GESTURE_ASSISTANT,
                        ActivationMethod.POWER_BUTTON -> {
                            OutlinedButton(
                                onClick = { manager.openSystemGestureSettings() },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Open System Settings")
                            }
                        }

                        ActivationMethod.QUICK_SETTINGS_TILE -> {
                            OutlinedButton(
                                onClick = {
                                    val res = manager.activateScreenIntelligence(
                                        source = ActivationSource.QUICK_SETTINGS_TILE,
                                        method = ActivationMethod.QUICK_SETTINGS_TILE
                                    )
                                    feedback = res.message
                                },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Preview Screen Intelligence")
                            }
                        }

                        ActivationMethod.ACCESSIBILITY_SHORTCUT -> {
                            OutlinedButton(
                                onClick = { manager.openAccessibilitySettings() },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(if (env.hasAccessibilityEnabled) "Manage Accessibility" else "Open Accessibility Settings")
                            }
                        }

                        ActivationMethod.FLOATING_BUBBLE -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    if (env.bubbleEnabled && env.hasOverlayPermission) "Bubble is visible" else "Bubble is hidden",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Switch(
                                    checked = env.bubbleEnabled && env.hasOverlayPermission,
                                    onCheckedChange = { enable ->
                                        if (enable) {
                                            if (!manager.canDrawOverlays()) {
                                                feedback = "Please allow 'Display over other apps' first, then switch the bubble on."
                                                manager.openOverlayPermissionSettings()
                                            } else {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !env.hasNotificationPermission) {
                                                    runCatching { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                                }
                                                val res = manager.startFloatingBubble()
                                                feedback = res.message
                                                if (res.outcome == ActivationOutcome.PERMISSION_REQUIRED) {
                                                    manager.openOverlayPermissionSettings()
                                                }
                                            }
                                        } else {
                                            manager.stopFloatingBubble()
                                            feedback = "Floating Bubble hidden."
                                        }
                                        refresh()
                                    }
                                )
                            }
                            if (!env.hasOverlayPermission) {
                                OutlinedButton(
                                    onClick = { manager.openOverlayPermissionSettings() },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Allow Display Over Other Apps")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Permissions Summary Card
        LiquidGlassSurface(
            cornerRadius = 20.dp,
            tintAlpha = 0.56f,
            borderAlpha = 0.24f,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Permissions",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                PermissionRow("Default Digital Assistant", env.isDefaultAssistant) { manager.openDefaultAssistantSettings() }
                PermissionRow("Display Over Other Apps (Bubble)", env.hasOverlayPermission) { manager.openOverlayPermissionSettings() }
                PermissionRow("Accessibility Shortcut (Optional)", env.hasAccessibilityEnabled) { manager.openAccessibilitySettings() }
                PermissionRow("Microphone (Voice Questions)", env.hasMicPermission) {
                    runCatching { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                        .onFailure { manager.openAppInfoSettings() }
                }
            }
        }

        // Collapsible Troubleshooting Card
        LiquidGlassSurface(
            cornerRadius = 20.dp,
            tintAlpha = 0.52f,
            borderAlpha = 0.22f,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTroubleshooting = !showTroubleshooting },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Troubleshooting & Compatibility",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        if (showTroubleshooting) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = showTroubleshooting) {
                    Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "• ${profile.troubleshootingTip}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "• Banking, UPI, OTP, and password screens block screen capture by Android security design. JARVIS never tries to bypass those protections.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "• If Power-button hold does not list JARVIS on your phone, your manufacturer restricts that button. Use the Quick Settings Tile or Floating Bubble instead — both work across almost every Android device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = { manager.openAppInfoSettings() },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Open App Info / Battery Settings")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onConfigure: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = if (granted) JarvisEmerald else Color(0xFF6B7280),
                modifier = Modifier.size(18.dp)
            )
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
        TextButton(onClick = onConfigure) {
            Text(if (granted) "Manage" else "Allow", color = JarvisCyan, style = MaterialTheme.typography.labelMedium)
        }
    }
}

package com.jarvis.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet
import com.jarvis.companion.update.AppUpdateChecker
import com.jarvis.companion.update.ReleaseInfo
import kotlinx.coroutines.launch

/**
 * Clean Liquid Glass Settings screen designed for everyday users.
 * Technical connection & diagnostic controls remain available inside the
 * collapsed "Advanced" section so nothing is lost.
 */
@Composable
fun SettingsScreen(
    heartbeatSeconds: Int,
    autoReconnect: Boolean,
    onUpdateHeartbeat: (Int) -> Unit,
    onUpdateAutoReconnect: (Boolean) -> Unit,
    onUnpair: () -> Unit,
    onOpenManualPairing: (() -> Unit)? = null,
    onOpenDevices: (() -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    onOpenAssistantActivation: (() -> Unit)? = null,
    darkTheme: Boolean = true,
    onToggleTheme: (() -> Unit)? = null,
    reduceMotion: Boolean = false,
    onToggleReduceMotion: (() -> Unit)? = null,
    autoSpeak: Boolean = false,
    onToggleAutoSpeak: (() -> Unit)? = null
) {
    var showAdvanced by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { AppUpdateChecker.getCurrentVersionName(context) }
    var autoCheckUpdates by remember { mutableStateOf(AppUpdateChecker.isAutoCheckEnabled(context)) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (onOpenAssistantActivation != null) {
            LiquidGlassSurface(
                cornerRadius = 20.dp,
                tintAlpha = 0.60f,
                borderAlpha = 0.30f,
                accentGlow = JarvisCyan,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Assistant Activation",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Set up how you launch JARVIS from anywhere — Default Assistant, Quick Settings tile, Accessibility Shortcut, floating bubble, and Screen Intelligence.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onOpenAssistantActivation,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisViolet),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Text("Open Assistant Setup", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (onToggleTheme != null || onToggleReduceMotion != null) {
            LiquidGlassSurface(
                cornerRadius = 20.dp,
                tintAlpha = 0.56f,
                borderAlpha = 0.24f,
                accentGlow = JarvisViolet,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (onToggleTheme != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Dark Mode",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Easier on the eyes in low light",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(checked = darkTheme, onCheckedChange = { onToggleTheme() })
                        }
                    }
                    if (onToggleReduceMotion != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Reduce Motion",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Pause flowing background ribbons to save battery",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(checked = reduceMotion, onCheckedChange = { onToggleReduceMotion() })
                        }
                    }
                    if (onToggleAutoSpeak != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Speak Replies",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Read JARVIS replies aloud automatically",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(checked = autoSpeak, onCheckedChange = { onToggleAutoSpeak() })
                        }
                    }
                }
            }
        }

        LiquidGlassSurface(
            cornerRadius = 20.dp,
            tintAlpha = 0.56f,
            borderAlpha = 0.26f,
            accentGlow = JarvisBlue,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "App Updates",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Current version: v$currentVersion",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = autoCheckUpdates,
                        onCheckedChange = { enabled ->
                            autoCheckUpdates = enabled
                            AppUpdateChecker.setAutoCheckEnabled(context, enabled)
                        }
                    )
                }
                Text(
                    "Notify automatically when a new APK release is published on GitHub.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )

                Button(
                    onClick = {
                        if (checkingUpdate) return@Button
                        checkingUpdate = true
                        updateError = null
                        scope.launch {
                            AppUpdateChecker.checkForUpdates(context)
                                .onSuccess { info ->
                                    updateInfo = info
                                    if (info.isUpdateAvailable) {
                                        AppUpdateChecker.notifyUpdateAvailable(context, info, onlyIfNew = false)
                                    }
                                }
                                .onFailure { err ->
                                    updateError = err.message ?: "Could not check for updates."
                                }
                            checkingUpdate = false
                        }
                    },
                    enabled = !checkingUpdate,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisViolet),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (checkingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Checking...", fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("Check for Updates", fontWeight = FontWeight.SemiBold)
                    }
                }

                val info = updateInfo
                if (info != null) {
                    if (info.isUpdateAvailable) {
                        Text(
                            "New update available: ${info.tagName}",
                            color = JarvisCyan,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (info.notes.isNotBlank()) {
                            Text(
                                info.notes.take(220),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                if (downloadingUpdate) return@OutlinedButton
                                val apkUrl = info.apkDownloadUrl
                                if (apkUrl.isNullOrBlank()) {
                                    AppUpdateChecker.openReleaseUrl(context, info.releaseUrl)
                                    return@OutlinedButton
                                }
                                downloadingUpdate = true
                                downloadProgress = 0
                                updateError = null
                                scope.launch {
                                    val result = AppUpdateChecker.downloadAndInstallApk(
                                        context = context,
                                        apkUrl = apkUrl,
                                        fileName = "JARVIS-AI-${info.tagName}.apk",
                                        onProgress = { pct -> downloadProgress = pct }
                                    )
                                    result.onFailure { err ->
                                        updateError = "${err.message ?: "In-app install failed."} Opening browser instead."
                                        AppUpdateChecker.openReleaseUrl(context, apkUrl)
                                    }
                                    downloadingUpdate = false
                                }
                            },
                            enabled = !downloadingUpdate,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            if (downloadingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = JarvisCyan,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (downloadProgress > 0) "Downloading $downloadProgress%..." else "Downloading...",
                                    color = JarvisCyan,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Text("Download & Install ${info.tagName}", color = JarvisCyan, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Text(
                            "You're up to date! (Latest: ${info.tagName.ifBlank { "v$currentVersion" }})",
                            color = JarvisEmerald,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (!updateError.isNullOrBlank()) {
                    Text(
                        updateError!!,
                        color = JarvisRose,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        LiquidGlassSurface(
            cornerRadius = 20.dp,
            tintAlpha = 0.52f,
            borderAlpha = 0.22f,
            accentGlow = JarvisCyan,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "About JARVIS",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "Your AI assistant for chatting, organizing projects, and opening apps on this device.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        TextButton(
            onClick = { showAdvanced = !showAdvanced },
            modifier = Modifier.align(Alignment.Start)
        ) {
            Text(
                if (showAdvanced) "Hide Advanced Options" else "Show Advanced Options",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (showAdvanced) {
            LiquidGlassSurface(
                cornerRadius = 20.dp,
                tintAlpha = 0.56f,
                borderAlpha = 0.24f,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Advanced Options",
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (onOpenDiagnostics != null) {
                        OutlinedButton(
                            onClick = onOpenDiagnostics,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Text("Agent Diagnostics")
                        }
                    }
                }
            }
        }
    }
}

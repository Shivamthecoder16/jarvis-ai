package com.jarvis.companion.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.companion.ui.components.GlassSectionLabel
import com.jarvis.companion.ui.components.GlassSettingRow
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCrimson
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisPurple
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet
import com.jarvis.companion.update.AppUpdateChecker
import com.jarvis.companion.update.ReleaseInfo
import kotlinx.coroutines.launch

/**
 * Spatial Glass 2.0 Settings screen inspired by flagship AI & iOS control centers.
 * Keeps 100% of existing settings, auto-update checker, and in-app APK installer intact.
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

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = JarvisMagenta,
        uncheckedThumbColor = Color.White.copy(alpha = 0.72f),
        uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
        uncheckedBorderColor = Color.White.copy(alpha = 0.22f)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onOpenAssistantActivation != null) {
            GlassSectionLabel("Assistant")
            LiquidGlassSurface(
                cornerRadius = 24.dp,
                tintAlpha = 0.56f,
                borderAlpha = 0.28f,
                accentGlow = JarvisMagenta,
                modifier = Modifier.fillMaxWidth()
            ) {
                GlassSettingRow(
                    icon = Icons.Rounded.AutoAwesome,
                    iconTint = JarvisMagenta,
                    title = "Assistant Activation",
                    subtitle = "Default assistant, Quick Settings tile, floating bubble & Screen Intelligence",
                    showChevron = true,
                    onClick = onOpenAssistantActivation
                )
            }
        }

        if (onToggleTheme != null || onToggleReduceMotion != null || onToggleAutoSpeak != null) {
            GlassSectionLabel("Appearance & Voice")
            LiquidGlassSurface(
                cornerRadius = 24.dp,
                tintAlpha = 0.54f,
                borderAlpha = 0.26f,
                accentGlow = JarvisCyan,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    var needsDivider = false
                    if (onToggleTheme != null) {
                        GlassSettingRow(
                            icon = Icons.Rounded.DarkMode,
                            iconTint = JarvisViolet,
                            title = "Dark Mode",
                            subtitle = "Obsidian canvas at rest, live aurora while answering",
                            trailing = {
                                Switch(checked = darkTheme, onCheckedChange = { onToggleTheme() }, colors = switchColors)
                            }
                        )
                        needsDivider = true
                    }
                    if (onToggleReduceMotion != null) {
                        if (needsDivider) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = Color.White.copy(alpha = 0.08f)
                            )
                        }
                        GlassSettingRow(
                            icon = Icons.Rounded.MotionPhotosOff,
                            iconTint = JarvisCyan,
                            title = "Reduce Motion",
                            subtitle = "Pause live aurora waves to save battery",
                            trailing = {
                                Switch(checked = reduceMotion, onCheckedChange = { onToggleReduceMotion() }, colors = switchColors)
                            }
                        )
                        needsDivider = true
                    }
                    if (onToggleAutoSpeak != null) {
                        if (needsDivider) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = Color.White.copy(alpha = 0.08f)
                            )
                        }
                        GlassSettingRow(
                            icon = Icons.Rounded.RecordVoiceOver,
                            iconTint = JarvisBlue,
                            title = "Speak Replies",
                            subtitle = "Read JARVIS answers aloud automatically",
                            trailing = {
                                Switch(checked = autoSpeak, onCheckedChange = { onToggleAutoSpeak() }, colors = switchColors)
                            }
                        )
                    }
                }
            }
        }

        GlassSectionLabel("Updates")
        LiquidGlassSurface(
            cornerRadius = 24.dp,
            tintAlpha = 0.56f,
            borderAlpha = 0.28f,
            accentGlow = JarvisBlue,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                GlassSettingRow(
                    icon = Icons.Rounded.SystemUpdate,
                    iconTint = JarvisEmerald,
                    title = "Auto-Check Updates",
                    subtitle = "Installed version: v$currentVersion",
                    trailing = {
                        Switch(
                            checked = autoCheckUpdates,
                            onCheckedChange = { enabled ->
                                autoCheckUpdates = enabled
                                AppUpdateChecker.setAutoCheckEnabled(context, enabled)
                            },
                            colors = switchColors
                        )
                    }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = Color.White.copy(alpha = 0.08f)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(listOf(JarvisCrimson, JarvisMagenta, JarvisBlue))
                            )
                    ) {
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
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (checkingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Checking Releases...", color = Color.White, fontWeight = FontWeight.SemiBold)
                            } else {
                                Text("Check for Updates", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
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
                                    color = Color.White.copy(alpha = 0.68f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (downloadingUpdate) {
                                LinearProgressIndicator(
                                    progress = (downloadProgress / 100f).coerceIn(0f, 1f),
                                    color = JarvisMagenta,
                                    trackColor = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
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
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                if (downloadingUpdate) {
                                    Text(
                                        if (downloadProgress > 0) "Downloading $downloadProgress%..." else "Downloading...",
                                        color = JarvisCyan,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                } else {
                                    androidx.compose.material3.Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = JarvisCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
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
        }

        GlassSectionLabel("About")
        LiquidGlassSurface(
            cornerRadius = 24.dp,
            tintAlpha = 0.50f,
            borderAlpha = 0.22f,
            accentGlow = JarvisPurple,
            modifier = Modifier.fillMaxWidth()
        ) {
            GlassSettingRow(
                icon = Icons.Rounded.Info,
                iconTint = JarvisPurple,
                title = "JARVIS AI · v$currentVersion",
                subtitle = "Your personal AI agent for chat, search, PDFs, images & device actions."
            )
        }

        if (onOpenDiagnostics != null) {
            TextButton(
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier.align(Alignment.Start).padding(top = 4.dp)
            ) {
                androidx.compose.material3.Icon(
                    Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.56f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (showAdvanced) "Hide Advanced" else "Advanced Options",
                    color = Color.White.copy(alpha = 0.62f)
                )
            }

            if (showAdvanced) {
                LiquidGlassSurface(
                    cornerRadius = 24.dp,
                    tintAlpha = 0.54f,
                    borderAlpha = 0.24f,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GlassSettingRow(
                        icon = Icons.Rounded.BugReport,
                        iconTint = JarvisCyan,
                        title = "Agent Diagnostics",
                        subtitle = "Inspect device action status and run self-checks",
                        showChevron = true,
                        onClick = onOpenDiagnostics
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}

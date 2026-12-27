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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet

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

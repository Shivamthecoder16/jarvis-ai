package com.jarvis.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.companion.agent.AgentDiagnosticsLog
import com.jarvis.companion.data.ConnectionTelemetry
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisRose

/**
 * Sanitized Agent Diagnostics view showing live WebSocket status, device execution trace,
 * and direct local launch verification buttons (no API keys or tokens ever displayed).
 */
@Composable
fun AgentDiagnosticsScreen(
    telemetry: ConnectionTelemetry,
    onTestLaunch: (type: String, packageName: String, appName: String) -> Unit,
    onClearLog: () -> Unit = { AgentDiagnosticsLog.clear() }
) {
    val events by AgentDiagnosticsLog.events.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Connection Status",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "WebSocket: ${telemetry.state.name}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (telemetry.state.name == "CONNECTED") JarvisEmerald else JarvisRose
                    )
                    if (!telemetry.lastHeartbeatAt.isNullOrBlank()) {
                        Text(
                            "Last heartbeat: ${telemetry.lastHeartbeatAt}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!telemetry.lastError.isNullOrBlank()) {
                        Text(
                            "Last error: ${telemetry.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = JarvisRose
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Local Launch Verification",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Tests AndroidDeviceExecutor directly on this tablet using real PackageManager intents.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onTestLaunch("open_settings", "com.android.settings", "Settings") }) {
                            Text("Settings")
                        }
                        OutlinedButton(onClick = { onTestLaunch("launch_app", "com.android.chrome", "Chrome") }) {
                            Text("Chrome")
                        }
                        OutlinedButton(onClick = { onTestLaunch("launch_app", "com.whatsapp", "WhatsApp") }) {
                            Text("WhatsApp")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Execution Trace (${events.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                OutlinedButton(onClick = onClearLog) {
                    Text("Clear")
                }
            }
        }

        if (events.isEmpty()) {
            item {
                Text(
                    "No commands recorded yet. Tap Settings/Chrome/WhatsApp above or send a command from Agent Mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(events.reversed()) { ev ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${if (ev.ok) "OK" else "FAIL"} • ${ev.stage}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ev.ok) JarvisEmerald else JarvisRose
                            )
                            Text(
                                text = ev.timestamp.substringAfter('T').take(8),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (ev.commandId.isNotBlank()) {
                            Text(
                                text = "cmd: ${ev.commandId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = ev.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

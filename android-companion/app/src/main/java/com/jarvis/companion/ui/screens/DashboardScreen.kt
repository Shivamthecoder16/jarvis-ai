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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.companion.agent.JarvisAccessibilityService
import com.jarvis.companion.data.ConnectionState
import com.jarvis.companion.data.ConnectionTelemetry
import com.jarvis.companion.data.PairedCredentials
import com.jarvis.companion.ui.theme.JarvisAmber
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisSurface
import com.jarvis.companion.ui.theme.JarvisTextSecondary

@Composable
fun DashboardScreen(
    credentials: PairedCredentials,
    telemetry: ConnectionTelemetry,
    onReconnect: () -> Unit,
    onSendHeartbeat: () -> Unit,
    onRefreshDevice: () -> Unit
) {
    val stateColor = when (telemetry.state) {
        ConnectionState.CONNECTED -> JarvisEmerald
        ConnectionState.CONNECTING, ConnectionState.RECONNECTING -> JarvisAmber
        ConnectionState.AUTH_EXPIRED, ConnectionState.ERROR -> JarvisRose
        ConnectionState.DISCONNECTED -> JarvisTextSecondary
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = credentials.deviceName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "● ${telemetry.state.name.lowercase().replaceFirstChar { it.uppercase() }}",
                color = stateColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium
            )
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Connection", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                Text("Device ID: ${credentials.deviceId}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text("Server: ${credentials.serverUrl}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text("Last heartbeat: ${telemetry.lastHeartbeatAt}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text("Reconnect attempt: ${telemetry.reconnectAttempt}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (!telemetry.lastError.isNullOrBlank()) {
                    Text("Error: ${telemetry.lastError}", color = JarvisRose, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onSendHeartbeat,
                enabled = telemetry.state == ConnectionState.CONNECTED,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text("Heartbeat")
            }
            OutlinedButton(
                onClick = onReconnect,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text("Reconnect")
            }
        }

        OutlinedButton(
            onClick = onRefreshDevice,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Verify Device Connection")
        }

        // Phase 4: Visible, opt-in Screen Use & Device Control status
        val context = androidx.compose.ui.platform.LocalContext.current
        var armed by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(com.jarvis.companion.agent.JarvisAccessibilityService.isArmed())
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Screen Use & Device Control", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = if (armed) "● Armed" else "● Off",
                        color = if (armed) JarvisEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Text(
                    text = "Opt-in only. Banking, UPI, OTP, and password screens are automatically blocked.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            if (armed) {
                                com.jarvis.companion.agent.JarvisAccessibilityService.emergencyStop()
                                armed = false
                            } else {
                                com.jarvis.companion.agent.JarvisAccessibilityService.arm()
                                armed = true
                            }
                        },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = if (armed) JarvisRose else MaterialTheme.colorScheme.primary
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Text(if (armed) "Stop" else "Arm Session")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                )
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Text("Accessibility")
                    }
                }
            }
        }
    }
}

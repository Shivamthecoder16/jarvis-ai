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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Connection Dashboard",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(credentials.deviceName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(telemetry.state.name, color = stateColor, fontWeight = FontWeight.Bold)
                }
                Text("Device ID: ${credentials.deviceId}", color = JarvisTextSecondary)
                Text("Server: ${credentials.serverUrl}", color = JarvisTextSecondary)
                Text("WebSocket: ${credentials.wsUrl}", color = JarvisTextSecondary)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Heartbeat Telemetry", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                Text("Last Heartbeat Ack: ${telemetry.lastHeartbeatAt}", color = JarvisTextSecondary)
                Text("Last Server Time: ${telemetry.lastServerTime}", color = JarvisTextSecondary)
                Text("Reconnect Attempt: ${telemetry.reconnectAttempt}", color = JarvisTextSecondary)
                if (!telemetry.lastError.isNullOrBlank()) {
                    Text("Last Error: ${telemetry.lastError}", color = JarvisRose)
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
                Text("Send Heartbeat")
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
            Text("Verify Device Token (/api/devices/me)")
        }
    }
}

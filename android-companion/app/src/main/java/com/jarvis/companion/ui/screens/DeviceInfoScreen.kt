package com.jarvis.companion.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.companion.data.DeviceInfo
import com.jarvis.companion.data.PairedCredentials
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisSurface
import com.jarvis.companion.ui.theme.JarvisTextSecondary

@Composable
fun DeviceInfoScreen(
    credentials: PairedCredentials,
    deviceInfo: DeviceInfo?
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Device Information",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Local Hardware", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                Text("Display Name: ${credentials.deviceName}", color = JarvisTextSecondary)
                Text("Manufacturer: ${Build.MANUFACTURER}", color = JarvisTextSecondary)
                Text("Model: ${Build.MODEL}", color = JarvisTextSecondary)
                Text("Android Version: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})", color = JarvisTextSecondary)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Server Binding", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                Text("Device ID: ${credentials.deviceId}", color = JarvisTextSecondary)
                Text("Token Status: ${deviceInfo?.status ?: "active"}", color = JarvisTextSecondary)
                Text("Online on Server: ${if (deviceInfo?.online == true) "Yes" else "Pending"}", color = JarvisTextSecondary)
                Text("Last Seen: ${deviceInfo?.lastSeenAt?.ifBlank { "—" } ?: "—"}", color = JarvisTextSecondary)
                Text("Token Expires: ${credentials.tokenExpiresAt.ifBlank { "—" }}", color = JarvisTextSecondary)
            }
        }
    }
}

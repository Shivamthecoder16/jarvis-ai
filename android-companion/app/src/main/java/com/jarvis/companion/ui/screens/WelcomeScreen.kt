package com.jarvis.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisSurface
import com.jarvis.companion.ui.theme.JarvisTextSecondary

@Composable
fun WelcomeScreen(onStartPairing: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = "JARVIS Companion",
            tint = JarvisCyan,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "JARVIS COMPANION",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Securely pair your realme Pad 2 (Android 14) with your JARVIS AI assistant using a short-lived one-time code.",
            style = MaterialTheme.typography.bodyLarge,
            color = JarvisTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 520.dp)
        )
        Spacer(modifier = Modifier.height(24.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Phase 1A + 1B Security Boundaries", fontWeight = FontWeight.SemiBold, color = JarvisCyan)
                Text("• Encrypted HTTPS / WSS transport only", color = JarvisTextSecondary)
                Text("• One-time pairing code + Keystore-encrypted device token", color = JarvisTextSecondary)
                Text("• Zero server secrets or AI API keys stored in the APK", color = JarvisTextSecondary)
                Text("• No AccessibilityService, screen capture, or device control", color = JarvisTextSecondary)
            }
        }
        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = onStartPairing,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().height(52.dp)
        ) {
            Text("Pair This Device", style = MaterialTheme.typography.titleMedium)
        }
    }
}

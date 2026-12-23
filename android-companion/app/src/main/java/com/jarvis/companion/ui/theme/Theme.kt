package com.jarvis.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val JarvisVoid = Color(0xFF050A14)
val JarvisSurface = Color(0xFF0E192D)
val JarvisSurfaceVariant = Color(0xFF13223B)
val JarvisCyan = Color(0xFF22D3EE)
val JarvisBlue = Color(0xFF3B82F6)
val JarvisEmerald = Color(0xFF10B981)
val JarvisAmber = Color(0xFFF59E0B)
val JarvisRose = Color(0xFFF43F5E)
val JarvisTextPrimary = Color(0xFFEEF6FF)
val JarvisTextSecondary = Color(0xFF9BB3CF)

private val JarvisColorScheme = darkColorScheme(
    primary = JarvisCyan,
    onPrimary = Color(0xFF031520),
    secondary = JarvisBlue,
    onSecondary = Color.White,
    background = JarvisVoid,
    onBackground = JarvisTextPrimary,
    surface = JarvisSurface,
    onSurface = JarvisTextPrimary,
    surfaceVariant = JarvisSurfaceVariant,
    onSurfaceVariant = JarvisTextSecondary,
    error = JarvisRose,
    onError = Color.White
)

@Composable
fun JarvisCompanionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        content = content
    )
}

package com.jarvis.companion.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Minimal Premium Palette (Charcoal Dark & Warm Off-White Light)
val JarvisVoid = Color(0xFF0F0F11)          // Deep charcoal background
val JarvisSurface = Color(0xFF18181B)       // Subtle surface
val JarvisSurfaceVariant = Color(0xFF222226)
val JarvisCyan = Color(0xFFE4E4E7)          // Restrained neutral accent (kept alias for compatibility)
val JarvisBlue = Color(0xFF3B82F6)
val JarvisEmerald = Color(0xFF34D399)
val JarvisAmber = Color(0xFFFBBF24)
val JarvisRose = Color(0xFFF87171)
val JarvisTextPrimary = Color(0xFFF4F4F5)
val JarvisTextSecondary = Color(0xFFA1A1AA)

private val JarvisDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF4F4F5),
    onPrimary = Color(0xFF0F0F11),
    secondary = Color(0xFF3B82F6),
    onSecondary = Color.White,
    background = JarvisVoid,
    onBackground = JarvisTextPrimary,
    surface = JarvisSurface,
    onSurface = JarvisTextPrimary,
    surfaceVariant = JarvisSurfaceVariant,
    onSurfaceVariant = JarvisTextSecondary,
    outline = Color(0xFF2E2E34),
    error = JarvisRose,
    onError = Color(0xFF0F0F11)
)

private val JarvisLightColorScheme = lightColorScheme(
    primary = Color(0xFF18181B),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    background = Color(0xFFF9F8F6),
    onBackground = Color(0xFF18181B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF18181B),
    surfaceVariant = Color(0xFFF1F0EC),
    onSurfaceVariant = Color(0xFF52525B),
    outline = Color(0xFFE4E4E0),
    error = Color(0xFFDC2626),
    onError = Color.White
)

@Composable
fun JarvisCompanionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) JarvisDarkColorScheme else JarvisLightColorScheme,
        content = content
    )
}


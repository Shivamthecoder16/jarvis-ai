package com.jarvis.companion.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// High-Contrast Minimal Palette (Charcoal Dark & Warm Off-White Light)
val JarvisVoid = Color(0xFF0E0E10)          // Deep charcoal background
val JarvisSurface = Color(0xFF18181B)       // Elevated surface
val JarvisSurfaceVariant = Color(0xFF26262B)
val JarvisCyan = Color(0xFFE4E4E7)          // Restrained neutral accent (kept alias for compatibility)
val JarvisBlue = Color(0xFF60A5FA)
val JarvisEmerald = Color(0xFF34D399)
val JarvisAmber = Color(0xFFFBBF24)
val JarvisRose = Color(0xFFF87171)
val JarvisTextPrimary = Color(0xFFF4F4F5)
val JarvisTextSecondary = Color(0xFFB4B4BD)

private val JarvisDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF4F4F5),
    onPrimary = Color(0xFF0E0E10),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0E0E10),
    background = JarvisVoid,
    onBackground = JarvisTextPrimary,
    surface = JarvisSurface,
    onSurface = JarvisTextPrimary,
    surfaceVariant = JarvisSurfaceVariant,
    onSurfaceVariant = JarvisTextSecondary,
    outline = Color(0xFF3A3A42),
    error = JarvisRose,
    onError = Color(0xFF0E0E10)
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
    surfaceVariant = Color(0xFFECEBE6),
    onSurfaceVariant = Color(0xFF52525B),
    outline = Color(0xFFD6D3CD),
    error = Color(0xFFDC2626),
    onError = Color.White
)

@Composable
fun JarvisCompanionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) JarvisDarkColorScheme else JarvisLightColorScheme
    MaterialTheme(colorScheme = scheme) {
        Surface(color = scheme.background, contentColor = scheme.onBackground) {
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                content()
            }
        }
    }
}


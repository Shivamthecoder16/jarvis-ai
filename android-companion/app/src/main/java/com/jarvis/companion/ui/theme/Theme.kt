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

// Liquid Glass Obsidian Palette (luminous violet / magenta / cyan / electric blue)
val JarvisVoid = Color(0xFF05050A)          // Deep obsidian near-black canvas
val JarvisSurface = Color(0xCC12101C)       // Translucent dark tinted glass
val JarvisSurfaceVariant = Color(0xB81E1A2E)
val JarvisCyan = Color(0xFF22D3EE)          // Luminous cyan highlight
val JarvisBlue = Color(0xFF60A5FA)          // Electric blue glow
val JarvisViolet = Color(0xFF8B5CF6)        // Soft violet ribbon
val JarvisPurple = Color(0xFFA855F7)        // Rich purple ribbon
val JarvisMagenta = Color(0xFFEC4899)       // Magenta/pink highlight
val JarvisEmerald = Color(0xFF34D399)
val JarvisAmber = Color(0xFFFBBF24)
val JarvisRose = Color(0xFFF87171)
val JarvisTextPrimary = Color(0xFFF8F8FC)
val JarvisTextSecondary = Color(0xFFB8B4C9)

private val JarvisDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF5F3FF),
    onPrimary = Color(0xFF090714),
    secondary = JarvisCyan,
    onSecondary = Color(0xFF05050A),
    tertiary = JarvisMagenta,
    background = JarvisVoid,
    onBackground = JarvisTextPrimary,
    surface = JarvisSurface,
    onSurface = JarvisTextPrimary,
    surfaceVariant = JarvisSurfaceVariant,
    onSurfaceVariant = JarvisTextSecondary,
    outline = Color(0x44FFFFFF),
    error = JarvisRose,
    onError = Color(0xFF090714)
)

private val JarvisLightColorScheme = lightColorScheme(
    primary = Color(0xFF18142B),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF6D28D9),
    onSecondary = Color.White,
    tertiary = Color(0xFFDB2777),
    background = Color(0xFFF5F3FA),
    onBackground = Color(0xFF161326),
    surface = Color(0xD9FFFFFF),
    onSurface = Color(0xFF161326),
    surfaceVariant = Color(0xCCECE8F6),
    onSurfaceVariant = Color(0xFF534E6B),
    outline = Color(0x334C1D95),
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
        Surface(color = Color.Transparent, contentColor = scheme.onBackground) {
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                content()
            }
        }
    }
}

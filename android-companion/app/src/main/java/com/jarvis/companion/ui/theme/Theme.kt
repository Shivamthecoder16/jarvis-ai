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

// Futuristic Obsidian-Cobalt Glass Palette (pure black top, cobalt blue, royal indigo & aqua glow)
val JarvisVoid = Color(0xFF03040A)          // Deep obsidian near-black canvas
val JarvisSurface = Color(0xCC0A1022)       // Translucent midnight-navy glass
val JarvisSurfaceVariant = Color(0xB8111B36)
val JarvisCyan = Color(0xFF38BDF8)          // Crisp luminous sky-aqua highlight
val JarvisBlue = Color(0xFF2563EB)          // Electric cobalt blue glow
val JarvisViolet = Color(0xFF6366F1)        // Royal indigo-violet
val JarvisPurple = Color(0xFF7C3AED)        // Deep neon indigo-purple
val JarvisMagenta = Color(0xFF818CF8)       // Soft periwinkle highlight (replaces harsh pink)
val JarvisEmerald = Color(0xFF34D399)
val JarvisAmber = Color(0xFFFBBF24)
val JarvisRose = Color(0xFFF87171)
val JarvisTextPrimary = Color(0xFFF8FAFF)
val JarvisTextSecondary = Color(0xFF9BA8C7)

private val JarvisDarkColorScheme = darkColorScheme(
    primary = Color(0xFFEEF2FF),
    onPrimary = Color(0xFF050814),
    secondary = JarvisCyan,
    onSecondary = Color(0xFF03040A),
    tertiary = JarvisViolet,
    background = JarvisVoid,
    onBackground = JarvisTextPrimary,
    surface = JarvisSurface,
    onSurface = JarvisTextPrimary,
    surfaceVariant = JarvisSurfaceVariant,
    onSurfaceVariant = JarvisTextSecondary,
    outline = Color(0x38A5B4FC),
    error = JarvisRose,
    onError = Color(0xFF050814)
)

private val JarvisLightColorScheme = lightColorScheme(
    primary = Color(0xFF0F172A),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    tertiary = Color(0xFF4F46E5),
    background = Color(0xFFF1F5FB),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xD9FFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xCCE2E8F6),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0x332563EB),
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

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

// Ultra-Premium Obsidian Liquid Glass Palette (dark at rest, live crimson-magenta-cobalt aurora while answering)
val JarvisVoid = Color(0xFF030306)          // Pure obsidian near-black canvas at rest
val JarvisSurface = Color(0xB80A0B14)       // Deep translucent frosted liquid glass
val JarvisSurfaceVariant = Color(0xAD121322)
val JarvisCyan = Color(0xFF60A5FA)          // Crisp luminous ice-blue highlight
val JarvisBlue = Color(0xFF1D4ED8)          // Electric cobalt blue aurora
val JarvisViolet = Color(0xFF7C3AED)        // Royal neon violet aurora
val JarvisPurple = Color(0xFF9333EA)        // Deep orchid-purple glow
val JarvisMagenta = Color(0xFFE11D9E)       // Hot magenta aurora wash (live mode + creative images card)
val JarvisCrimson = Color(0xFFFF1E3C)       // Luminous crimson-red aurora edge (live mode)
val JarvisEmerald = Color(0xFF34D399)
val JarvisAmber = Color(0xFFFBBF24)
val JarvisRose = Color(0xFFFF4D6D)
val JarvisTextPrimary = Color(0xFFF9FAFB)
val JarvisTextSecondary = Color(0xFFA1A7BE)

// Official Google Gemini Palette Tokens (Classic Sparkle + 2025/2026 4-Color Expressive Glow)
val GeminiBlue = Color(0xFF4285F4)
val GeminiSkyBlue = Color(0xFF4796E3)
val GeminiLightBlue = Color(0xFFA8C7FA)
val GeminiRed = Color(0xFFEA4335)
val GeminiYellow = Color(0xFFFBBC04)
val GeminiGreen = Color(0xFF34A853)
val GeminiPurple = Color(0xFF9177C7)
val GeminiRose = Color(0xFFCA6673)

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

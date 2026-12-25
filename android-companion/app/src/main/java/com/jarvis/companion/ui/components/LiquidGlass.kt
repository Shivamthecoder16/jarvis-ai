package com.jarvis.companion.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisPurple
import com.jarvis.companion.ui.theme.JarvisViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Performant, GPU-friendly animated flowing light-ribbon background inspired by
 * cinematic liquid-glass UIs. Uses layered radial glows & cubic ribbon strokes
 * without any video file or heavy blur passes. Respects `reduceMotion`.
 */
@Composable
fun LiquidGlassBackground(
    darkTheme: Boolean,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val phase = if (reduceMotion) {
        0.18f
    } else {
        val infinite = rememberInfiniteTransition(label = "liquid_ribbons")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 22000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "ribbon_phase"
        )
        p
    }

    val baseBg = if (darkTheme) Color(0xFF05050A) else Color(0xFFF3F0FA)
    val glowAlpha = if (darkTheme) 1.0f else 0.42f

    Box(modifier = modifier.fillMaxSize().background(baseBg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val s = sin(phase)
            val c = cos(phase)
            val s2 = sin(phase * 0.7f + 1.2f)
            val c2 = cos(phase * 0.5f + 0.8f)

            // Deep ambient luminous pools
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(JarvisPurple.copy(alpha = 0.28f * glowAlpha), Color.Transparent),
                    center = Offset(w * (0.28f + 0.08f * s), h * (0.22f + 0.05f * c)),
                    radius = maxOf(w, h) * 0.58f
                ),
                radius = maxOf(w, h) * 0.58f,
                center = Offset(w * (0.28f + 0.08f * s), h * (0.22f + 0.05f * c))
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(JarvisMagenta.copy(alpha = 0.24f * glowAlpha), Color.Transparent),
                    center = Offset(w * (0.86f + 0.06f * c2), h * (0.52f + 0.07f * s2)),
                    radius = maxOf(w, h) * 0.52f
                ),
                radius = maxOf(w, h) * 0.52f,
                center = Offset(w * (0.86f + 0.06f * c2), h * (0.52f + 0.07f * s2))
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(JarvisCyan.copy(alpha = 0.16f * glowAlpha), Color.Transparent),
                    center = Offset(w * (0.52f + 0.10f * c), h * (0.14f + 0.06f * s)),
                    radius = maxOf(w, h) * 0.42f
                ),
                radius = maxOf(w, h) * 0.42f,
                center = Offset(w * (0.52f + 0.10f * c), h * (0.14f + 0.06f * s))
            )

            // Flowing Ribbon 1: Wide violet → magenta → soft pink sweep
            val r1 = Path().apply {
                moveTo(-w * 0.15f, h * (0.08f + 0.05f * s))
                cubicTo(
                    w * (0.28f + 0.06f * c), h * (0.26f + 0.06f * s2),
                    w * (0.64f - 0.05f * s), h * (0.34f + 0.05f * c),
                    w * 1.15f, h * (0.64f + 0.06f * s)
                )
            }
            drawPath(
                path = r1,
                brush = Brush.linearGradient(
                    colors = listOf(
                        JarvisBlue.copy(alpha = 0.08f * glowAlpha),
                        JarvisViolet.copy(alpha = 0.24f * glowAlpha),
                        JarvisMagenta.copy(alpha = 0.26f * glowAlpha),
                        Color.Transparent
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                ),
                style = Stroke(width = minOf(w, h) * 0.22f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Flowing Ribbon 2: Sharp luminous specular highlight arc (cyan → white → violet)
            val r2 = Path().apply {
                moveTo(-w * 0.08f, h * (0.04f + 0.04f * c))
                cubicTo(
                    w * (0.30f + 0.05f * s), h * (0.18f + 0.05f * c2),
                    w * (0.68f + 0.04f * c), h * (0.38f + 0.06f * s),
                    w * 1.12f, h * (0.60f + 0.05f * c)
                )
            }
            drawPath(
                path = r2,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        JarvisCyan.copy(alpha = 0.34f * glowAlpha),
                        Color.White.copy(alpha = (if (darkTheme) 0.42f else 0.55f)),
                        JarvisMagenta.copy(alpha = 0.28f * glowAlpha),
                        Color.Transparent
                    ),
                    start = Offset(w * 0.1f, h * 0.05f),
                    end = Offset(w * 0.95f, h * 0.65f)
                ),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )

            // Flowing Ribbon 3: Lower electric blue / purple counter-wave
            val r3 = Path().apply {
                moveTo(-w * 0.1f, h * (0.88f + 0.04f * c2))
                cubicTo(
                    w * (0.24f + 0.06f * s2), h * (0.68f + 0.05f * s),
                    w * (0.66f - 0.06f * c), h * (0.94f + 0.04f * c),
                    w * 1.15f, h * (0.76f + 0.05f * s2)
                )
            }
            drawPath(
                path = r3,
                brush = Brush.linearGradient(
                    colors = listOf(
                        JarvisCyan.copy(alpha = 0.14f * glowAlpha),
                        JarvisBlue.copy(alpha = 0.16f * glowAlpha),
                        JarvisPurple.copy(alpha = 0.18f * glowAlpha),
                        Color.Transparent
                    ),
                    start = Offset(0f, h),
                    end = Offset(w, h * 0.6f)
                ),
                style = Stroke(width = minOf(w, h) * 0.18f, cap = StrokeCap.Round)
            )
        }

        content()
    }
}

/**
 * Translucent liquid-glass container with a thin illuminated gradient border
 * and subtle top-edge specular highlight.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    tintAlpha: Float = 0.58f,
    borderAlpha: Float = 0.22f,
    accentGlow: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseSurface = MaterialTheme.colorScheme.surface.copy(alpha = tintAlpha)
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = borderAlpha),
            (accentGlow ?: JarvisViolet).copy(alpha = borderAlpha * 0.85f),
            JarvisCyan.copy(alpha = borderAlpha * 0.45f),
            Color.White.copy(alpha = borderAlpha * 0.35f)
        )
    )
    Surface(
        shape = shape,
        color = baseSurface,
        border = BorderStroke(1.dp, borderBrush),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.drawBehind {
                // Soft inner top reflection line
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.35f
                    )
                )
            },
            content = content
        )
    }
}

/**
 * Luminous JARVIS emblem inspired by the reference's glowing floating mark:
 * sleek crossed cyan -> violet -> magenta infinity ribbon with soft ambient halo.
 */
@Composable
fun JarvisLuminousEmblem(
    size: Dp = 64.dp,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val glowPulse = if (reduceMotion) {
        0.75f
    } else {
        val infinite = rememberInfiniteTransition(label = "emblem_glow")
        val p by infinite.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "emblem_pulse"
        )
        p
    }

    Canvas(modifier = modifier.size(width = size * 1.45f, height = size * 0.82f)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        val infinity = Path().apply {
            moveTo(cx, cy)
            cubicTo(cx - w * 0.14f, cy - h * 0.52f, w * 0.06f, cy - h * 0.48f, w * 0.08f, cy)
            cubicTo(w * 0.06f, cy + h * 0.48f, cx - w * 0.14f, cy + h * 0.52f, cx, cy)
            cubicTo(cx + w * 0.14f, cy - h * 0.52f, w * 0.94f, cy - h * 0.48f, w * 0.92f, cy)
            cubicTo(w * 0.94f, cy + h * 0.48f, cx + w * 0.14f, cy + h * 0.52f, cx, cy)
            close()
        }

        val grad = Brush.linearGradient(
            colors = listOf(JarvisCyan, JarvisBlue, JarvisViolet, JarvisMagenta),
            start = Offset(0f, cy),
            end = Offset(w, cy)
        )

        // Outer soft halo
        drawPath(
            path = infinity,
            brush = grad,
            alpha = 0.24f * glowPulse,
            style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Main luminous stroke
        drawPath(
            path = infinity,
            brush = grad,
            style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Thin white specular rim
        drawPath(
            path = infinity,
            color = Color.White.copy(alpha = 0.55f * glowPulse),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Subtle liquid-glass suggestion chip with optional luminous icon.
 */
@Composable
fun LiquidGlassChip(
    label: String,
    icon: ImageVector? = null,
    accent: Color = JarvisCyan,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.52f))
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.20f), accent.copy(alpha = 0.28f))
                ),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

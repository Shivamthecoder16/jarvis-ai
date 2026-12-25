package com.jarvis.companion.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisPurple
import com.jarvis.companion.ui.theme.JarvisViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Seamless, GPU-friendly animated aurora ribbon background.
 * Uses strictly integer harmonic frequencies over 2*PI so the loop never snaps or resets,
 * and pauses automatically when the app is backgrounded or `reduceMotion` is enabled.
 */
@Composable
fun LiquidGlassBackground(
    darkTheme: Boolean,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val animate = !reduceMotion && isResumed
    val phase = if (!animate) {
        0.22f
    } else {
        val infinite = rememberInfiniteTransition(label = "liquid_aurora")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 26000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aurora_phase"
        )
        p
    }

    val baseBg = if (darkTheme) Color(0xFF040409) else Color(0xFFF3F0FA)
    val glowAlpha = if (darkTheme) 1.0f else 0.40f
    val pinkAccent = Color(0xFFF472B6)

    Box(modifier = modifier.fillMaxSize().background(baseBg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Strictly integer harmonic multiples of `phase` -> mathematically seamless loop
            val s1 = sin(phase)
            val c1 = cos(phase)
            val s2 = sin(phase * 2f + 1.1f)
            val c2 = cos(phase * 2f + 0.7f)
            val pulse = 0.88f + 0.12f * sin(phase)

            // 1. Deep diffused aurora pools
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(JarvisPurple.copy(alpha = 0.30f * glowAlpha * pulse), Color.Transparent),
                    center = Offset(w * (0.26f + 0.08f * s1), h * (0.22f + 0.05f * c1)),
                    radius = maxOf(w, h) * 0.62f
                ),
                radius = maxOf(w, h) * 0.62f,
                center = Offset(w * (0.26f + 0.08f * s1), h * (0.22f + 0.05f * c1))
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(JarvisMagenta.copy(alpha = 0.25f * glowAlpha), Color.Transparent),
                    center = Offset(w * (0.86f + 0.05f * c1), h * (0.50f + 0.06f * s2)),
                    radius = maxOf(w, h) * 0.56f
                ),
                radius = maxOf(w, h) * 0.56f,
                center = Offset(w * (0.86f + 0.05f * c1), h * (0.50f + 0.06f * s2))
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(JarvisCyan.copy(alpha = 0.16f * glowAlpha), Color.Transparent),
                    center = Offset(w * (0.50f + 0.09f * c2), h * (0.14f + 0.05f * s1)),
                    radius = maxOf(w, h) * 0.44f
                ),
                radius = maxOf(w, h) * 0.44f,
                center = Offset(w * (0.50f + 0.09f * c2), h * (0.14f + 0.05f * s1))
            )

            // 2. Wide diffused violet -> magenta -> pink veil ribbon
            val r1 = Path().apply {
                moveTo(-w * 0.18f, h * (0.10f + 0.05f * s1))
                cubicTo(
                    w * (0.28f + 0.06f * c1), h * (0.28f + 0.05f * s2),
                    w * (0.66f - 0.05f * s1), h * (0.34f + 0.04f * c1),
                    w * 1.18f, h * (0.66f + 0.05f * s1)
                )
            }
            drawPath(
                path = r1,
                brush = Brush.linearGradient(
                    colors = listOf(
                        JarvisBlue.copy(alpha = 0.08f * glowAlpha),
                        JarvisViolet.copy(alpha = 0.24f * glowAlpha),
                        JarvisMagenta.copy(alpha = 0.26f * glowAlpha),
                        pinkAccent.copy(alpha = 0.14f * glowAlpha),
                        Color.Transparent
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                ),
                style = Stroke(width = minOf(w, h) * 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 3. Soft inner ribbon diffusion glow
            drawPath(
                path = r1,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        JarvisCyan.copy(alpha = 0.14f * glowAlpha),
                        JarvisPurple.copy(alpha = 0.22f * glowAlpha),
                        pinkAccent.copy(alpha = 0.18f * glowAlpha),
                        Color.Transparent
                    ),
                    start = Offset(w * 0.05f, h * 0.05f),
                    end = Offset(w * 0.95f, h * 0.72f)
                ),
                style = Stroke(width = minOf(w, h) * 0.10f, cap = StrokeCap.Round)
            )

            // 4. Crisp luminous specular crest (cyan -> white -> magenta)
            val r2 = Path().apply {
                moveTo(-w * 0.08f, h * (0.05f + 0.04f * c1))
                cubicTo(
                    w * (0.30f + 0.05f * s1), h * (0.20f + 0.04f * c2),
                    w * (0.68f + 0.04f * c1), h * (0.38f + 0.05f * s1),
                    w * 1.12f, h * (0.61f + 0.04f * c1)
                )
            }
            drawPath(
                path = r2,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        JarvisCyan.copy(alpha = 0.36f * glowAlpha),
                        Color.White.copy(alpha = (if (darkTheme) 0.46f else 0.56f) * pulse),
                        JarvisMagenta.copy(alpha = 0.30f * glowAlpha),
                        Color.Transparent
                    ),
                    start = Offset(w * 0.1f, h * 0.05f),
                    end = Offset(w * 0.95f, h * 0.65f)
                ),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )

            // 5. Lower counter-wave (cyan -> electric blue -> violet)
            val r3 = Path().apply {
                moveTo(-w * 0.12f, h * (0.88f + 0.04f * c2))
                cubicTo(
                    w * (0.24f + 0.05f * s2), h * (0.68f + 0.04f * s1),
                    w * (0.66f - 0.05f * c1), h * (0.94f + 0.04f * c1),
                    w * 1.16f, h * (0.76f + 0.04f * s2)
                )
            }
            drawPath(
                path = r3,
                brush = Brush.linearGradient(
                    colors = listOf(
                        JarvisCyan.copy(alpha = 0.15f * glowAlpha),
                        JarvisBlue.copy(alpha = 0.18f * glowAlpha),
                        JarvisPurple.copy(alpha = 0.20f * glowAlpha),
                        Color.Transparent
                    ),
                    start = Offset(0f, h),
                    end = Offset(w, h * 0.58f)
                ),
                style = Stroke(width = minOf(w, h) * 0.19f, cap = StrokeCap.Round)
            )
        }

        content()
    }
}

/**
 * Translucent liquid-glass container with fine white/accent edge lighting,
 * dual inner specular reflections, and subtle ambient depth.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    tintAlpha: Float = 0.58f,
    borderAlpha: Float = 0.24f,
    accentGlow: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseSurface = MaterialTheme.colorScheme.surface.copy(alpha = tintAlpha)
    val glow = accentGlow ?: JarvisViolet
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = borderAlpha * 1.15f),
            glow.copy(alpha = borderAlpha * 0.90f),
            JarvisCyan.copy(alpha = borderAlpha * 0.50f),
            Color.White.copy(alpha = borderAlpha * 0.35f)
        )
    )
    Surface(
        shape = shape,
        color = baseSurface,
        border = BorderStroke(1.dp, borderBrush),
        shadowElevation = 6.dp,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.drawBehind {
                // Soft top specular glass sheen
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.38f
                    )
                )
                // Subtle bottom colored bounce light
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, glow.copy(alpha = 0.06f)),
                        startY = size.height * 0.68f,
                        endY = size.height
                    )
                )
            },
            content = content
        )
    }
}

/**
 * Luminous JARVIS floating mark: crossed cyan -> electric blue -> violet -> magenta ribbon
 * with soft breathing halo (pauses with `reduceMotion`).
 */
@Composable
fun JarvisLuminousEmblem(
    size: Dp = 64.dp,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val glowPulse = if (reduceMotion) {
        0.78f
    } else {
        val infinite = rememberInfiniteTransition(label = "emblem_glow")
        val p by infinite.animateFloat(
            initialValue = 0.60f,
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

        drawPath(
            path = infinity,
            brush = grad,
            alpha = 0.28f * glowPulse,
            style = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = infinity,
            brush = grad,
            style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = infinity,
            color = Color.White.copy(alpha = 0.58f * glowPulse),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Tactile liquid-glass suggestion chip with smooth press-scale feedback.
 */
@Composable
fun LiquidGlassChip(
    label: String,
    icon: ImageVector? = null,
    accent: Color = JarvisCyan,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chip_press_scale"
    )
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(
                MaterialTheme.colorScheme.surface.copy(alpha = if (pressed) 0.72f else 0.52f)
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (pressed) 0.34f else 0.20f),
                        accent.copy(alpha = if (pressed) 0.50f else 0.30f)
                    )
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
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

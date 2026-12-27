package com.jarvis.companion.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisPurple
import com.jarvis.companion.ui.theme.JarvisViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Futuristic obsidian-black canvas with a luminous bottom-anchored
 * cobalt -> royal indigo -> aqua aurora glow rising gracefully from below.
 * Pauses automatically when backgrounded or `reduceMotion` is enabled.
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
        0.35f
    } else {
        val infinite = rememberInfiniteTransition(label = "cobalt_aurora")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 22000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aurora_phase"
        )
        p
    }

    val baseBg = if (darkTheme) Color(0xFF03040A) else Color(0xFFF1F5FB)
    val glowAlpha = if (darkTheme) 1.0f else 0.36f

    Box(modifier = modifier.fillMaxSize().background(baseBg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val s1 = sin(phase)
            val c1 = cos(phase)
            val pulse = 0.90f + 0.10f * sin(phase)

            // 1. Subtle atmospheric indigo sheen rising from bottom half (pure obsidian top)
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Transparent,
                        Color(0xFF0B1438).copy(alpha = 0.50f * glowAlpha),
                        Color(0xFF1D2C7A).copy(alpha = 0.65f * glowAlpha * pulse),
                        Color(0xFF2563EB).copy(alpha = 0.55f * glowAlpha)
                    ),
                    startY = 0f,
                    endY = h
                )
            )

            // 2. Bottom-left royal indigo / violet bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        JarvisPurple.copy(alpha = 0.42f * glowAlpha * pulse),
                        JarvisViolet.copy(alpha = 0.24f * glowAlpha),
                        Color.Transparent
                    ),
                    center = Offset(w * (0.14f + 0.06f * s1), h * (0.94f + 0.03f * c1)),
                    radius = maxOf(w, h) * 0.58f
                ),
                radius = maxOf(w, h) * 0.58f,
                center = Offset(w * (0.14f + 0.06f * s1), h * (0.94f + 0.03f * c1))
            )

            // 3. Bottom-center electric cobalt glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        JarvisBlue.copy(alpha = 0.52f * glowAlpha),
                        JarvisViolet.copy(alpha = 0.20f * glowAlpha),
                        Color.Transparent
                    ),
                    center = Offset(w * (0.52f + 0.07f * c1), h * (0.98f + 0.02f * s1)),
                    radius = maxOf(w, h) * 0.52f
                ),
                radius = maxOf(w, h) * 0.52f,
                center = Offset(w * (0.52f + 0.07f * c1), h * (0.98f + 0.02f * s1))
            )

            // 4. Bottom-right luminous sky-aqua bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        JarvisCyan.copy(alpha = 0.44f * glowAlpha * pulse),
                        JarvisBlue.copy(alpha = 0.18f * glowAlpha),
                        Color.Transparent
                    ),
                    center = Offset(w * (0.88f - 0.05f * s1), h * (0.95f - 0.03f * c1)),
                    radius = maxOf(w, h) * 0.48f
                ),
                radius = maxOf(w, h) * 0.48f,
                center = Offset(w * (0.88f - 0.05f * s1), h * (0.95f - 0.03f * c1))
            )

            // 5. Delicate top horizon whisper so upper cards still feel dimensional
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        JarvisBlue.copy(alpha = 0.10f * glowAlpha),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.50f, h * (0.30f + 0.02f * s1)),
                    radius = minOf(w, h) * 0.55f
                ),
                radius = minOf(w, h) * 0.55f,
                center = Offset(w * 0.50f, h * (0.30f + 0.02f * s1))
            )
        }

        content()
    }
}

/**
 * Translucent midnight-navy liquid glass surface with crisp specular white/ice-blue rim
 * and restrained cobalt-indigo bounce lighting.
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
            Color.White.copy(alpha = borderAlpha * 1.10f),
            glow.copy(alpha = borderAlpha * 0.85f),
            JarvisCyan.copy(alpha = borderAlpha * 0.52f),
            Color.White.copy(alpha = borderAlpha * 0.28f)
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
                // Crisp top-edge glass sheen
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.09f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.36f
                    )
                )
                // Soft bottom cobalt/indigo inner bounce light
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, glow.copy(alpha = 0.09f)),
                        startY = size.height * 0.64f,
                        endY = size.height
                    )
                )
            },
            content = content
        )
    }
}

/**
 * Futuristic 3D glossy dark-glass AI sphere orb with swirling cobalt, indigo & aqua arcs
 * and subtle glowing pill eyes (pauses smoothly when `reduceMotion` is enabled).
 */
@Composable
fun JarvisLuminousEmblem(
    size: Dp = 64.dp,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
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

    val glowPulse = if (!animate) {
        0.85f
    } else {
        val infinite = rememberInfiniteTransition(label = "orb_glow")
        val p by infinite.animateFloat(
            initialValue = 0.68f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_pulse"
        )
        p
    }

    val spin = if (!animate) {
        0f
    } else {
        val infinite = rememberInfiniteTransition(label = "orb_spin")
        val a by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_angle"
        )
        a
    }

    // Organic AI eye glances (left/right/up/down/center) and natural blinks
    var targetLookX by remember { mutableStateOf(0f) }
    var targetLookY by remember { mutableStateOf(0f) }
    var isBlinking by remember { mutableStateOf(false) }

    LaunchedEffect(animate) {
        if (!animate) {
            targetLookX = 0f
            targetLookY = 0f
            isBlinking = false
            return@LaunchedEffect
        }
        val poses = listOf(
            0f to 0f,
            -0.28f to 0f,
            0.28f to 0f,
            -0.20f to -0.12f,
            0.20f to -0.12f,
            -0.18f to 0.12f,
            0.18f to 0.12f,
            0f to -0.10f,
            0f to 0f
        )
        launch {
            var lastIdx = 0
            delay(850L)
            while (true) {
                var idx = Random.nextInt(poses.size)
                if (idx == lastIdx) idx = (idx + 1) % poses.size
                lastIdx = idx
                targetLookX = poses[idx].first
                targetLookY = poses[idx].second
                delay(Random.nextLong(1200L, 3200L))
            }
        }
        launch {
            delay(2000L)
            while (true) {
                isBlinking = true
                delay(125L)
                isBlinking = false
                if (Random.nextFloat() < 0.22f) {
                    delay(160L)
                    isBlinking = true
                    delay(125L)
                    isBlinking = false
                }
                delay(Random.nextLong(2800L, 6200L))
            }
        }
    }

    val lookX by animateFloatAsState(
        targetValue = targetLookX,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "eye_look_x"
    )
    val lookY by animateFloatAsState(
        targetValue = targetLookY,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "eye_look_y"
    )
    val eyeScaleY by animateFloatAsState(
        targetValue = if (isBlinking) 0.12f else 1f,
        animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
        label = "eye_blink"
    )

    Canvas(modifier = modifier.size(size * 1.28f)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.40f

        // 1. Soft cobalt-indigo ambient halo behind orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    JarvisBlue.copy(alpha = 0.42f * glowPulse),
                    JarvisViolet.copy(alpha = 0.22f * glowPulse),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = r * 1.65f
            ),
            radius = r * 1.65f,
            center = Offset(cx, cy)
        )

        // 2. Deep glossy glass sphere body
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF17275C),
                    Color(0xFF0A1026),
                    Color(0xFF03050C)
                ),
                center = Offset(cx - r * 0.24f, cy - r * 0.24f),
                radius = r * 1.25f
            ),
            radius = r,
            center = Offset(cx, cy)
        )

        // 3. Swirling luminous sapphire, aqua & indigo arcs clipped cleanly inside the sphere
        val spherePath = Path().apply {
            addOval(Rect(Offset(cx - r, cy - r), Size(r * 2f, r * 2f)))
        }
        clipPath(spherePath) {
            val ox = cos(spin) * r * 0.16f
            val oy = sin(spin) * r * 0.14f

            // Aqua-blue swirling band
            drawArc(
                brush = Brush.linearGradient(
                    listOf(Color.Transparent, JarvisCyan, JarvisBlue, Color.Transparent)
                ),
                startAngle = 155f + (spin * 18f),
                sweepAngle = 155f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.92f + ox, cy - r * 0.86f + oy),
                size = Size(r * 1.84f, r * 1.72f),
                style = Stroke(width = r * 0.20f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Indigo-purple lower swirl
            drawArc(
                brush = Brush.linearGradient(
                    listOf(Color.Transparent, JarvisViolet, JarvisPurple, JarvisCyan.copy(alpha = 0.7f))
                ),
                startAngle = -35f - (spin * 12f),
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.88f - ox * 0.6f, cy - r * 0.80f - oy * 0.6f),
                size = Size(r * 1.76f, r * 1.66f),
                style = Stroke(width = r * 0.16f, cap = StrokeCap.Round)
            )

            // Bright crisp top-left glass specular crescent
            drawArc(
                color = Color.White.copy(alpha = 0.68f * glowPulse),
                startAngle = 198f,
                sweepAngle = 62f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.86f, cy - r * 0.86f),
                size = Size(r * 1.72f, r * 1.72f),
                style = Stroke(width = r * 0.055f, cap = StrokeCap.Round)
            )

            // Soft bottom aqua reflection
            drawArc(
                color = JarvisCyan.copy(alpha = 0.55f * glowPulse),
                startAngle = 55f,
                sweepAngle = 58f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.86f, cy - r * 0.86f),
                size = Size(r * 1.72f, r * 1.72f),
                style = Stroke(width = r * 0.045f, cap = StrokeCap.Round)
            )

            // 4. Expressive glowing AI pill eyes (glancing + blinking)
            val eyeW = r * 0.19f
            val eyeBaseH = r * 0.42f
            val eyeH = eyeBaseH * eyeScaleY
            val eyeGap = r * 0.28f
            val eyeCenterX = cx + lookX * r
            val eyeCenterY = cy + lookY * r
            val eyeTop = eyeCenterY - eyeH * 0.50f
            val eyeCorner = CornerRadius(eyeW / 2f, (eyeH / 2f).coerceAtMost(eyeW / 2f))

            // Left eye glow + core
            drawRoundRect(
                color = JarvisCyan.copy(alpha = 0.45f * glowPulse),
                topLeft = Offset(eyeCenterX - eyeGap - eyeW * 0.5f - 2.dp.toPx(), eyeTop - 2.dp.toPx()),
                size = Size(eyeW + 4.dp.toPx(), eyeH + 4.dp.toPx()),
                cornerRadius = CornerRadius((eyeW + 4.dp.toPx()) / 2f, ((eyeH + 4.dp.toPx()) / 2f).coerceAtMost((eyeW + 4.dp.toPx()) / 2f))
            )
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color.White, Color(0xFFCCF0FF))),
                topLeft = Offset(eyeCenterX - eyeGap - eyeW * 0.5f, eyeTop),
                size = Size(eyeW, eyeH),
                cornerRadius = eyeCorner
            )

            // Right eye glow + core
            drawRoundRect(
                color = JarvisCyan.copy(alpha = 0.45f * glowPulse),
                topLeft = Offset(eyeCenterX + eyeGap - eyeW * 0.5f - 2.dp.toPx(), eyeTop - 2.dp.toPx()),
                size = Size(eyeW + 4.dp.toPx(), eyeH + 4.dp.toPx()),
                cornerRadius = CornerRadius((eyeW + 4.dp.toPx()) / 2f, ((eyeH + 4.dp.toPx()) / 2f).coerceAtMost((eyeW + 4.dp.toPx()) / 2f))
            )
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color.White, Color(0xFFCCF0FF))),
                topLeft = Offset(eyeCenterX + eyeGap - eyeW * 0.5f, eyeTop),
                size = Size(eyeW, eyeH),
                cornerRadius = eyeCorner
            )
        }

        // 5. Ultra-thin crisp metallic-glass outer rim
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.65f),
                    JarvisCyan.copy(alpha = 0.55f),
                    JarvisViolet.copy(alpha = 0.48f),
                    Color.White.copy(alpha = 0.25f)
                ),
                start = Offset(cx - r, cy - r),
                end = Offset(cx + r, cy + r)
            ),
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = 1.4.dp.toPx())
        )
    }
}

/**
 * Tactile translucent cobalt-navy glass pill chip with smooth press-scale feedback.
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
                MaterialTheme.colorScheme.surface.copy(alpha = if (pressed) 0.72f else 0.44f)
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (pressed) 0.34f else 0.20f),
                        accent.copy(alpha = if (pressed) 0.48f else 0.28f)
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

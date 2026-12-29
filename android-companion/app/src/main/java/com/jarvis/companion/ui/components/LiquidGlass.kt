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

import com.jarvis.companion.ui.theme.JarvisCrimson
import com.jarvis.companion.ui.theme.JarvisMagenta
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight

/**
 * Top-level Liquid Glass canvas:
 * - At rest (`isLive == false`): serene deep obsidian dark theme with whisper-subtle glass depth.
 * - While JARVIS is answering (`isLive == true`): blooms smoothly into a live, breathing
 *   crimson -> hot magenta -> electric violet -> cobalt blue aurora sweep matching the design,
 *   then gracefully fades back to pure dark theme once the answer finishes.
 */
@Composable
fun LiquidGlassBackground(
    darkTheme: Boolean,
    reduceMotion: Boolean = false,
    isLive: Boolean = false,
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
        0.4f
    } else {
        val infinite = rememberInfiniteTransition(label = "live_liquid_aurora")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isLive) 7500 else 22000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aurora_phase"
        )
        p
    }

    val liveIntensity by animateFloatAsState(
        targetValue = if (isLive) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isLive) 650 else 1500,
            easing = FastOutSlowInEasing
        ),
        label = "live_aurora_intensity"
    )

    val baseBg = if (darkTheme) Color(0xFF030306) else Color(0xFFF1F5FB)
    val themeFactor = if (darkTheme) 1.0f else 0.34f

    Box(modifier = modifier.fillMaxSize().background(baseBg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val s1 = sin(phase)
            val c1 = cos(phase)
            val pulse = 0.90f + 0.10f * sin(phase * 1.4f)

            // Subtle resting obsidian depth so liquid glass borders still catch light when idle
            val idleAlpha = 0.12f * (1f - liveIntensity * 0.5f) * themeFactor
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        JarvisBlue.copy(alpha = idleAlpha),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.85f, h * 0.35f),
                    radius = maxOf(w, h) * 0.55f
                ),
                radius = maxOf(w, h) * 0.55f,
                center = Offset(w * 0.85f, h * 0.35f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        JarvisViolet.copy(alpha = idleAlpha * 0.9f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.25f, h * 0.92f),
                    radius = maxOf(w, h) * 0.45f
                ),
                radius = maxOf(w, h) * 0.45f,
                center = Offset(w * 0.25f, h * 0.92f)
            )

            // Live Answer Aurora (fades in smoothly when JARVIS responds, returns to dark when done)
            if (liveIntensity > 0.01f) {
                val a = liveIntensity * themeFactor

                // 1. Deep diagonal electric cobalt base sweep along lower half
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF0A0F4A).copy(alpha = 0.48f * a),
                            Color(0xFF1D2BF5).copy(alpha = 0.72f * a * pulse),
                            Color(0xFF0B1163).copy(alpha = 0.82f * a)
                        ),
                        startY = h * 0.18f,
                        endY = h
                    )
                )

                // 2. Top-right blazing crimson-red liquid edge glow (exact reference accent)
                val redCenter = Offset(w * (0.98f + 0.05f * s1), h * (0.28f + 0.07f * c1))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            JarvisCrimson.copy(alpha = 0.88f * a * pulse),
                            JarvisMagenta.copy(alpha = 0.42f * a),
                            Color.Transparent
                        ),
                        center = redCenter,
                        radius = maxOf(w, h) * 0.56f
                    ),
                    radius = maxOf(w, h) * 0.56f,
                    center = redCenter
                )

                // 3. Mid-right hot magenta -> orchid liquid bloom bridging red and cobalt
                val magentaCenter = Offset(w * (0.86f - 0.08f * c1), h * (0.50f + 0.08f * s1))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            JarvisMagenta.copy(alpha = 0.72f * a),
                            JarvisPurple.copy(alpha = 0.44f * a),
                            Color.Transparent
                        ),
                        center = magentaCenter,
                        radius = maxOf(w, h) * 0.50f
                    ),
                    radius = maxOf(w, h) * 0.50f,
                    center = magentaCenter
                )

                // 4. Lower-left electric cobalt -> indigo glow
                val blueCenter = Offset(w * (0.18f + 0.10f * s1), h * (0.82f - 0.06f * c1))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF002BFF).copy(alpha = 0.78f * a * pulse),
                            JarvisViolet.copy(alpha = 0.34f * a),
                            Color.Transparent
                        ),
                        center = blueCenter,
                        radius = maxOf(w, h) * 0.58f
                    ),
                    radius = maxOf(w, h) * 0.58f,
                    center = blueCenter
                )

                // 5. Delicate top-left pure obsidian vignette to keep top bar & headline razor-legible
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF030306).copy(alpha = 0.78f * a),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.10f, h * 0.08f),
                        radius = maxOf(w, h) * 0.46f
                    ),
                    radius = maxOf(w, h) * 0.46f,
                    center = Offset(w * 0.10f, h * 0.08f)
                )
            }
        }

        content()
    }
}

/**
 * Optical Liquid Glass surface with multi-stop specular rim lighting,
 * dark frosted core, and subtle refractive sheen.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    tintAlpha: Float = 0.56f,
    borderAlpha: Float = 0.28f,
    accentGlow: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseSurface = MaterialTheme.colorScheme.surface.copy(alpha = tintAlpha)
    val glow = accentGlow ?: Color.White
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = (borderAlpha * 1.45f).coerceAtMost(0.62f)),
            glow.copy(alpha = (borderAlpha * 0.78f).coerceAtMost(0.42f)),
            Color.White.copy(alpha = (borderAlpha * 0.22f).coerceAtMost(0.18f)),
            Color.White.copy(alpha = (borderAlpha * 0.95f).coerceAtMost(0.42f))
        )
    )
    Surface(
        shape = shape,
        color = baseSurface,
        border = BorderStroke(1.dp, borderBrush),
        shadowElevation = 8.dp,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.drawBehind {
                // Top refractive specular highlight band
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.14f),
                            Color.White.copy(alpha = 0.03f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.42f
                    )
                )
                // Soft inner edge chromatic bounce light
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, glow.copy(alpha = 0.10f)),
                        startY = size.height * 0.65f,
                        endY = size.height
                    )
                )
            },
            content = content
        )
    }
}

/**
 * Exact stadium-pill Liquid Glass feature card from the reference design,
 * with a rich neon aurora bleeding softly across the right edge.
 */
@Composable
fun LiquidGlassAuroraCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    auroraStart: Color,
    auroraEnd: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "aurora_card_scale"
    )
    val shape = RoundedCornerShape(999.dp)
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.36f),
            Color.White.copy(alpha = 0.14f),
            auroraStart.copy(alpha = 0.60f),
            Color.White.copy(alpha = 0.48f)
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(shape)
            .background(Color(0x9E080912))
            .border(1.dp, rimBrush, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .drawBehind {
                val w = size.width
                val h = size.height
                // Right-edge liquid aurora wash bleeding through the glass
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            auroraStart.copy(alpha = 0.82f),
                            auroraEnd.copy(alpha = 0.48f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.93f, h * 0.72f),
                        radius = w * 0.46f
                    ),
                    radius = w * 0.46f,
                    center = Offset(w * 0.93f, h * 0.72f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.24f),
                            auroraEnd.copy(alpha = 0.22f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.86f, h * 0.98f),
                        radius = w * 0.30f
                    ),
                    radius = w * 0.30f,
                    center = Offset(w * 0.86f, h * 0.98f)
                )
                // Crisp top glass reflection arc
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.12f), Color.Transparent),
                        startY = 0f,
                        endY = h * 0.44f
                    )
                )
            }
            .padding(horizontal = 24.dp, vertical = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.width(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.74f)
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.80f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * Circular translucent liquid-glass icon button for top bar & composer.
 */
@Composable
fun LiquidGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    accentTint: Color? = null,
    activeGlow: Boolean = false
) {
    val shape = CircleShape
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = if (activeGlow) 0.56f else 0.34f),
            (accentTint ?: Color.White).copy(alpha = if (activeGlow) 0.52f else 0.12f),
            Color.White.copy(alpha = 0.24f)
        )
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                if (activeGlow && accentTint != null) accentTint.copy(alpha = 0.28f)
                else Color(0x8A0D0E18)
            )
            .border(1.dp, rimBrush, shape)
            .clickable(onClick = onClick)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (activeGlow && accentTint != null) Color.White else Color.White.copy(alpha = 0.90f),
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Compact floating liquid-glass action pill sitting above the composer.
 */
@Composable
fun LiquidGlassQuickPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(999.dp)
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.30f),
            Color.White.copy(alpha = 0.10f),
            JarvisCyan.copy(alpha = 0.26f)
        )
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(shape)
            .background(Color(0x8A0B0D1F))
            .border(1.dp, rimBrush, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White.copy(alpha = 0.88f),
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.92f)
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

        // 3. Clean glass specular reflections & expressive eyes clipped inside the sphere
        val spherePath = Path().apply {
            addOval(Rect(Offset(cx - r, cy - r), Size(r * 2f, r * 2f)))
        }
        clipPath(spherePath) {
            // Subtle top-left glass specular crescent
            drawArc(
                color = Color.White.copy(alpha = 0.50f * glowPulse),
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

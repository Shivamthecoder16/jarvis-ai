package com.jarvis.companion.screenintel

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jarvis.companion.activation.ActivationManager
import com.jarvis.companion.data.AiProvider
import com.jarvis.companion.data.ApiKeyStorage
import com.jarvis.companion.data.JarvisApiClient
import com.jarvis.companion.data.LocalMemoryStore
import com.jarvis.companion.data.SecureStorage
import com.jarvis.companion.ui.components.LiquidGlassSurface
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import com.jarvis.companion.ui.theme.GeminiBlue
import com.jarvis.companion.ui.theme.GeminiGreen
import com.jarvis.companion.ui.theme.GeminiLightBlue
import com.jarvis.companion.ui.theme.GeminiRed
import com.jarvis.companion.ui.theme.GeminiSkyBlue
import com.jarvis.companion.ui.theme.GeminiYellow
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCompanionTheme
import com.jarvis.companion.ui.theme.JarvisCrimson
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisPurple
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private data class OverlayMessage(val role: String, val text: String)

/**
 * Translucent Screen Intelligence overlay triggered by any supported activation method
 * (Default Assistant, Home long-press, Corner-Swipe gesture, Power button, Quick Settings Tile,
 * Accessibility Shortcut, or Floating Bubble).
 *
 * Uses official Android MediaProjection consent before capturing a single frame.
 */
class ScreenIntelligenceActivity : ComponentActivity() {

    companion object {
        const val EXTRA_ACTIVATION_SOURCE = "activation_source"
        private const val DEFAULT_SERVER_URL = "https://jarvis-ai-api-atws.onrender.com"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ActivationManager.setScreenIntelligenceActive(true, this)
        val source = intent?.getStringExtra(EXTRA_ACTIVATION_SOURCE) ?: "JARVIS"
        setContent {
            JarvisCompanionTheme(darkTheme = true) {
                ScreenIntelligenceContent(
                    activationSource = source,
                    onClose = { finishAndReturn() }
                )
            }
        }
    }

    override fun onDestroy() {
        ActivationManager.setScreenIntelligenceActive(false, this)
        ScreenCaptureService.clearFrame()
        super.onDestroy()
    }

    private fun finishAndReturn() {
        runCatching {
            val stop = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_STOP
            }
            startService(stop)
        }
        ScreenCaptureService.clearFrame()
        finish()
    }
}

@Composable
private fun ScreenIntelligenceContent(
    activationSource: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { JarvisApiClient() }
    val keyStorage = remember { ApiKeyStorage(context) }
    val secureStorage = remember { SecureStorage(context) }
    val memoryStore = remember { LocalMemoryStore(context) }
    val deviceExecutor = remember { com.jarvis.companion.agent.AndroidDeviceExecutor(context.applicationContext) }
    val serverUrl = remember { secureStorage.loadCredentials()?.serverUrl ?: "https://jarvis-ai-api-atws.onrender.com" }

    val capturedBitmap by ScreenCaptureService.capturedBitmap.collectAsState()
    val captureStatus by ScreenCaptureService.captureStatus.collectAsState()
    val isCapturing by ScreenCaptureService.isCapturing.collectAsState()

    var selectionMode by remember { mutableStateOf(SelectionMode.RECTANGLE) }
    val drawnPoints = remember { mutableStateListOf<ScreenPoint>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    var promptText by remember { mutableStateOf("") }
    var isAsking by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var messages by remember { mutableStateOf<List<OverlayMessage>>(emptyList()) }

    DisposableEffect(Unit) {
        onDispose { ScreenCaptureService.clearFrame() }
    }

    val captureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svcIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_CAPTURE_ONCE
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(context, svcIntent)
        } else {
            errorText = "Screen capture skipped. You can still type or speak a question below."
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (spoken.isNotBlank()) {
            promptText = if (promptText.isBlank()) spoken else "$promptText $spoken"
        }
    }

    // Smooth continuous live aurora phase (0 -> 2π)
    val inf = rememberInfiniteTransition(label = "edge_glow")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "glow_phase"
    )

    // Gemini Circle -> Pill launch morph + 2-stage 4-color launch -> calm blue glow
    var pillExpanded by remember { mutableStateOf(false) }
    var settledToBlue by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        pillExpanded = true
        delay(1700)
        settledToBlue = true
    }
    val morphProgress by animateFloatAsState(
        targetValue = if (pillExpanded) 1f else 0f,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "gemini_circle_to_pill"
    )
    val blueBlend by animateFloatAsState(
        targetValue = if (settledToBlue && !isAsking) 1f else 0f,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "gemini_two_stage_blend"
    )
    val activeGlowColors = listOf(
        lerp(GeminiRed, GeminiBlue, blueBlend),
        lerp(GeminiYellow, GeminiSkyBlue, blueBlend),
        lerp(GeminiGreen, GeminiLightBlue, blueBlend),
        lerp(GeminiBlue, GeminiBlue, blueBlend),
        lerp(GeminiRed, GeminiSkyBlue, blueBlend)
    )

    fun askJarvis(customPrompt: String? = null) {
        val question = (customPrompt ?: promptText).trim().ifBlank {
            if (capturedBitmap != null) "Explain what is selected on my screen." else return
        }
        if (isAsking) return
        isAsking = true
        errorText = null
        promptText = ""
        messages = messages + OverlayMessage("user", question)

        scope.launch {
            try {
                val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                val bmp = capturedBitmap
                if (bmp != null && messages.count { it.role == "assistant" } == 0) {
                    val encoded = withContext(Dispatchers.Default) {
                        encodeCroppedOrFull(bmp, drawnPoints.toList(), canvasSize)
                    }
                    api.analyzeImage(
                        serverUrl = serverUrl,
                        imageBase64 = encoded,
                        mimeType = "image/jpeg",
                        prompt = question,
                        geminiApiKey = geminiKey
                    ).onSuccess { reply ->
                        messages = messages + OverlayMessage("assistant", reply)
                    }.onFailure { err ->
                        errorText = err.message ?: "Could not analyze screen."
                    }
                } else {
                    val localExecNotes = mutableListOf<String>()
                    var launchedExternal = false
                    api.streamChat(
                        serverUrl = serverUrl,
                        message = question,
                        geminiApiKey = geminiKey,
                        memoryContext = memoryStore.buildContextSnippet(),
                        onDeviceAction = { cmdId, actType, actPayload ->
                            val execRes = deviceExecutor.execute(cmdId, actType, actPayload)
                            val ok = execRes.optBoolean("ok", false)
                            if (ok && (actType.contains("launch") || actType.contains("open") || actType.contains("url") || actType.contains("search"))) {
                                launchedExternal = true
                            }
                            val msg = if (ok) {
                                execRes.optString("message", "Done on this device.")
                            } else {
                                execRes.optString("error").ifBlank { execRes.optString("message", "Could not run on this device.") }
                            }
                            if (msg.isNotBlank()) localExecNotes.add(msg)
                        }
                    ).onSuccess { reply ->
                        val finalReply = if (localExecNotes.isNotEmpty()) {
                            localExecNotes.joinToString("\n")
                        } else {
                            reply
                        }
                        messages = messages + OverlayMessage("assistant", finalReply)
                        if (launchedExternal) {
                            onClose()
                        }
                    }.onFailure { err ->
                        errorText = err.message ?: "Could not reach JARVIS."
                    }
                }
            } finally {
                isAsking = false
            }
        }
    }

    var showActionsMenu by remember { mutableStateOf(false) }
    val hasActiveOverlay = capturedBitmap != null || messages.isNotEmpty() || isCapturing

    fun launchCaptureConsent() {
        showActionsMenu = false
        val mgr = context.getSystemService(MediaProjectionManager::class.java)
        if (mgr != null) {
            runCatching { captureLauncher.launch(mgr.createScreenCaptureIntent()) }
                .onFailure { errorText = "Screen capture is unavailable on this device." }
        } else {
            errorText = "MediaProjection is unavailable on this device."
        }
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask JARVIS")
        }
        runCatching { voiceLauncher.launch(intent) }
            .onFailure { errorText = "Speech recognition is unavailable on this device." }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasActiveOverlay) Color(0xA605050A) else Color(0x2E000000))
            .then(
                if (!hasActiveOverlay) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClose
                    )
                } else {
                    Modifier
                }
            )
    ) {
        // Captured frame + interactive region selection canvas
        val bmp = capturedBitmap
        if (bmp != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(selectionMode) {
                        detectDragGestures(
                            onDragStart = { start ->
                                drawnPoints.clear()
                                drawnPoints.add(ScreenPoint(start.x, start.y))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                drawnPoints.add(ScreenPoint(change.position.x, change.position.y))
                            }
                        )
                    }
            ) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Captured screen",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (drawnPoints.size >= 2) {
                        val stroke = Stroke(width = 6f)
                        val brush = Brush.linearGradient(listOf(JarvisCyan, JarvisViolet, JarvisMagenta))
                        when (selectionMode) {
                            SelectionMode.RECTANGLE -> {
                                val minX = drawnPoints.minOf { it.x }
                                val minY = drawnPoints.minOf { it.y }
                                val maxX = drawnPoints.maxOf { it.x }
                                val maxY = drawnPoints.maxOf { it.y }
                                drawRect(
                                    color = Color(0x289B6DFF),
                                    topLeft = Offset(minX, minY),
                                    size = Size(abs(maxX - minX), abs(maxY - minY))
                                )
                                drawRect(
                                    brush = brush,
                                    topLeft = Offset(minX, minY),
                                    size = Size(abs(maxX - minX), abs(maxY - minY)),
                                    style = stroke
                                )
                            }
                            SelectionMode.CIRCLE -> {
                                val minX = drawnPoints.minOf { it.x }
                                val minY = drawnPoints.minOf { it.y }
                                val maxX = drawnPoints.maxOf { it.x }
                                val maxY = drawnPoints.maxOf { it.y }
                                drawOval(
                                    color = Color(0x2838D9F5),
                                    topLeft = Offset(minX, minY),
                                    size = Size(abs(maxX - minX), abs(maxY - minY))
                                )
                                drawOval(
                                    brush = brush,
                                    topLeft = Offset(minX, minY),
                                    size = Size(abs(maxX - minX), abs(maxY - minY)),
                                    style = stroke
                                )
                            }
                            SelectionMode.FREEFORM -> {
                                val path = Path().apply {
                                    moveTo(drawnPoints.first().x, drawnPoints.first().y)
                                    for (i in 1 until drawnPoints.size) {
                                        lineTo(drawnPoints[i].x, drawnPoints[i].y)
                                    }
                                }
                                drawPath(path, brush = brush, style = stroke)
                            }
                        }
                    }
                }
            }
        }

        // Fullscreen Gemini "Infinity" perimeter edge glow (4-color burst -> calm blue; intensifies when active)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val dx = cos(phase) * w * 0.65f
            val dy = sin(phase) * h * 0.65f
            val edgeAlpha = if (hasActiveOverlay || isAsking || !settledToBlue) 0.92f else 0.42f
            drawRect(
                brush = Brush.linearGradient(
                    colors = activeGlowColors,
                    start = Offset(cx - dx, cy - dy),
                    end = Offset(cx + dx, cy + dy)
                ),
                alpha = edgeAlpha,
                style = Stroke(width = if (hasActiveOverlay || isAsking) 16f else 10f)
            )
        }
        if (hasActiveOverlay) {

            // Minimal top status & Close / Stop controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LiquidGlassSurface(cornerRadius = 999.dp, tintAlpha = 0.72f, borderAlpha = 0.28f) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isCapturing) "Capturing frame..." else "JARVIS · $activationSource",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isCapturing) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(JarvisRose)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop capture", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0xB8141422))
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // Bottom floating glowing Ask JARVIS pill bar + contextual bubbles/chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {} // swallow clicks so tapping the bar doesn't dismiss
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Conversation replies floating cleanly above the pill
            if (messages.isNotEmpty()) {
                LiquidGlassSurface(
                    cornerRadius = 22.dp,
                    tintAlpha = 0.84f,
                    borderAlpha = 0.24f,
                    accentGlow = JarvisViolet,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(messages) { m ->
                            val isUser = m.role == "user"
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isUser) Color(0x339B6DFF) else Color(0x1EFFFFFF))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = m.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            // Capture status or error chip
            if (captureStatus.isNotBlank() && bmp != null && messages.isEmpty()) {
                Text(
                    text = captureStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisCyan,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
            if (!errorText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xD92B0F1A))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(errorText!!, style = MaterialTheme.typography.bodySmall, color = JarvisRose)
                }
            }

            // Expandable '+' quick actions row (Capture Screen, Close)
            AnimatedVisibility(
                visible = showActionsMenu && bmp == null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SelectionModeChip("Capture Screen", Icons.Rounded.Screenshot, true) {
                        launchCaptureConsent()
                    }
                    SelectionModeChip("Close", Icons.Rounded.Close, false) {
                        onClose()
                    }
                }
            }

            // Selection mode chips when a screenshot frame is active
            if (bmp != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SelectionModeChip("Rectangle", Icons.Rounded.CropFree, selectionMode == SelectionMode.RECTANGLE) {
                        selectionMode = SelectionMode.RECTANGLE
                    }
                    SelectionModeChip("Circle", Icons.Rounded.RadioButtonUnchecked, selectionMode == SelectionMode.CIRCLE) {
                        selectionMode = SelectionMode.CIRCLE
                    }
                    SelectionModeChip("Freeform", Icons.Rounded.Draw, selectionMode == SelectionMode.FREEFORM) {
                        selectionMode = SelectionMode.FREEFORM
                    }
                    if (drawnPoints.isNotEmpty()) {
                        Text(
                            text = "Clear",
                            color = JarvisCyan,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { drawnPoints.clear() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Floating Gemini-style "Ask JARVIS" pill bar (Circle -> Pill morph + 2-stage 4-color -> blue glow)
            val pillShape = RoundedCornerShape(32.dp)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = 0.24f + 0.76f * morphProgress
                        scaleY = 0.86f + 0.14f * morphProgress
                        translationY = (1f - morphProgress) * 28.dp.toPx()
                        alpha = 0.25f + 0.75f * morphProgress
                    }
                    .padding(horizontal = 2.dp, vertical = 4.dp)
            ) {
                // Smooth continuously orbiting layered outer halo glow (4-color burst -> calm Gemini Blue)
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    val cx = w * 0.5f
                    val cy = h * 0.5f
                    val sx = cx + cos(phase) * w * 0.62f
                    val sy = cy + sin(phase) * h * 1.1f
                    val ex = cx - cos(phase) * w * 0.62f
                    val ey = cy - sin(phase) * h * 1.1f
                    val glowBrush = Brush.linearGradient(
                        colors = activeGlowColors,
                        start = Offset(sx, sy),
                        end = Offset(ex, ey)
                    )
                    val corner = CornerRadius(36.dp.toPx(), 36.dp.toPx())
                    // Wide ambient aura (intensifies while asking)
                    val pulseAlpha = if (isAsking) 0.36f else 0.26f
                    drawRoundRect(
                        brush = glowBrush,
                        topLeft = Offset(-11.dp.toPx(), -11.dp.toPx()),
                        size = Size(w + 22.dp.toPx(), h + 22.dp.toPx()),
                        cornerRadius = CornerRadius(43.dp.toPx(), 43.dp.toPx()),
                        alpha = pulseAlpha
                    )
                    // Mid glowing rim
                    drawRoundRect(
                        brush = glowBrush,
                        topLeft = Offset(-5.5.dp.toPx(), -5.5.dp.toPx()),
                        size = Size(w + 11.dp.toPx(), h + 11.dp.toPx()),
                        cornerRadius = CornerRadius(38.dp.toPx(), 38.dp.toPx()),
                        alpha = if (isAsking) 0.66f else 0.54f
                    )
                    // Tight neon live edge
                    drawRoundRect(
                        brush = glowBrush,
                        topLeft = Offset(-1.5.dp.toPx(), -1.5.dp.toPx()),
                        size = Size(w + 3.dp.toPx(), h + 3.dp.toPx()),
                        cornerRadius = corner,
                        alpha = 0.94f
                    )
                }

                // Deep obsidian frosted glass rounded pill with crisp illuminated inner rim
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clip(pillShape)
                        .background(Color(0xF007080F))
                        .border(
                            width = 1.25.dp,
                            brush = Brush.linearGradient(
                                listOf(
                                    Color(0xD9FFFFFF),
                                    lerp(GeminiBlue, GeminiLightBlue, blueBlend).copy(alpha = 0.72f),
                                    Color(0xCCDBEAFE)
                                )
                            ),
                            shape = pillShape
                        )
                        .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // '+' button (toggle capture / actions)
                    IconButton(
                        onClick = {
                            if (bmp == null) showActionsMenu = !showActionsMenu
                            else launchCaptureConsent()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Capture screen or actions",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // Center "Ask JARVIS" input
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (promptText.isEmpty()) {
                            Text(
                                text = if (bmp != null) "Ask about screen..." else "Ask JARVIS",
                                color = Color(0xCCEEF0F8),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Normal
                            )
                        }
                        BasicTextField(
                            value = promptText,
                            onValueChange = { promptText = it },
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            cursorBrush = SolidColor(JarvisCyan),
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { askJarvis() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Mic button (voice input with signature Gemini light-blue ring)
                    IconButton(
                        onClick = { launchVoiceInput() },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .border(
                                width = 1.25.dp,
                                color = lerp(GeminiBlue, GeminiLightBlue, blueBlend).copy(alpha = 0.65f),
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Voice input",
                            tint = GeminiLightBlue,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    Spacer(Modifier.width(4.dp))

                    // Far-right circular Live / Waveform-Sparkle button (or Send when text entered)
                    if (isAsking) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1A1B27)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = GeminiLightBlue,
                                strokeWidth = 2.dp
                            )
                        }
                    } else if (promptText.isNotBlank()) {
                        IconButton(
                            onClick = { askJarvis() },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(GeminiBlue, GeminiSkyBlue, GeminiLightBlue)))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "Send to JARVIS",
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF181925))
                                .border(1.dp, Color(0x28FFFFFF), CircleShape)
                                .clickable { launchCaptureConsent() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Ask about screen",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = Color(0xFFE8D8FF),
                                modifier = Modifier
                                    .size(10.dp)
                                    .align(Alignment.TopEnd)
                                    .padding(top = 0.dp, end = 0.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionModeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Color(0xCC8B5CF6) else Color(0xCC12131F))
            .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
    }
}

private fun encodeCroppedOrFull(bitmap: Bitmap, points: List<ScreenPoint>, canvasSize: IntSize): String {
    val cropBounds = SelectionMath.computeCropBounds(
        points = points,
        viewWidth = canvasSize.width.toFloat(),
        viewHeight = canvasSize.height.toFloat(),
        bitmapWidth = bitmap.width,
        bitmapHeight = bitmap.height
    )
    val target = if (cropBounds != null) {
        runCatching {
            Bitmap.createBitmap(bitmap, cropBounds.left, cropBounds.top, cropBounds.width, cropBounds.height)
        }.getOrDefault(bitmap)
    } else {
        bitmap
    }
    // Downscale if huge so Vision uploads are fast and reliable
    val maxSide = 1280
    val scaled = if (target.width > maxSide || target.height > maxSide) {
        val ratio = minOf(maxSide.toFloat() / target.width, maxSide.toFloat() / target.height)
        Bitmap.createScaledBitmap(
            target,
            (target.width * ratio).toInt().coerceAtLeast(1),
            (target.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    } else {
        target
    }
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
    if (scaled !== target && scaled !== bitmap) scaled.recycle()
    if (target !== bitmap) target.recycle()
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}

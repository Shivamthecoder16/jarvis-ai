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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.jarvis.companion.activation.ActivationManager
import com.jarvis.companion.data.AiProvider
import com.jarvis.companion.data.ApiKeyStorage
import com.jarvis.companion.data.JarvisApiClient
import com.jarvis.companion.data.LocalMemoryStore
import com.jarvis.companion.data.SecureStorage
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisCompanionTheme
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.abs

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

    // Smooth animated edge glow
    val inf = rememberInfiniteTransition(label = "edge_glow")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Reverse),
        label = "glow_phase"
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
                    api.streamChat(
                        serverUrl = serverUrl,
                        message = question,
                        geminiApiKey = geminiKey,
                        memoryContext = memoryStore.buildContextSnippet()
                    ).onSuccess { reply ->
                        messages = messages + OverlayMessage("assistant", reply)
                    }.onFailure { err ->
                        errorText = err.message ?: "Could not reach JARVIS."
                    }
                }
            } finally {
                isAsking = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB805050A))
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

        // Animated liquid-glass edge glow border
        Canvas(modifier = Modifier.fillMaxSize()) {
            val colors = if (phase < 0.5f) {
                listOf(JarvisViolet, JarvisMagenta, JarvisCyan, JarvisViolet)
            } else {
                listOf(JarvisCyan, JarvisViolet, JarvisMagenta, JarvisCyan)
            }
            drawRect(
                brush = Brush.linearGradient(colors),
                style = Stroke(width = 14f)
            )
        }

        // Top controls bar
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
                        text = if (isCapturing) "Capturing frame..." else "Screen Intelligence · $activationSource",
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
                        .background(Color(0xAA161626))
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Bottom liquid-glass Ask JARVIS panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Selection mode picker when screenshot exists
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

            LiquidGlassSurface(
                cornerRadius = 24.dp,
                tintAlpha = 0.84f,
                borderAlpha = 0.30f,
                accentGlow = JarvisViolet,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (bmp == null && messages.isEmpty()) {
                        Text(
                            text = "Ask JARVIS about your screen",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "JARVIS never captures your screen secretly. Tap below to capture one frame with Android permission, or just type/speak a question.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB8BCD4)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val mgr = context.getSystemService(MediaProjectionManager::class.java)
                                    if (mgr != null) {
                                        runCatching { captureLauncher.launch(mgr.createScreenCaptureIntent()) }
                                            .onFailure { errorText = "Screen capture is unavailable on this device." }
                                    } else {
                                        errorText = "MediaProjection is unavailable on this device."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisViolet),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Screenshot, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Capture Screen")
                            }
                            OutlinedButton(
                                onClick = onClose,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Back to App", color = Color.White)
                            }
                        }
                    } else if (captureStatus.isNotBlank() && messages.isEmpty()) {
                        Text(captureStatus, style = MaterialTheme.typography.bodySmall, color = JarvisCyan)
                    }

                    if (messages.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(messages) { m ->
                                val isUser = m.role == "user"
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isUser) Color(0x339B6DFF) else Color(0x22FFFFFF))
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

                    if (!errorText.isNullOrBlank()) {
                        Text(errorText!!, style = MaterialTheme.typography.bodySmall, color = JarvisRose)
                    }

                    // Input composer
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextField(
                            value = promptText,
                            onValueChange = { promptText = it },
                            placeholder = {
                                Text(
                                    if (bmp != null) "Ask about this selection..." else "Ask JARVIS anything...",
                                    color = Color(0xFF9AA0B8)
                                )
                            },
                            singleLine = false,
                            maxLines = 3,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color(0x440B0B16),
                                unfocusedContainerColor = Color(0x440B0B16),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask JARVIS")
                                }
                                runCatching { voiceLauncher.launch(intent) }
                                    .onFailure { errorText = "Speech recognition is unavailable on this device." }
                            }
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Voice input", tint = Color(0xFFD0D4EA))
                        }
                        if (isAsking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp).padding(4.dp),
                                color = JarvisCyan,
                                strokeWidth = 2.dp
                            )
                        } else {
                            IconButton(
                                onClick = { askJarvis() },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(JarvisViolet, JarvisCyan)))
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Ask JARVIS", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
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
            .background(if (selected) Color(0xCC9B6DFF) else Color(0xAA161626))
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

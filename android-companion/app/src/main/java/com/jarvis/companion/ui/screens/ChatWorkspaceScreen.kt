package com.jarvis.companion.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.companion.data.AppMode
import com.jarvis.companion.data.ModelCatalogItem
import com.jarvis.companion.ui.components.JarvisLuminousEmblem
import com.jarvis.companion.ui.components.LiquidGlassChip
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.components.MarkdownMessage
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisEmerald
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisPurple
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet
import java.util.Calendar

private fun timeGreeting(userName: String?): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val base = when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }
    val clean = userName?.trim()?.substringBefore(' ')?.take(24).orEmpty()
    return if (clean.isNotEmpty()) "$base, $clean" else base
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatWorkspaceScreen(
    mode: AppMode,
    onModeChange: (AppMode) -> Unit,
    onToggleSidebar: () -> Unit,
    models: List<ModelCatalogItem>,
    selectedModel: ModelCatalogItem?,
    onSelectModel: (ModelCatalogItem) -> Unit,
    messages: List<AgentChatEntry>,
    streamingText: String,
    streamingStatus: String?,
    isStreaming: Boolean,
    goals: List<AgentGoalEntry>,
    errorMessage: String?,
    onSendChat: (String) -> Unit,
    onCreateGoal: (String) -> Unit,
    onStepGoal: (String) -> Unit,
    onStopGoal: (String) -> Unit,
    onOpenAttachmentNotice: (String) -> Unit,
    onReplanGoal: (String) -> Unit = {},
    onAttachFileContent: (fileName: String, content: String) -> Unit = { _, _ -> },
    onAttachBinaryFile: (fileName: String, bytes: ByteArray, mimeType: String) -> Unit = { _, _, _ -> },
    onAttachImageBase64: (base64: String, mimeType: String) -> Unit = { _, _ -> },
    screenUseArmed: Boolean = false,
    onStopScreenUse: () -> Unit = {},
    onStopStreaming: () -> Unit = {},
    onRegenerateLast: () -> Unit = {},
    userName: String? = null,
    reduceMotion: Boolean = false
) {
    var input by remember { mutableStateOf("") }
    var showModelSheet by remember { mutableStateOf(false) }
    var voiceLoopActive by remember { mutableStateOf(false) }
    var wasStreaming by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = LocalClipboardManager.current

    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val mime = context.contentResolver.getType(uri).orEmpty()
                val displayName = context.contentResolver.query(
                    uri,
                    arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "attachment.txt"
                val isPdf = mime.equals("application/pdf", ignoreCase = true) ||
                    displayName.lowercase().endsWith(".pdf")
                if (isPdf) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    if (bytes.isEmpty()) {
                        onOpenAttachmentNotice("Selected PDF is empty.")
                    } else if (bytes.size > 5 * 1024 * 1024) {
                        onOpenAttachmentNotice("PDF is larger than 5 MB limit.")
                    } else {
                        onAttachBinaryFile(displayName, bytes, "application/pdf")
                    }
                } else {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    onAttachFileContent(displayName, text.take(12000))
                }
            }.onFailure {
                onOpenAttachmentNotice("Could not read file: ${it.message}")
            }
        }
    }

    val imagePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                onAttachImageBase64(b64, mime)
            }.onFailure {
                onOpenAttachmentNotice("Could not read image: ${it.message}")
            }
        }
    }

    val voiceLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val matches = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
        val spoken = matches?.firstOrNull().orEmpty().trim()
        if (spoken.isNotBlank()) {
            if (voiceLoopActive) {
                if (mode == AppMode.CHAT) onSendChat(spoken) else onCreateGoal(spoken)
            } else {
                input = if (input.isBlank()) spoken else "$input $spoken"
            }
        } else if (voiceLoopActive && result.resultCode == android.app.Activity.RESULT_CANCELED) {
            voiceLoopActive = false
        }
    }

    fun launchVoiceInput() {
        val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(
                android.speech.RecognizerIntent.EXTRA_PROMPT,
                if (voiceLoopActive) "Hands-Free: Speak to JARVIS" else "Speak to JARVIS"
            )
        }
        runCatching { voiceLauncher.launch(intent) }
            .onFailure {
                voiceLoopActive = false
                onOpenAttachmentNotice("Speech recognition is not available on this device.")
            }
    }

    LaunchedEffect(isStreaming, voiceLoopActive) {
        if (wasStreaming && !isStreaming && voiceLoopActive) {
            kotlinx.coroutines.delay(550)
            if (voiceLoopActive && !isStreaming) {
                launchVoiceInput()
            }
        }
        wasStreaming = isStreaming
    }

    LaunchedEffect(messages.size, streamingText.length) {
        val total = messages.size + if (streamingText.isNotEmpty()) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Floating Liquid Glass Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    LiquidGlassSurface(
                        cornerRadius = 14.dp,
                        tintAlpha = 0.45f,
                        borderAlpha = 0.22f,
                        modifier = Modifier.size(40.dp)
                    ) {
                        IconButton(onClick = onToggleSidebar, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                Icons.Rounded.Menu,
                                contentDescription = "Open menu",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    LiquidGlassSurface(
                        cornerRadius = 999.dp,
                        tintAlpha = 0.45f,
                        borderAlpha = 0.24f,
                        accentGlow = JarvisCyan,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable { showModelSheet = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(listOf(JarvisCyan, JarvisViolet))
                                    )
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = selectedModel?.displayName ?: "JARVIS",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Choose model",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.size(8.dp))

                // Glass Mode Switch: Chat | Agent
                LiquidGlassSurface(
                    cornerRadius = 999.dp,
                    tintAlpha = 0.50f,
                    borderAlpha = 0.24f,
                    accentGlow = if (mode == AppMode.AGENT) JarvisMagenta else JarvisCyan
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        val chatActive = mode == AppMode.CHAT
                        val activeBrush = Brush.linearGradient(
                            if (mode == AppMode.CHAT) listOf(JarvisViolet.copy(alpha = 0.72f), JarvisBlue.copy(alpha = 0.65f))
                            else listOf(JarvisPurple.copy(alpha = 0.78f), JarvisMagenta.copy(alpha = 0.72f))
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .then(
                                    if (chatActive) Modifier.background(activeBrush) else Modifier
                                )
                                .clickable { onModeChange(AppMode.CHAT) }
                                .padding(horizontal = 13.dp, vertical = 6.dp)
                        ) {
                            Text(
                                "Chat",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (chatActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .then(
                                    if (!chatActive) Modifier.background(activeBrush) else Modifier
                                )
                                .clickable { onModeChange(AppMode.AGENT) }
                                .padding(horizontal = 13.dp, vertical = 6.dp)
                        ) {
                            Text(
                                "Agent",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (!chatActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (screenUseArmed) {
                LiquidGlassSurface(
                    cornerRadius = 14.dp,
                    tintAlpha = 0.65f,
                    borderAlpha = 0.5f,
                    accentGlow = JarvisRose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Active device control armed",
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisRose,
                            fontWeight = FontWeight.SemiBold
                        )
                        Button(
                            onClick = onStopScreenUse,
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisRose),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Stop", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                LiquidGlassSurface(
                    cornerRadius = 14.dp,
                    tintAlpha = 0.68f,
                    borderAlpha = 0.45f,
                    accentGlow = JarvisRose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = errorMessage,
                        color = JarvisRose,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Main Content Area
            if (mode == AppMode.CHAT) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (messages.isEmpty() && streamingText.isEmpty()) {
                        // Reference-inspired Liquid Glass Home Screen (scroll-safe on landscape & keyboard)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .widthIn(max = 640.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp, vertical = 16.dp)
                        ) {
                            JarvisLuminousEmblem(size = 96.dp, reduceMotion = reduceMotion)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = timeGreeting(userName),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "How can I help\nyou today?",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LiquidGlassChip(
                                    label = "Research something",
                                    icon = Icons.Rounded.Public,
                                    accent = JarvisCyan,
                                    onClick = { if (!isStreaming) onSendChat("Research the latest breakthroughs in renewable energy") }
                                )
                                LiquidGlassChip(
                                    label = "Write code",
                                    icon = Icons.Rounded.Code,
                                    accent = JarvisBlue,
                                    onClick = { if (!isStreaming) onSendChat("Write a clean Python function to sort a list of dictionaries by key") }
                                )
                                LiquidGlassChip(
                                    label = "Analyze a file",
                                    icon = Icons.Rounded.Description,
                                    accent = JarvisViolet,
                                    onClick = { filePicker.launch(arrayOf("text/*", "application/json")) }
                                )
                                LiquidGlassChip(
                                    label = "Create an image",
                                    icon = Icons.Rounded.Image,
                                    accent = JarvisMagenta,
                                    onClick = { input = "Create an image of " }
                                )
                                LiquidGlassChip(
                                    label = "Control my device",
                                    icon = Icons.Rounded.Devices,
                                    accent = JarvisCyan,
                                    onClick = { if (!isStreaming) onSendChat("Open Settings") }
                                )
                                LiquidGlassChip(
                                    label = "Start Agent Mode",
                                    icon = Icons.Rounded.AutoAwesome,
                                    accent = JarvisPurple,
                                    onClick = { onModeChange(AppMode.AGENT) }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 780.dp)
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            item { Spacer(modifier = Modifier.height(4.dp)) }
                            itemsIndexed(messages) { idx, msg ->
                                if (msg.role == "user") {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        LiquidGlassSurface(
                                            cornerRadius = 20.dp,
                                            tintAlpha = 0.62f,
                                            borderAlpha = 0.30f,
                                            accentGlow = JarvisViolet,
                                            modifier = Modifier.widthIn(max = 520.dp)
                                        ) {
                                            Text(
                                                text = msg.content,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                                            )
                                        }
                                    }
                                } else {
                                    LiquidGlassSurface(
                                        cornerRadius = 20.dp,
                                        tintAlpha = 0.44f,
                                        borderAlpha = 0.16f,
                                        accentGlow = JarvisCyan,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
                                            val generatedBitmap = remember(msg.imageBase64) {
                                                msg.imageBase64?.let { b64 ->
                                                    runCatching {
                                                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                                    }.getOrNull()
                                                }
                                            }
                                            if (generatedBitmap != null) {
                                                Image(
                                                    bitmap = generatedBitmap.asImageBitmap(),
                                                    contentDescription = msg.content.ifBlank { "Generated image" },
                                                    contentScale = ContentScale.FillWidth,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(14.dp))
                                                )
                                                Spacer(modifier = Modifier.height(10.dp))
                                            }
                                            MarkdownMessage(content = msg.content)
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = when (msg.mode.lowercase()) {
                                                        "demo" -> "Demo mode (simulated)"
                                                        "device" -> "Device action"
                                                        else -> msg.mode
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                if (!msg.imageBase64.isNullOrBlank()) {
                                                    IconButton(
                                                        onClick = {
                                                            saveGeneratedImageToGallery(
                                                                context = context,
                                                                base64Data = msg.imageBase64,
                                                                mimeType = msg.imageMimeType ?: "image/png"
                                                            )
                                                        },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Rounded.Download,
                                                            contentDescription = "Save image to gallery",
                                                            tint = JarvisCyan,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                                IconButton(
                                                    onClick = { clipboard.setText(AnnotatedString(msg.content)) },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.ContentCopy,
                                                        contentDescription = "Copy response",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                                if (idx == messages.lastIndex && !isStreaming) {
                                                    IconButton(
                                                        onClick = onRegenerateLast,
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Rounded.Refresh,
                                                            contentDescription = "Regenerate response",
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (isStreaming || streamingText.isNotEmpty()) {
                                item {
                                    LiquidGlassSurface(
                                        cornerRadius = 20.dp,
                                        tintAlpha = 0.44f,
                                        borderAlpha = 0.22f,
                                        accentGlow = JarvisCyan,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (!streamingStatus.isNullOrBlank() && streamingText.isEmpty()) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(14.dp),
                                                        strokeWidth = 2.dp,
                                                        color = JarvisCyan
                                                    )
                                                    Text(
                                                        text = streamingStatus,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            if (streamingText.isNotEmpty()) {
                                                MarkdownMessage(content = streamingText)
                                            }
                                        }
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(8.dp)) }
                        }
                    }
                }
            } else {
                // Distinct Liquid Glass Agent Mode Execution Panel
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        LiquidGlassSurface(
                            cornerRadius = 22.dp,
                            tintAlpha = 0.56f,
                            borderAlpha = 0.30f,
                            accentGlow = JarvisMagenta,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(20.dp))
                                    Text(
                                        "Agent Mode",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    "Open apps directly on this device or plan multi-step tasks with safety checks and approvals.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (goals.isEmpty()) {
                        item {
                            LiquidGlassSurface(
                                cornerRadius = 18.dp,
                                tintAlpha = 0.38f,
                                borderAlpha = 0.16f,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        "No active tasks yet. Try one:",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LiquidGlassChip(label = "Open Settings", accent = JarvisCyan, onClick = { onCreateGoal("Open Settings") })
                                        LiquidGlassChip(label = "Open Chrome", accent = JarvisBlue, onClick = { onCreateGoal("Open Chrome") })
                                        LiquidGlassChip(label = "Open YouTube", accent = JarvisMagenta, onClick = { onCreateGoal("Open YouTube") })
                                    }
                                }
                            }
                        }
                    } else {
                        items(goals, key = { it.id }) { g ->
                            val active = g.status == "planned" || g.status == "running" || g.status == "awaiting_approval"
                            val statusColor = when (g.status) {
                                "completed" -> JarvisEmerald
                                "failed", "blocked", "cancelled" -> JarvisRose
                                else -> JarvisCyan
                            }
                            LiquidGlassSurface(
                                cornerRadius = 20.dp,
                                tintAlpha = 0.54f,
                                borderAlpha = 0.26f,
                                accentGlow = statusColor,
                                modifier = Modifier.fillMaxWidth().animateContentSize()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            g.goal,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(statusColor.copy(alpha = 0.16f))
                                                .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                                .padding(horizontal = 10.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = g.status,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = statusColor
                                            )
                                        }
                                    }
                                    if (g.summary.isNotBlank()) {
                                        Text(
                                            text = g.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (active) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = { onStepGoal(g.id) },
                                                enabled = !isStreaming,
                                                shape = RoundedCornerShape(10.dp)
                                            ) { Text("Run Next Step") }
                                            Button(
                                                onClick = { onStopGoal(g.id) },
                                                colors = ButtonDefaults.buttonColors(containerColor = JarvisRose),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.size(4.dp))
                                                Text("Stop Agent", color = Color.White)
                                            }
                                        }
                                    } else if (g.status == "failed") {
                                        OutlinedButton(
                                            onClick = { onReplanGoal(g.id) },
                                            enabled = !isStreaming,
                                            shape = RoundedCornerShape(10.dp)
                                        ) { Text("Replan & Retry") }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(8.dp)) }
                }
            }

            // Floating Liquid Glass Input Composer
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                LiquidGlassSurface(
                    cornerRadius = 28.dp,
                    tintAlpha = 0.56f,
                    borderAlpha = 0.34f,
                    accentGlow = if (mode == AppMode.AGENT) JarvisViolet else JarvisBlue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 780.dp)
                        .animateContentSize()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { filePicker.launch(arrayOf("text/*", "application/json", "application/pdf")) }) {
                            Icon(Icons.Rounded.AttachFile, contentDescription = "Attach file or PDF", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { imagePicker.launch("image/*") }) {
                            Icon(Icons.Rounded.Image, contentDescription = "Upload image", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = {
                                Text(if (mode == AppMode.CHAT) "Ask JARVIS anything..." else "Tell JARVIS what to do...")
                            },
                            maxLines = 4,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                cursorColor = JarvisCyan,
                                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                voiceLoopActive = !voiceLoopActive
                                if (voiceLoopActive) {
                                    launchVoiceInput()
                                }
                            }
                        ) {
                            Icon(
                                Icons.Rounded.RecordVoiceOver,
                                contentDescription = if (voiceLoopActive) "Stop hands-free voice mode" else "Start hands-free voice mode",
                                tint = if (voiceLoopActive) JarvisCyan else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                voiceLoopActive = false
                                launchVoiceInput()
                            }
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Voice input", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (isStreaming) {
                            IconButton(
                                onClick = onStopStreaming,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(JarvisRose)
                            ) {
                                Icon(
                                    Icons.Rounded.Stop,
                                    contentDescription = "Stop generating",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            val canSend = input.isNotBlank()
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (canSend) Brush.linearGradient(listOf(JarvisBlue, JarvisViolet, JarvisCyan))
                                        else Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant))
                                    )
                                    .clickable(enabled = canSend) {
                                        val trimmed = input.trim()
                                        if (trimmed.isNotEmpty()) {
                                            input = ""
                                            if (mode == AppMode.CHAT) onSendChat(trimmed) else onCreateGoal(trimmed)
                                        }
                                    }
                            ) {
                                Icon(
                                    Icons.Rounded.ArrowUpward,
                                    contentDescription = "Send",
                                    tint = if (canSend) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showModelSheet) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Select AI Model", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                models.forEach { m ->
                    val isSelected = selectedModel?.id == m.id && selectedModel?.provider == m.provider
                    LiquidGlassSurface(
                        cornerRadius = 14.dp,
                        tintAlpha = if (isSelected) 0.72f else 0.42f,
                        borderAlpha = if (isSelected) 0.55f else 0.16f,
                        accentGlow = if (isSelected) JarvisCyan else JarvisViolet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = m.available) {
                                onSelectModel(m)
                                showModelSheet = false
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m.displayName, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    m.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Text("Active", style = MaterialTheme.typography.labelSmall, color = JarvisCyan, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

private fun saveGeneratedImageToGallery(
    context: Context,
    base64Data: String,
    mimeType: String
) {
    runCatching {
        val bytes = Base64.decode(base64Data, Base64.DEFAULT)
        val ext = when {
            mimeType.contains("jpeg", ignoreCase = true) || mimeType.contains("jpg", ignoreCase = true) -> "jpg"
            mimeType.contains("webp", ignoreCase = true) -> "webp"
            else -> "png"
        }
        val filename = "JARVIS_${System.currentTimeMillis()}.$ext"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/JARVIS AI")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create gallery entry.")
        resolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
        } ?: error("Could not write image file.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        Toast.makeText(context, "Saved to Pictures/JARVIS AI", Toast.LENGTH_SHORT).show()
    }.onFailure { err ->
        Toast.makeText(context, "Could not save image: ${err.message}", Toast.LENGTH_SHORT).show()
    }
}

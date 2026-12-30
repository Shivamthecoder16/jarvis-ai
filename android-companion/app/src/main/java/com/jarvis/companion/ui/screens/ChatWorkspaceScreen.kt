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
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.OpenInNew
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.unit.sp
import com.jarvis.companion.data.AppMode
import com.jarvis.companion.data.ModelCatalogItem
import com.jarvis.companion.ui.components.JarvisLuminousEmblem
import com.jarvis.companion.ui.components.LiquidGlassAuroraCard
import com.jarvis.companion.ui.components.LiquidGlassChip
import com.jarvis.companion.ui.components.LiquidGlassCircleButton
import com.jarvis.companion.ui.components.LiquidGlassQuickPill
import com.jarvis.companion.ui.components.JarvisThinkingBubble
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.components.MarkdownMessage
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCrimson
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
    onDecideApproval: (approvalId: String, approve: Boolean, isHighRisk: Boolean) -> Unit = { _, _, _ -> },
    onReadAloud: (String) -> Unit = {},
    onStopReadAloud: () -> Unit = {},
    initialSharedText: String? = null,
    userName: String? = null,
    reduceMotion: Boolean = false
) {
    var input by remember { mutableStateOf("") }
    var speakingIndex by remember { mutableStateOf<Int?>(null) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var voiceLoopActive by remember { mutableStateOf(false) }
    var wasStreaming by remember { mutableStateOf(false) }
    LaunchedEffect(initialSharedText) {
        if (!initialSharedText.isNullOrBlank()) {
            input = if (initialSharedText.startsWith("http://") || initialSharedText.startsWith("https://")) {
                "Summarize this link: $initialSharedText"
            } else {
                initialSharedText
            }
        }
    }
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
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val nearBottom = messages.size <= 1 || lastVisible >= total - 3
            if (nearBottom) {
                listState.animateScrollToItem(total - 1)
            }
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
            // Exact Liquid Glass Top Bar: Menu circle | ⚡ Model pill | Mode/Chat circle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LiquidGlassCircleButton(
                    icon = Icons.Rounded.Menu,
                    contentDescription = "Open menu",
                    onClick = onToggleSidebar,
                    size = 44.dp,
                    iconSize = 20.dp
                )

                LiquidGlassSurface(
                    cornerRadius = 999.dp,
                    tintAlpha = 0.62f,
                    borderAlpha = 0.30f,
                    accentGlow = Color.White,
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .clickable { showModelSheet = true }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = Color(0xFFFDE047),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = selectedModel?.displayName ?: "JARVIS AI",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Choose model",
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                LiquidGlassCircleButton(
                    icon = if (mode == AppMode.AGENT) Icons.Rounded.AutoAwesome else Icons.Rounded.ChatBubbleOutline,
                    contentDescription = if (mode == AppMode.AGENT) "Switch to Chat mode" else "Switch to Agent mode",
                    onClick = {
                        onModeChange(if (mode == AppMode.CHAT) AppMode.AGENT else AppMode.CHAT)
                    },
                    size = 44.dp,
                    iconSize = 19.dp,
                    accentTint = if (mode == AppMode.AGENT) JarvisMagenta else null,
                    activeGlow = mode == AppMode.AGENT
                )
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
                        // Exact reference Liquid Glass Home Screen
                        Column(
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 600.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 22.dp, vertical = 20.dp)
                        ) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "How can I help\nyou?",
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = 38.sp,
                                    lineHeight = 44.sp,
                                    letterSpacing = (-0.6).sp
                                ),
                                fontWeight = FontWeight.Normal,
                                color = Color.White,
                                textAlign = TextAlign.Start
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            LiquidGlassAuroraCard(
                                title = "Creative images",
                                subtitle = "Personalized Art Creation",
                                icon = Icons.Rounded.Image,
                                auroraStart = JarvisCrimson,
                                auroraEnd = JarvisMagenta,
                                onClick = { input = "Create an image of " }
                            )
                            LiquidGlassAuroraCard(
                                title = "Online search",
                                subtitle = "AI-powered web search",
                                icon = Icons.Rounded.Language,
                                auroraStart = JarvisPurple,
                                auroraEnd = JarvisCyan,
                                onClick = {
                                    if (!isStreaming) {
                                        input = "Search the web for "
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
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
                                            if (!msg.pendingApprovalId.isNullOrBlank()) {
                                                Spacer(modifier = Modifier.height(8.dp))
                                                val isHigh = msg.pendingApprovalRisk.equals("HIGH", ignoreCase = true)
                                                val decision = msg.approvalDecision
                                                if (decision != null) {
                                                    val badgeColor = if (decision == "approved") JarvisEmerald else JarvisRose
                                                    Text(
                                                        text = if (decision == "approved") "Approved & executed" else "Denied",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = badgeColor
                                                    )
                                                } else {
                                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        if (!msg.pendingApprovalSummary.isNullOrBlank()) {
                                                            Text(
                                                                text = msg.pendingApprovalSummary,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            Button(
                                                                onClick = { onDecideApproval(msg.pendingApprovalId, true, isHigh) },
                                                                colors = ButtonDefaults.buttonColors(containerColor = JarvisEmerald),
                                                                shape = RoundedCornerShape(10.dp),
                                                                modifier = Modifier.height(34.dp)
                                                            ) {
                                                                Text("Approve", style = MaterialTheme.typography.labelMedium, color = Color.White)
                                                            }
                                                            OutlinedButton(
                                                                onClick = { onDecideApproval(msg.pendingApprovalId, false, isHigh) },
                                                                shape = RoundedCornerShape(10.dp),
                                                                modifier = Modifier.height(34.dp)
                                                            ) {
                                                                Text("Deny", style = MaterialTheme.typography.labelMedium, color = JarvisRose)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            // Perplexity-style clickable source chips (from web_research or markdown links)
                                            val displaySources = remember(msg.sources, msg.content) {
                                                val seen = mutableSetOf<String>()
                                                val merged = mutableListOf<SourceChip>()
                                                msg.sources.forEach { s ->
                                                    if (s.url.startsWith("http") && seen.add(s.url)) merged.add(s)
                                                }
                                                Regex("(?<!!)\\[([^\\]]{2,60})]\\((https?://[^\\s)]+)\\)").findAll(msg.content).forEach { m ->
                                                    val u = m.groupValues[2]
                                                    if (!u.contains("image.pollinations.ai", ignoreCase = true) && seen.add(u)) {
                                                        merged.add(SourceChip(m.groupValues[1], u))
                                                    }
                                                }
                                                merged.take(6)
                                            }
                                            if (displaySources.isNotEmpty()) {
                                                Spacer(modifier = Modifier.height(8.dp))
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    displaySources.forEach { src ->
                                                        Row(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(999.dp))
                                                                .background(Color.White.copy(alpha = 0.08f))
                                                                .border(1.dp, JarvisCyan.copy(alpha = 0.30f), RoundedCornerShape(999.dp))
                                                                .clickable {
                                                                    runCatching {
                                                                        val intent = android.content.Intent(
                                                                            android.content.Intent.ACTION_VIEW,
                                                                            android.net.Uri.parse(src.url)
                                                                        )
                                                                        context.startActivity(intent)
                                                                    }
                                                                }
                                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                        ) {
                                                            Icon(
                                                                Icons.Rounded.OpenInNew,
                                                                contentDescription = null,
                                                                tint = JarvisCyan,
                                                                modifier = Modifier.size(12.dp)
                                                            )
                                                            Text(
                                                                text = src.title,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = Color.White.copy(alpha = 0.88f),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.widthIn(max = 150.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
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
                                                val isThisSpeaking = speakingIndex == idx
                                                IconButton(
                                                    onClick = {
                                                        if (isThisSpeaking) {
                                                            onStopReadAloud()
                                                            speakingIndex = null
                                                        } else {
                                                            onReadAloud(msg.content)
                                                            speakingIndex = idx
                                                        }
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        if (isThisSpeaking) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                                        contentDescription = if (isThisSpeaking) "Stop reading" else "Read aloud",
                                                        tint = if (isThisSpeaking) JarvisCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        runCatching {
                                                            val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                                                type = "text/plain"
                                                                putExtra(android.content.Intent.EXTRA_TEXT, msg.content)
                                                            }
                                                            context.startActivity(android.content.Intent.createChooser(shareIntent, "Share JARVIS response"))
                                                        }
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.Share,
                                                        contentDescription = "Share response",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(14.dp)
                                                    )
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
                                            if (idx == messages.lastIndex && !isStreaming && msg.imageBase64.isNullOrBlank()) {
                                                val followUps = remember(msg.content) {
                                                    when {
                                                        msg.content.contains("```") -> listOf("Explain this code simply", "Optimize this code", "Write tests for it")
                                                        msg.content.length > 350 -> listOf("Summarize in 3 bullets", "Give me examples", "Explain step by step")
                                                        else -> listOf("Tell me more", "Give practical examples", "Compare alternatives")
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    followUps.forEach { q ->
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(999.dp))
                                                                .background(Color.White.copy(alpha = 0.06f))
                                                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                                                .clickable { if (!isStreaming) onSendChat(q) }
                                                                .padding(horizontal = 11.dp, vertical = 5.dp)
                                                        ) {
                                                            Text(
                                                                text = q,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = Color.White.copy(alpha = 0.80f)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (isStreaming || streamingText.isNotEmpty()) {
                                item {
                                    if (streamingText.isEmpty()) {
                                        JarvisThinkingBubble(
                                            status = streamingStatus?.takeIf { it.isNotBlank() } ?: "Thinking..."
                                        )
                                    } else {
                                        LiquidGlassSurface(
                                            cornerRadius = 22.dp,
                                            tintAlpha = 0.42f,
                                            borderAlpha = 0.22f,
                                            accentGlow = JarvisMagenta,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                MarkdownMessage(content = streamingText)
                                                if (!streamingStatus.isNullOrBlank()) {
                                                    JarvisThinkingBubble(status = streamingStatus)
                                                }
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

            // Quick-Action Glass Pills above Composer (exact reference layout)
            if (mode == AppMode.CHAT && messages.isEmpty() && streamingText.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassQuickPill(
                        label = "Painter",
                        icon = Icons.Rounded.Palette,
                        onClick = { input = "Create an image of " }
                    )
                    LiquidGlassQuickPill(
                        label = "Write",
                        icon = Icons.Rounded.Edit,
                        onClick = { input = "Write " }
                    )
                    LiquidGlassQuickPill(
                        label = "Reply",
                        icon = Icons.Rounded.ChatBubbleOutline,
                        onClick = { input = "Draft a polite reply to " }
                    )
                }
            }

            // Floating Stadium Liquid Glass Input Composer (+ | Ask me anything... | Mic / Send)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                LiquidGlassSurface(
                    cornerRadius = 999.dp,
                    tintAlpha = 0.58f,
                    borderAlpha = 0.36f,
                    accentGlow = if (mode == AppMode.AGENT) JarvisMagenta else JarvisCyan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 780.dp)
                        .animateContentSize()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showAttachSheet = true },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Attachments and voice options",
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        TextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = {
                                Text(
                                    if (voiceLoopActive) "Hands-free listening..."
                                    else if (mode == AppMode.CHAT) "Ask me anything..."
                                    else "Tell JARVIS what to do...",
                                    color = Color.White.copy(alpha = 0.64f)
                                )
                            },
                            maxLines = 4,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                cursorColor = JarvisCyan,
                                focusedPlaceholderColor = Color.White.copy(alpha = 0.64f),
                                unfocusedPlaceholderColor = Color.White.copy(alpha = 0.64f),
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (isStreaming) {
                            LiquidGlassCircleButton(
                                icon = Icons.Rounded.Stop,
                                contentDescription = "Stop generating",
                                onClick = onStopStreaming,
                                size = 42.dp,
                                iconSize = 20.dp,
                                accentTint = JarvisCrimson,
                                activeGlow = true
                            )
                        } else if (input.isNotBlank()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(listOf(JarvisCrimson, JarvisMagenta, JarvisBlue))
                                    )
                                    .clickable {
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
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            LiquidGlassCircleButton(
                                icon = if (voiceLoopActive) Icons.Rounded.RecordVoiceOver else Icons.Rounded.Mic,
                                contentDescription = "Voice input",
                                onClick = {
                                    voiceLoopActive = false
                                    launchVoiceInput()
                                },
                                size = 42.dp,
                                iconSize = 20.dp,
                                accentTint = if (voiceLoopActive) JarvisCyan else null,
                                activeGlow = voiceLoopActive
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAttachSheet) {
        val attachSheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            sheetState = attachSheetState,
            containerColor = Color(0xEE0A0B14),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Add to JARVIS",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                LiquidGlassSurface(
                    cornerRadius = 16.dp,
                    tintAlpha = 0.6f,
                    borderAlpha = 0.25f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAttachSheet = false
                            filePicker.launch(arrayOf("text/*", "application/json", "application/pdf"))
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = JarvisCyan)
                        Column {
                            Text("Attach File or PDF", color = Color.White, fontWeight = FontWeight.Medium)
                            Text("Summarize documents or ask questions", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f))
                        }
                    }
                }
                LiquidGlassSurface(
                    cornerRadius = 16.dp,
                    tintAlpha = 0.6f,
                    borderAlpha = 0.25f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAttachSheet = false
                            imagePicker.launch("image/*")
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = JarvisMagenta)
                        Column {
                            Text("Upload Image", color = Color.White, fontWeight = FontWeight.Medium)
                            Text("Analyze or ask JARVIS to edit it", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f))
                        }
                    }
                }
                LiquidGlassSurface(
                    cornerRadius = 16.dp,
                    tintAlpha = 0.6f,
                    borderAlpha = 0.25f,
                    accentGlow = if (voiceLoopActive) JarvisCyan else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAttachSheet = false
                            voiceLoopActive = !voiceLoopActive
                            if (voiceLoopActive) launchVoiceInput()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = if (voiceLoopActive) JarvisCyan else Color.White
                        )
                        Column {
                            Text(
                                if (voiceLoopActive) "Stop Hands-Free Voice" else "Hands-Free Voice Mode",
                                color = Color.White,
                                fontWeight = FontWeight.Medium
                            )
                            Text("Continuous speak & reply conversation", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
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

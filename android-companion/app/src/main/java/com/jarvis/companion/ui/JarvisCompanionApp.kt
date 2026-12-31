package com.jarvis.companion.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.companion.data.AiProvider
import com.jarvis.companion.data.ApiKeyStorage
import com.jarvis.companion.data.AppMode
import com.jarvis.companion.data.ConversationSummary
import com.jarvis.companion.data.DeviceInfo
import com.jarvis.companion.data.JarvisApiClient
import com.jarvis.companion.data.ModelCatalogItem
import com.jarvis.companion.data.PairedCredentials
import com.jarvis.companion.data.SecureStorage
import com.jarvis.companion.network.JarvisWebSocketManager
import com.jarvis.companion.ui.screens.AccountProfile
import com.jarvis.companion.ui.screens.AccountScreen
import com.jarvis.companion.ui.screens.AgentChatEntry
import com.jarvis.companion.ui.screens.AgentDiagnosticsScreen
import com.jarvis.companion.ui.screens.AgentGoalEntry
import com.jarvis.companion.ui.screens.ApiKeyManagerScreen
import com.jarvis.companion.ui.screens.AssistantActivationScreen
import com.jarvis.companion.ui.screens.ChatWorkspaceScreen
import com.jarvis.companion.ui.screens.DashboardScreen
import com.jarvis.companion.ui.screens.DeviceInfoScreen
import com.jarvis.companion.ui.screens.MemoriesScreen
import com.jarvis.companion.ui.screens.PairDeviceScreen
import com.jarvis.companion.ui.screens.ProjectsScreen
import com.jarvis.companion.ui.screens.SettingsScreen
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import com.jarvis.companion.ui.components.GlassIconBadge
import com.jarvis.companion.ui.components.GlassSectionLabel
import com.jarvis.companion.ui.components.JarvisLuminousEmblem
import com.jarvis.companion.ui.components.LiquidGlassBackground
import com.jarvis.companion.ui.components.LiquidGlassCircleButton
import com.jarvis.companion.ui.components.LiquidGlassSurface
import com.jarvis.companion.ui.theme.JarvisAmber
import com.jarvis.companion.ui.theme.JarvisBlue
import com.jarvis.companion.ui.theme.JarvisCompanionTheme
import com.jarvis.companion.ui.theme.JarvisCrimson
import com.jarvis.companion.ui.theme.JarvisCyan
import com.jarvis.companion.ui.theme.JarvisMagenta
import com.jarvis.companion.ui.theme.JarvisRose
import com.jarvis.companion.ui.theme.JarvisViolet
import kotlinx.coroutines.launch

private enum class SubRoute {
    WORKSPACE, PROJECTS, MEMORIES, DEVICES, DEVICE_INFO, DIAGNOSTICS, API_KEYS, ACCOUNT, SETTINGS, ACTIVATION, PAIR
}

@Composable
fun JarvisCompanionApp(initialSharedText: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = remember { SecureStorage(context) }
    val keyStorage = remember { ApiKeyStorage(context) }
    val api = remember { JarvisApiClient() }
    val localConvStore = remember { com.jarvis.companion.data.LocalConversationStore(context) }
    val localProjectStore = remember { com.jarvis.companion.data.LocalProjectStore(context) }
    val localMemoryStore = remember { com.jarvis.companion.data.LocalMemoryStore(context) }
    var projects by remember { mutableStateOf(localProjectStore.listProjects()) }
    var memories by remember { mutableStateOf(localMemoryStore.listMemories()) }

    var credentials by remember { mutableStateOf<PairedCredentials?>(storage.loadCredentials()) }
    var deviceInfo by remember { mutableStateOf<DeviceInfo?>(null) }
    var pairError by remember { mutableStateOf<String?>(null) }
    var isPairing by remember { mutableStateOf(false) }
    var heartbeatSeconds by remember { mutableIntStateOf(storage.getHeartbeatIntervalSeconds()) }
    var autoReconnect by remember { mutableStateOf(storage.isAutoReconnectEnabled()) }

    // Account state
    var accountToken by remember { mutableStateOf(storage.loadAccountToken()) }
    var accountProfile by remember { mutableStateOf<AccountProfile?>(storage.loadAccountProfile()) }
    var accountBusy by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }

    // Workspace state (Gemini / ChatGPT style)
    var subRoute by remember { mutableStateOf(SubRoute.WORKSPACE) }
    var appMode by remember { mutableStateOf(AppMode.CHAT) }
    var tabletSidebarOpen by remember { mutableStateOf(false) }
    val phoneDrawerState = rememberDrawerState(DrawerValue.Closed)

    var models by remember { mutableStateOf<List<ModelCatalogItem>>(emptyList()) }
    var selectedModel by remember { mutableStateOf<ModelCatalogItem?>(null) }
    var conversations by remember { mutableStateOf<List<ConversationSummary>>(localConvStore.listConversations()) }
    var activeConversationId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var renamingConv by remember { mutableStateOf<ConversationSummary?>(null) }
    var renameText by remember { mutableStateOf("") }

    var chatMessages by remember { mutableStateOf<List<AgentChatEntry>>(emptyList()) }
    var streamingText by remember { mutableStateOf("") }
    var streamingStatus by remember { mutableStateOf<String?>(null) }
    var lastAttachedImageBase64 by remember { mutableStateOf<String?>(null) }
    var lastAttachedImageMime by remember { mutableStateOf<String?>(null) }
    var lastGeneratedImagePrompt by remember { mutableStateOf<String?>(null) }
    var lastImageWasGenerated by remember { mutableStateOf(false) }
    var lastAttachedFileName by remember { mutableStateOf<String?>(null) }
    var lastAttachedFileContent by remember { mutableStateOf<String?>(null) }
    var isStreaming by remember { mutableStateOf(false) }
    var streamJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val uiPrefs = remember { com.jarvis.companion.data.UiPreferencesStore(context) }
    var darkTheme by remember { mutableStateOf(uiPrefs.isDarkTheme()) }
    var reduceMotion by remember { mutableStateOf(uiPrefs.isReduceMotion()) }
    var autoSpeak by remember { mutableStateOf(uiPrefs.isAutoSpeak()) }
    val ttsHelper = remember { com.jarvis.companion.voice.VoiceTtsHelper(context) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ttsHelper.shutdown() }
    }
    var agentGoals by remember { mutableStateOf<List<AgentGoalEntry>>(emptyList()) }
    var workspaceError by remember { mutableStateOf<String?>(null) }

    val defaultServerUrl = "https://jarvis-ai-api-atws.onrender.com"
    val activeServerUrl = credentials?.serverUrl ?: defaultServerUrl
    val deviceExecutor = remember { com.jarvis.companion.agent.AndroidDeviceExecutor(context.applicationContext) }

    fun refreshModels() {
        scope.launch {
            api.fetchModels(activeServerUrl).onSuccess { list ->
                val availableOnly = list.filter { it.available }
                models = availableOnly
                if (selectedModel == null || availableOnly.none { it.id == selectedModel?.id && it.provider == selectedModel?.provider }) {
                    val savedId = uiPrefs.getLastModelId()
                    selectedModel = availableOnly.firstOrNull { it.id == savedId }
                        ?: availableOnly.firstOrNull { !it.isSimulated }
                        ?: availableOnly.firstOrNull()
                }
            }
        }
    }

    fun refreshConversations(query: String = searchQuery) {
        val localList = localConvStore.listConversations(query)
        conversations = localList
        val tok = accountToken ?: return
        scope.launch {
            api.listConversations(activeServerUrl, tok, query)
                .onSuccess { remote ->
                    val mergedIds = remote.map { it.id }.toSet()
                    conversations = remote + localList.filter { it.id !in mergedIds }
                }
        }
    }

    fun refreshMessagesAndGoals() {
        scope.launch {
            api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
        }
    }

    val wsManager = remember {
        JarvisWebSocketManager(
            heartbeatIntervalSecondsProvider = { storage.getHeartbeatIntervalSeconds() },
            autoReconnectProvider = { storage.isAutoReconnectEnabled() },
            onAuthExpired = {
                storage.clearCredentials()
                credentials = null
                deviceInfo = null
            },
            onCommand = { cmdId, cmdType, payload ->
                deviceExecutor.execute(cmdId, cmdType, payload)
            }
        )
    }
    val telemetry by wsManager.telemetry.collectAsState()
    val screenRunner = remember {
        com.jarvis.companion.agent.ScreenAgentRunner(context, api, deviceExecutor)
    }
    var pendingAgentConfirm by remember {
        mutableStateOf<Triple<String, String, kotlinx.coroutines.CompletableDeferred<Boolean>>?>(null)
    }

    LaunchedEffect(activeServerUrl, credentials, accountToken) {
        scope.launch { api.pingServer(activeServerUrl) }
        refreshModels()
        refreshMessagesAndGoals()
        refreshConversations("")
        wsManager.disconnect()
    }

    LaunchedEffect(Unit) {
        if (com.jarvis.companion.update.AppUpdateChecker.isAutoCheckEnabled(context)) {
            com.jarvis.companion.update.AppUpdateChecker.checkForUpdates(context)
                .onSuccess { info ->
                    if (info.isUpdateAvailable) {
                        com.jarvis.companion.update.AppUpdateChecker.notifyUpdateAvailable(context, info, onlyIfNew = true)
                    }
                }
        }
    }

    val sidebarContent: @Composable (closeIfPhone: () -> Unit) -> Unit = { closeIfPhone ->
        LiquidGlassSurface(
            cornerRadius = 30.dp,
            tintAlpha = 0.88f,
            borderAlpha = 0.30f,
            accentGlow = JarvisMagenta,
            modifier = Modifier
                .fillMaxHeight()
                .width(304.dp)
                .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Flagship Brand Header + Glowing New Chat Circle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        JarvisLuminousEmblem(size = 34.dp, reduceMotion = reduceMotion)
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "JARVIS",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                listOf(JarvisCrimson, JarvisMagenta, JarvisBlue)
                                            )
                                        )
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        "AI",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                            Text(
                                "Personal Agent",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.50f)
                            )
                        }
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(JarvisCrimson, JarvisMagenta, JarvisBlue)
                                )
                            )
                            .clickable {
                                activeConversationId = null
                                chatMessages = emptyList()
                                lastAttachedImageBase64 = null
                                lastAttachedImageMime = null
                                lastGeneratedImagePrompt = null
                                lastAttachedFileName = null
                                lastAttachedFileContent = null
                                workspaceError = null
                                subRoute = SubRoute.WORKSPACE
                                appMode = AppMode.CHAT
                                closeIfPhone()
                            }
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = "New Chat",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                // 2. Stadium Frosted Glass Search Pill
                LiquidGlassSurface(
                    cornerRadius = 999.dp,
                    tintAlpha = 0.52f,
                    borderAlpha = 0.20f,
                    accentGlow = JarvisCyan,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            refreshConversations(it)
                        },
                        placeholder = {
                            Text(
                                "Search chats...",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.48f)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.62f),
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = JarvisCyan,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // 3. Modern 2x2 Quick-Access Glass Tile Grid
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SidebarQuickTile(
                            icon = Icons.Rounded.FolderOpen,
                            label = "Projects",
                            badge = if (projects.isNotEmpty()) "${projects.size}" else null,
                            tint = JarvisViolet,
                            active = subRoute == SubRoute.PROJECTS,
                            modifier = Modifier.weight(1f)
                        ) {
                            projects = localProjectStore.listProjects()
                            subRoute = SubRoute.PROJECTS
                            closeIfPhone()
                        }
                        SidebarQuickTile(
                            icon = Icons.Rounded.Psychology,
                            label = "Memories",
                            badge = if (memories.isNotEmpty()) "${memories.size}" else null,
                            tint = JarvisCyan,
                            active = subRoute == SubRoute.MEMORIES,
                            modifier = Modifier.weight(1f)
                        ) {
                            memories = localMemoryStore.listMemories()
                            subRoute = SubRoute.MEMORIES
                            closeIfPhone()
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SidebarQuickTile(
                            icon = Icons.Rounded.Key,
                            label = "API Keys",
                            badge = null,
                            tint = JarvisAmber,
                            active = subRoute == SubRoute.API_KEYS,
                            modifier = Modifier.weight(1f)
                        ) {
                            subRoute = SubRoute.API_KEYS
                            closeIfPhone()
                        }
                        SidebarQuickTile(
                            icon = Icons.Rounded.AutoAwesome,
                            label = "Assistant",
                            badge = null,
                            tint = JarvisMagenta,
                            active = subRoute == SubRoute.ACTIVATION,
                            modifier = Modifier.weight(1f)
                        ) {
                            subRoute = SubRoute.ACTIVATION
                            closeIfPhone()
                        }
                    }
                }

                // 4. Recent Chats Section
                GlassSectionLabel(text = "Chats")
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (conversations.isEmpty()) {
                        item {
                            LiquidGlassSurface(
                                cornerRadius = 18.dp,
                                tintAlpha = 0.34f,
                                borderAlpha = 0.14f,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        "No chats yet",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White.copy(alpha = 0.78f)
                                    )
                                    Text(
                                        "Tap + above to start a conversation",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.46f)
                                    )
                                }
                            }
                        }
                    } else {
                        items(conversations, key = { it.id }) { conv ->
                            val isActive = conv.id == activeConversationId && subRoute == SubRoute.WORKSPACE
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isActive) Color.White.copy(alpha = 0.11f)
                                        else Color.Transparent
                                    )
                                    .clickable {
                                        activeConversationId = conv.id
                                        lastAttachedImageBase64 = null
                                        lastAttachedImageMime = null
                                lastGeneratedImagePrompt = null
                                        lastAttachedFileName = null
                                        lastAttachedFileContent = null
                                        if (conv.id.startsWith("local_")) {
                                            chatMessages = localConvStore.getMessages(conv.id)
                                        } else {
                                            chatMessages = emptyList()
                                        }
                                        workspaceError = null
                                        subRoute = SubRoute.WORKSPACE
                                        appMode = AppMode.CHAT
                                        closeIfPhone()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isActive) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(androidx.compose.foundation.shape.CircleShape)
                                            .background(JarvisMagenta)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                } else {
                                    Icon(
                                        Icons.Rounded.ChatBubbleOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = Color.White.copy(alpha = 0.46f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(
                                    text = conv.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isActive) Color.White else Color.White.copy(alpha = 0.80f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        renamingConv = conv
                                        renameText = conv.title
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Edit,
                                        contentDescription = "Rename",
                                        tint = Color.White.copy(alpha = 0.50f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (conv.id.startsWith("local_")) {
                                            localConvStore.deleteConversation(conv.id)
                                            if (activeConversationId == conv.id) {
                                                activeConversationId = null
                                                chatMessages = emptyList()
                                                lastAttachedImageBase64 = null
                                                lastAttachedImageMime = null
                                lastGeneratedImagePrompt = null
                                                lastAttachedFileName = null
                                                lastAttachedFileContent = null
                                            }
                                            refreshConversations()
                                        } else {
                                            val tok = accountToken ?: return@IconButton
                                            scope.launch {
                                                api.deleteConversation(activeServerUrl, tok, conv.id)
                                                    .onSuccess {
                                                        if (activeConversationId == conv.id) {
                                                            activeConversationId = null
                                                            chatMessages = emptyList()
                                                            lastAttachedImageBase64 = null
                                                            lastAttachedImageMime = null
                                lastGeneratedImagePrompt = null
                                                            lastAttachedFileName = null
                                                            lastAttachedFileContent = null
                                                        }
                                                        refreshConversations()
                                                    }
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete",
                                        tint = JarvisRose.copy(alpha = 0.65f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Sleek Bottom Profile, Theme & Settings Dock
                LiquidGlassSurface(
                    cornerRadius = 20.dp,
                    tintAlpha = 0.58f,
                    borderAlpha = 0.24f,
                    accentGlow = JarvisBlue,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    subRoute = SubRoute.ACCOUNT
                                    closeIfPhone()
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassIconBadge(
                                icon = Icons.Rounded.Person,
                                tint = JarvisCyan,
                                size = 34.dp,
                                iconSize = 18.dp
                            )
                            Column {
                                Text(
                                    text = accountProfile?.displayName?.ifBlank { "Account" } ?: "Sign In",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (accountProfile != null) "Connected" else "Profile & sync",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.50f),
                                    maxLines = 1
                                )
                            }
                        }

                        LiquidGlassCircleButton(
                            icon = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = if (darkTheme) "Switch to Light Mode" else "Switch to Dark Mode",
                            onClick = {
                                darkTheme = !darkTheme
                                uiPrefs.setDarkTheme(darkTheme)
                            },
                            size = 36.dp,
                            iconSize = 17.dp
                        )
                        LiquidGlassCircleButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            onClick = {
                                subRoute = SubRoute.SETTINGS
                                closeIfPhone()
                            },
                            size = 36.dp,
                            iconSize = 17.dp,
                            accentTint = if (subRoute == SubRoute.SETTINGS) JarvisMagenta else null,
                            activeGlow = subRoute == SubRoute.SETTINGS
                        )
                    }
                }
            }
        }
    }

    JarvisCompanionTheme(darkTheme = darkTheme) {
        LiquidGlassBackground(darkTheme = darkTheme, reduceMotion = reduceMotion, isLive = isStreaming) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isTablet = maxWidth >= 840.dp

            val mainContent: @Composable () -> Unit = {
                val toggleSidebar: () -> Unit = {
                    if (isTablet) tabletSidebarOpen = !tabletSidebarOpen
                    else scope.launch {
                        if (phoneDrawerState.isClosed) phoneDrawerState.open() else phoneDrawerState.close()
                    }
                }

                when (subRoute) {
                    SubRoute.WORKSPACE -> ChatWorkspaceScreen(
                        mode = appMode,
                        onModeChange = {
                            appMode = it
                            if (it == AppMode.AGENT) refreshMessagesAndGoals()
                        },
                        onToggleSidebar = toggleSidebar,
                        models = models,
                        selectedModel = selectedModel,
                        onSelectModel = {
                            selectedModel = it
                            uiPrefs.setLastModelId(it.id)
                        },
                        messages = chatMessages,
                        streamingText = streamingText,
                        streamingStatus = streamingStatus,
                        isStreaming = isStreaming,
                        goals = agentGoals,
                        errorMessage = workspaceError,
                        userName = accountProfile?.displayName,
                        reduceMotion = reduceMotion,
                        onSendChat = { text ->
                            if (isStreaming || text.isBlank()) return@ChatWorkspaceScreen
                            val cleanText = text.trim()
                            workspaceError = null
                            isStreaming = true
                            streamingText = ""
                            streamingStatus = "Thinking..."
                            streamJob = scope.launch {
                                try {
                                    val modelId = selectedModel?.id
                                    val providerId = selectedModel?.provider
                                    val convId = activeConversationId ?: run {
                                        val created = localConvStore.createConversation(cleanText.take(40), modelId.orEmpty())
                                        activeConversationId = created.id
                                        refreshConversations()
                                        created.id
                                    }
                                    chatMessages = chatMessages + AgentChatEntry(role = "user", content = cleanText)
                                    val learned = localMemoryStore.autoLearnFromUserMessage(cleanText)
                                    if (learned != null) {
                                        memories = localMemoryStore.listMemories()
                                    }
                                    if (convId.startsWith("local_")) {
                                        localConvStore.saveMessages(convId, chatMessages, modelId)
                                        refreshConversations()
                                    }

                                    // Handle image generation & image-to-image editing via /api/media/generate
                                    // Skip the direct shortcut for non-/image prompts that ask to search/look up
                                    // or reference a specific named person/creator so the agent can run web search first
                                    // instead of letting FLUX.2 hallucinate a random stranger's face.
                                    val editPrompt = if (lastAttachedImageBase64 != null || lastGeneratedImagePrompt != null) {
                                        extractImageEditPrompt(cleanText, lastGeneratedImagePrompt)
                                    } else null
                                    val rawImagePrompt = editPrompt ?: extractImagePrompt(cleanText)
                                    val lowerRaw = cleanText.lowercase()
                                    val isExplicitSlashImage = cleanText.trim().startsWith("/image", ignoreCase = true)
                                    val needsAgentLookupRegex = Regex(
                                        "\\b(search|google|gogle|youtube|internet|find|look up|who is|kon hai|kaun hai|bhai|sir|ji|youtuber|influencer|streamer|creator|actor|actress|singer|rapper|cricketer|celebrity|gamer|artist|minister|president|ceo|founder)\\b",
                                        RegexOption.IGNORE_CASE
                                    )
                                    val needsAgentLookup = !isExplicitSlashImage && editPrompt == null && rawImagePrompt != null &&
                                        needsAgentLookupRegex.containsMatchIn(cleanText)
                                    val imagePrompt = if (needsAgentLookup) null else rawImagePrompt
                                    if (imagePrompt != null) {
                                        val isEdit = editPrompt != null && lastAttachedImageBase64 != null
                                        streamingStatus = if (isEdit) "Editing image..." else "Generating image..."
                                        val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                        api.generateImage(
                                            serverUrl = activeServerUrl,
                                            prompt = imagePrompt,
                                            aspectRatio = "1:1",
                                            geminiApiKey = geminiKey,
                                            inputImageBase64 = if (isEdit) lastAttachedImageBase64 else null,
                                            inputImageMime = if (isEdit) (lastAttachedImageMime ?: "image/png") else "image/png"
                                        ).onSuccess { imgRes ->
                                            if (imgRes.ok && !imgRes.imageBase64.isNullOrBlank()) {
                                                lastAttachedImageBase64 = imgRes.imageBase64
                                                lastAttachedImageMime = imgRes.mimeType ?: "image/png"
                                                lastGeneratedImagePrompt = imagePrompt
                                                lastImageWasGenerated = true
                                            }
                                            val entry = AgentChatEntry(
                                                role = "assistant",
                                                content = imgRes.message,
                                                mode = if (imgRes.ok) (imgRes.model ?: "image") else "info",
                                                imageBase64 = imgRes.imageBase64,
                                                imageMimeType = imgRes.mimeType
                                            )
                                            chatMessages = chatMessages + entry
                                            if (convId.startsWith("local_")) {
                                                // Persist caption only so SharedPreferences never overflows with raw image bytes
                                                val safeForPrefs = chatMessages.map {
                                                    if (it.imageBase64 != null) it.copy(imageBase64 = null, imageMimeType = null) else it
                                                }
                                                localConvStore.saveMessages(convId, safeForPrefs, modelId)
                                                refreshConversations()
                                            }
                                        }.onFailure { err ->
                                            if (err !is kotlinx.coroutines.CancellationException) {
                                                chatMessages = chatMessages + AgentChatEntry(
                                                    role = "assistant",
                                                    content = err.message ?: "Image generation failed.",
                                                    mode = "info"
                                                )
                                            }
                                        }
                                        return@launch
                                    }

                                    // Execute straightforward app/system actions directly on this device (no pairing needed!)
                                    val localRes = deviceExecutor.tryHandleLocalUserAction(cleanText)
                                    if (localRes != null) {
                                        val ok = localRes.optBoolean("ok", false)
                                        val msg = if (ok) {
                                            localRes.optString("message", "Done.")
                                        } else {
                                            localRes.optString("error").ifBlank { localRes.optString("message", "Could not complete that action.") }
                                        }
                                        chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = msg, mode = "device")
                                        if (convId.startsWith("local_")) {
                                            localConvStore.saveMessages(convId, chatMessages, modelId)
                                            refreshConversations()
                                        }
                                        return@launch
                                    }

                                    val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                    val lastMsgMode = chatMessages.dropLast(1).lastOrNull()?.mode
                                    val lowerClean = cleanText.lowercase()
                                    val wantsNewGenOrWeb = listOf(
                                        "create image", "generate image", "make image", "create an image",
                                        "generate an image", "draw ", "paint ", "banao", "bna ",
                                        "search", "youtube", "internet", "google", "gogle"
                                    ).any { lowerClean.contains(it) }
                                    val hasRecentImage = !lastImageWasGenerated && !wantsNewGenOrWeb && lastAttachedImageBase64 != null && (
                                        lastMsgMode == "vision" || isImageFollowUpQuestion(cleanText)
                                    )
                                    if (hasRecentImage) {
                                        streamingStatus = "Inspecting image..."
                                        val imgRes = api.analyzeImage(
                                            activeServerUrl,
                                            lastAttachedImageBase64!!,
                                            lastAttachedImageMime ?: "image/png",
                                            cleanText,
                                            geminiKey
                                        )
                                        imgRes.onSuccess { msg ->
                                            chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = msg, mode = "vision")
                                            if (autoSpeak && msg.isNotBlank()) ttsHelper.speak(msg)
                                            if (convId.startsWith("local_")) {
                                                localConvStore.saveMessages(convId, chatMessages, modelId)
                                                refreshConversations()
                                            }
                                        }.onFailure { err ->
                                            if (err !is kotlinx.coroutines.CancellationException) {
                                                workspaceError = err.message ?: "Failed to analyze image."
                                            }
                                        }
                                        return@launch
                                    }

                                    val mergedContext = buildMergedContext(chatMessages.dropLast(1), localMemoryStore)

                                    var resolvedMode = providerId ?: "demo"
                                    val localExecNotes = mutableListOf<String>()
                                    var pendingApprovalId: String? = null
                                    var pendingApprovalSummary: String? = null
                                    var pendingApprovalRisk: String? = null
                                    var pendingSources: List<com.jarvis.companion.ui.screens.SourceChip> = emptyList()
                                    var triggeredImageAction: Triple<String, Boolean, String>? = null
                                    api.streamChat(
                                        serverUrl = activeServerUrl,
                                        message = cleanText,
                                        geminiApiKey = geminiKey,
                                        provider = providerId,
                                        model = modelId,
                                        fileName = lastAttachedFileName,
                                        fileContent = lastAttachedFileContent,
                                        memoryContext = mergedContext,
                                        onStatus = { st -> streamingStatus = st },
                                        onDelta = { delta -> streamingText += delta },
                                        onModeResolved = { m -> resolvedMode = m },
                                        onDeviceAction = { cmdId, actType, actPayload ->
                                            val execRes = deviceExecutor.execute(cmdId, actType, actPayload)
                                            val ok = execRes.optBoolean("ok", false)
                                            val msg = if (ok) {
                                                execRes.optString("message", "Done on this device.")
                                            } else {
                                                execRes.optString("error").ifBlank { execRes.optString("message", "Could not run on this device.") }
                                            }
                                            if (msg.isNotBlank()) localExecNotes.add(msg)
                                        },
                                        onPendingApproval = { aId, summary, risk ->
                                            pendingApprovalId = aId
                                            pendingApprovalSummary = summary
                                            pendingApprovalRisk = risk
                                        },
                                        onImageAction = { prompt, editLast, ratio ->
                                            triggeredImageAction = Triple(prompt, editLast, ratio)
                                        },
                                        onSources = { chips ->
                                            pendingSources = chips
                                        }
                                    ).onSuccess { reply ->
                                        val imgAct = triggeredImageAction
                                        if (imgAct != null) {
                                            val (imgPrompt, editLast, imgRatio) = imgAct
                                            val useEdit = editLast && lastAttachedImageBase64 != null
                                            streamingStatus = if (useEdit) "Editing image..." else "Generating image..."
                                            api.generateImage(
                                                serverUrl = activeServerUrl,
                                                prompt = imgPrompt,
                                                aspectRatio = imgRatio,
                                                geminiApiKey = geminiKey,
                                                inputImageBase64 = if (useEdit) lastAttachedImageBase64 else null,
                                                inputImageMime = if (useEdit) (lastAttachedImageMime ?: "image/png") else "image/png"
                                            ).onSuccess { imgRes ->
                                                if (imgRes.ok && !imgRes.imageBase64.isNullOrBlank()) {
                                                    lastAttachedImageBase64 = imgRes.imageBase64
                                                    lastAttachedImageMime = imgRes.mimeType ?: "image/png"
                                                    lastGeneratedImagePrompt = imgPrompt
                                                    lastImageWasGenerated = true
                                                }
                                                chatMessages = chatMessages + AgentChatEntry(
                                                    role = "assistant",
                                                    content = imgRes.message,
                                                    mode = if (imgRes.ok) (imgRes.model ?: "image") else "info",
                                                    imageBase64 = imgRes.imageBase64,
                                                    imageMimeType = imgRes.mimeType
                                                )
                                                if (convId.startsWith("local_")) {
                                                    val safeForPrefs = chatMessages.map {
                                                        if (it.imageBase64 != null) it.copy(imageBase64 = null, imageMimeType = null) else it
                                                    }
                                                    localConvStore.saveMessages(convId, safeForPrefs, modelId)
                                                    refreshConversations()
                                                }
                                            }.onFailure { err ->
                                                if (err !is kotlinx.coroutines.CancellationException) {
                                                    chatMessages = chatMessages + AgentChatEntry(
                                                        role = "assistant",
                                                        content = err.message ?: "Image generation failed.",
                                                        mode = "info"
                                                    )
                                                }
                                            }
                                            return@onSuccess
                                        }
                                        val finalReply = if (localExecNotes.isNotEmpty()) {
                                            localExecNotes.joinToString("\n")
                                        } else {
                                            reply
                                        }
                                        chatMessages = chatMessages + AgentChatEntry(
                                            role = "assistant",
                                            content = finalReply,
                                            mode = resolvedMode,
                                            pendingApprovalId = pendingApprovalId,
                                            pendingApprovalSummary = pendingApprovalSummary,
                                            pendingApprovalRisk = pendingApprovalRisk,
                                            sources = pendingSources
                                        )
                                        if (autoSpeak && finalReply.isNotBlank()) {
                                            ttsHelper.speak(finalReply)
                                        }
                                        if (convId.startsWith("local_")) {
                                            localConvStore.saveMessages(convId, chatMessages, modelId)
                                            refreshConversations()
                                        }
                                    }.onFailure { err ->
                                        if (err !is kotlinx.coroutines.CancellationException) {
                                            workspaceError = err.message ?: "Failed to get response."
                                        }
                                    }
                                } finally {
                                    streamingText = ""
                                    streamingStatus = null
                                    isStreaming = false
                                    streamJob = null
                                }
                            }
                        },
                        onStopStreaming = {
                            ttsHelper.stop()
                            com.jarvis.companion.agent.JarvisAccessibilityService.emergencyStop()
                            pendingAgentConfirm?.third?.complete(false)
                            pendingAgentConfirm = null
                            streamJob?.cancel()
                            streamJob = null
                            streamingText = ""
                            streamingStatus = null
                            isStreaming = false
                        },
                        onReadAloud = { text ->
                            val clean = text.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "").take(2500)
                            if (clean.isNotBlank()) ttsHelper.speak(clean)
                        },
                        onStopReadAloud = {
                            ttsHelper.stop()
                        },
                        initialSharedText = initialSharedText,
                        onDecideApproval = { approvalId, approve, isHighRisk ->
                            scope.launch {
                                api.decideApproval(
                                    serverUrl = activeServerUrl,
                                    approvalId = approvalId,
                                    approve = approve,
                                    confirmHighRisk = isHighRisk
                                ).onSuccess {
                                    val status = if (approve) "approved" else "rejected"
                                    chatMessages = chatMessages.map { entry ->
                                        if (entry.pendingApprovalId == approvalId) entry.copy(approvalDecision = status)
                                        else entry
                                    }
                                    val convId = activeConversationId
                                    if (convId != null && convId.startsWith("local_")) {
                                        val safeForPrefs = chatMessages.map {
                                            if (it.imageBase64 != null) it.copy(imageBase64 = null, imageMimeType = null) else it
                                        }
                                        localConvStore.saveMessages(convId, safeForPrefs, selectedModel?.id)
                                    }
                                }.onFailure { err ->
                                    workspaceError = err.message ?: "Could not process approval."
                                }
                            }
                        },
                        onRegenerateLast = {
                            if (isStreaming) return@ChatWorkspaceScreen
                            val lastUserIdx = chatMessages.indexOfLast { it.role == "user" }
                            if (lastUserIdx >= 0) {
                                val prompt = chatMessages[lastUserIdx].content
                                chatMessages = chatMessages.take(lastUserIdx)
                                streamJob = scope.launch {
                                    try {
                                        workspaceError = null
                                        isStreaming = true
                                        streamingText = ""
                                        streamingStatus = "Regenerating..."
                                        val modelId = selectedModel?.id
                                        val providerId = selectedModel?.provider
                                        val convId = activeConversationId
                                        chatMessages = chatMessages + AgentChatEntry(role = "user", content = prompt)
                                        val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                        if (prompt.startsWith("[Image attached:") && lastAttachedImageBase64 != null) {
                                            streamingStatus = "Re-analyzing image..."
                                            api.analyzeImage(
                                                activeServerUrl,
                                                lastAttachedImageBase64!!,
                                                lastAttachedImageMime ?: "image/png",
                                                "Describe this image clearly and concisely.",
                                                geminiKey
                                            ).onSuccess { msg ->
                                                chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = msg, mode = "vision")
                                                if (autoSpeak && msg.isNotBlank()) ttsHelper.speak(msg)
                                                if (convId != null && convId.startsWith("local_")) {
                                                    localConvStore.saveMessages(convId, chatMessages, modelId)
                                                    refreshConversations()
                                                }
                                            }.onFailure { err ->
                                                if (err !is kotlinx.coroutines.CancellationException) {
                                                    workspaceError = err.message ?: "Failed to regenerate image analysis."
                                                }
                                            }
                                            return@launch
                                        }
                                        val isImgFollowUp = lastAttachedImageBase64 != null && isImageFollowUpQuestion(prompt)
                                        if (isImgFollowUp) {
                                            streamingStatus = "Re-inspecting image..."
                                            api.analyzeImage(
                                                activeServerUrl,
                                                lastAttachedImageBase64!!,
                                                lastAttachedImageMime ?: "image/png",
                                                prompt,
                                                geminiKey
                                            ).onSuccess { msg ->
                                                chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = msg, mode = "vision")
                                                if (autoSpeak && msg.isNotBlank()) ttsHelper.speak(msg)
                                                if (convId != null && convId.startsWith("local_")) {
                                                    localConvStore.saveMessages(convId, chatMessages, modelId)
                                                    refreshConversations()
                                                }
                                            }.onFailure { err ->
                                                if (err !is kotlinx.coroutines.CancellationException) {
                                                    workspaceError = err.message ?: "Failed to regenerate."
                                                }
                                            }
                                            return@launch
                                        }
                                        val mergedContext = buildMergedContext(chatMessages.dropLast(1), localMemoryStore)
                                        var resolvedMode = providerId ?: "demo"
                                        val localExecNotes = mutableListOf<String>()
                                        api.streamChat(
                                            serverUrl = activeServerUrl,
                                            message = prompt,
                                            geminiApiKey = geminiKey,
                                            provider = providerId,
                                            model = modelId,
                                            fileName = lastAttachedFileName,
                                            fileContent = lastAttachedFileContent,
                                            memoryContext = mergedContext,
                                            onStatus = { st -> streamingStatus = st },
                                            onDelta = { delta -> streamingText += delta },
                                            onModeResolved = { m -> resolvedMode = m },
                                            onDeviceAction = { cmdId, actType, actPayload ->
                                                val execRes = deviceExecutor.execute(cmdId, actType, actPayload)
                                                val ok = execRes.optBoolean("ok", false)
                                                val msg = if (ok) {
                                                    execRes.optString("message", "Done on this device.")
                                                } else {
                                                    execRes.optString("error").ifBlank { execRes.optString("message", "Could not run on this device.") }
                                                }
                                                if (msg.isNotBlank()) localExecNotes.add(msg)
                                            }
                                        ).onSuccess { reply ->
                                            val finalReply = if (localExecNotes.isNotEmpty()) localExecNotes.joinToString("\n") else reply
                                            chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = finalReply, mode = resolvedMode)
                                            if (autoSpeak && finalReply.isNotBlank()) ttsHelper.speak(finalReply)
                                            if (convId != null && convId.startsWith("local_")) {
                                                localConvStore.saveMessages(convId, chatMessages, modelId)
                                                refreshConversations()
                                            }
                                        }.onFailure { err ->
                                            if (err !is kotlinx.coroutines.CancellationException) {
                                                workspaceError = err.message ?: "Failed to regenerate."
                                            }
                                        }
                                    } finally {
                                        streamingText = ""
                                        streamingStatus = null
                                        isStreaming = false
                                        streamJob = null
                                    }
                                }
                            }
                        },
                        onCreateGoal = { goal ->
                            scope.launch {
                                workspaceError = null
                                val localRes = deviceExecutor.tryHandleLocalUserAction(goal)
                                if (localRes != null) {
                                    val ok = localRes.optBoolean("ok", false)
                                    val summary = if (ok) {
                                        localRes.optString("message", "Completed on this device.")
                                    } else {
                                        localRes.optString("error").ifBlank { localRes.optString("message", "Could not run on this device.") }
                                    }
                                    agentGoals = listOf(
                                        AgentGoalEntry(
                                            id = localRes.optString("command_id", "local_${System.currentTimeMillis()}"),
                                            goal = goal,
                                            status = if (ok) "completed" else "failed",
                                            summary = summary
                                        )
                                    ) + agentGoals
                                    return@launch
                                }
                                isStreaming = true
                                streamingStatus = "Starting screen agent..."
                                val loopId = "loop_${System.currentTimeMillis()}"
                                agentGoals = listOf(
                                    AgentGoalEntry(
                                        id = loopId,
                                        goal = goal,
                                        status = "running",
                                        summary = "Observing screen..."
                                    )
                                ) + agentGoals
                                streamJob = scope.launch {
                                    try {
                                        val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                        val loopRes = screenRunner.runGoal(
                                            serverUrl = activeServerUrl,
                                            goal = goal,
                                            maxSteps = 8,
                                            memoryContext = localMemoryStore.buildContextSnippet(),
                                            apiKeyOverride = geminiKey,
                                            provider = selectedModel?.provider,
                                            model = selectedModel?.id,
                                            onStep = { update ->
                                                streamingStatus = "Step ${update.stepNumber} · ${update.phase}: ${update.detail}"
                                                agentGoals = agentGoals.map { entry ->
                                                    if (entry.id == loopId) {
                                                        entry.copy(
                                                            status = when (update.phase.lowercase()) {
                                                                "done" -> "completed"
                                                                "failed", "stopped" -> "failed"
                                                                else -> "running"
                                                            },
                                                            summary = "${update.phase}: ${update.detail}"
                                                        )
                                                    } else entry
                                                }
                                            },
                                            requestConfirm = { prompt, reason ->
                                                val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
                                                pendingAgentConfirm = Triple(prompt, reason, deferred)
                                                try {
                                                    deferred.await()
                                                } finally {
                                                    pendingAgentConfirm = null
                                                }
                                            }
                                        )
                                        agentGoals = agentGoals.map { entry ->
                                            if (entry.id == loopId) {
                                                entry.copy(
                                                    status = if (loopRes.completed) "completed" else "failed",
                                                    summary = loopRes.summary
                                                )
                                            } else entry
                                        }
                                    } finally {
                                        pendingAgentConfirm?.third?.complete(false)
                                        pendingAgentConfirm = null
                                        streamingStatus = null
                                        isStreaming = false
                                        streamJob = null
                                    }
                                }
                            }
                        },
                        onStepGoal = { goalId ->
                            if (goalId.startsWith("local_") || goalId.startsWith("loop_")) {
                                workspaceError = "Local device actions run automatically — tap Replan & Retry if you want to run it again."
                                return@ChatWorkspaceScreen
                            }
                            scope.launch {
                                workspaceError = null
                                isStreaming = true
                                try {
                                    api.stepGoal(activeServerUrl, goalId).onFailure { workspaceError = it.message }
                                    api.fetchGoals(activeServerUrl).onSuccess { remote ->
                                        val locals = agentGoals.filter { it.id.startsWith("local_") || it.id.startsWith("loop_") }
                                        agentGoals = locals + remote
                                    }
                                } finally {
                                    isStreaming = false
                                }
                            }
                        },
                        onStopGoal = { goalId ->
                            if (goalId.startsWith("local_") || goalId.startsWith("loop_")) {
                                com.jarvis.companion.agent.JarvisAccessibilityService.emergencyStop()
                                pendingAgentConfirm?.third?.complete(false)
                                pendingAgentConfirm = null
                                streamJob?.cancel()
                                streamJob = null
                                isStreaming = false
                                streamingStatus = null
                                agentGoals = agentGoals.map {
                                    if (it.id == goalId) it.copy(status = "cancelled", summary = "Stopped by user.") else it
                                }
                                return@ChatWorkspaceScreen
                            }
                            scope.launch {
                                api.stopGoal(activeServerUrl, goalId).onFailure { workspaceError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { remote ->
                                    val locals = agentGoals.filter { it.id.startsWith("local_") || it.id.startsWith("loop_") }
                                    agentGoals = locals + remote
                                }
                            }
                        },
                        onReplanGoal = { goalId ->
                            if (goalId.startsWith("local_") || goalId.startsWith("loop_")) {
                                val targetGoal = agentGoals.firstOrNull { it.id == goalId }?.goal.orEmpty()
                                if (targetGoal.isBlank() || isStreaming) return@ChatWorkspaceScreen
                                workspaceError = null
                                val localRes = deviceExecutor.tryHandleLocalUserAction(targetGoal)
                                if (localRes != null) {
                                    val ok = localRes.optBoolean("ok", false)
                                    val summary = if (ok) {
                                        localRes.optString("message", "Completed on this device.")
                                    } else {
                                        localRes.optString("error").ifBlank { localRes.optString("message", "Could not run on this device.") }
                                    }
                                    agentGoals = agentGoals.map {
                                        if (it.id == goalId) it.copy(status = if (ok) "completed" else "failed", summary = summary) else it
                                    }
                                    return@ChatWorkspaceScreen
                                }
                                isStreaming = true
                                streamingStatus = "Retrying task..."
                                agentGoals = agentGoals.map {
                                    if (it.id == goalId) it.copy(status = "running", summary = "Observing screen...") else it
                                }
                                streamJob = scope.launch {
                                    try {
                                        val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                        val loopRes = screenRunner.runGoal(
                                            serverUrl = activeServerUrl,
                                            goal = targetGoal,
                                            maxSteps = 8,
                                            memoryContext = localMemoryStore.buildContextSnippet(),
                                            apiKeyOverride = geminiKey,
                                            provider = selectedModel?.provider,
                                            model = selectedModel?.id,
                                            onStep = { update ->
                                                streamingStatus = "Step ${update.stepNumber} · ${update.phase}: ${update.detail}"
                                                agentGoals = agentGoals.map { entry ->
                                                    if (entry.id == goalId) {
                                                        entry.copy(
                                                            status = when (update.phase.lowercase()) {
                                                                "done" -> "completed"
                                                                "failed", "stopped" -> "failed"
                                                                else -> "running"
                                                            },
                                                            summary = "${update.phase}: ${update.detail}"
                                                        )
                                                    } else entry
                                                }
                                            },
                                            requestConfirm = { prompt, reason ->
                                                val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
                                                pendingAgentConfirm = Triple(prompt, reason, deferred)
                                                try {
                                                    deferred.await()
                                                } finally {
                                                    pendingAgentConfirm = null
                                                }
                                            }
                                        )
                                        agentGoals = agentGoals.map { entry ->
                                            if (entry.id == goalId) {
                                                entry.copy(status = if (loopRes.completed) "completed" else "failed", summary = loopRes.summary)
                                            } else entry
                                        }
                                    } finally {
                                        pendingAgentConfirm?.third?.complete(false)
                                        pendingAgentConfirm = null
                                        streamingStatus = null
                                        isStreaming = false
                                        streamJob = null
                                    }
                                }
                                return@ChatWorkspaceScreen
                            }
                            scope.launch {
                                isStreaming = true
                                try {
                                    api.replanGoal(activeServerUrl, goalId).onFailure { workspaceError = it.message }
                                    api.fetchGoals(activeServerUrl).onSuccess { remote ->
                                        val locals = agentGoals.filter { it.id.startsWith("local_") || it.id.startsWith("loop_") }
                                        agentGoals = locals + remote
                                    }
                                } finally {
                                    isStreaming = false
                                }
                            }
                        },
                        onAttachFileContent = { fileName, content ->
                            if (isStreaming) return@ChatWorkspaceScreen
                            isStreaming = true
                            streamingText = ""
                            streamingStatus = "Analyzing $fileName..."
                            streamJob = scope.launch {
                                try {
                                    workspaceError = null
                                    val modelId = selectedModel?.id
                                    val providerId = selectedModel?.provider
                                    val convId = activeConversationId ?: run {
                                        val created = localConvStore.createConversation("File: $fileName".take(40), modelId.orEmpty())
                                        activeConversationId = created.id
                                        refreshConversations()
                                        created.id
                                    }
                                    chatMessages = chatMessages + AgentChatEntry(role = "user", content = "Analyze attached file: $fileName")
                                    if (convId.startsWith("local_")) {
                                        localConvStore.saveMessages(convId, chatMessages, modelId)
                                    }
                                    val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                    var resolvedMode = providerId ?: "demo"
                                    val localExecNotes = mutableListOf<String>()
                                    api.streamChat(
                                        serverUrl = activeServerUrl,
                                        message = "Analyze and summarize the attached file $fileName.",
                                        geminiApiKey = geminiKey,
                                        provider = providerId,
                                        model = modelId,
                                        fileName = fileName,
                                        fileContent = content,
                                        memoryContext = buildMergedContext(chatMessages.dropLast(1), localMemoryStore),
                                        onStatus = { streamingStatus = it },
                                        onDelta = { streamingText += it },
                                        onModeResolved = { m -> resolvedMode = m },
                                        onDeviceAction = { cmdId, actType, actPayload ->
                                            val execRes = deviceExecutor.execute(cmdId, actType, actPayload)
                                            val ok = execRes.optBoolean("ok", false)
                                            val msg = if (ok) execRes.optString("message") else execRes.optString("error").ifBlank { execRes.optString("message") }
                                            if (msg.isNotBlank()) localExecNotes.add(msg)
                                        }
                                    ).onSuccess { reply ->
                                        val finalReply = if (localExecNotes.isNotEmpty()) localExecNotes.joinToString("\n") else reply
                                        chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = finalReply, mode = resolvedMode)
                                        if (autoSpeak && finalReply.isNotBlank()) ttsHelper.speak(finalReply)
                                        if (convId.startsWith("local_")) {
                                            localConvStore.saveMessages(convId, chatMessages, modelId)
                                            refreshConversations()
                                        }
                                    }.onFailure { err ->
                                        if (err !is kotlinx.coroutines.CancellationException) {
                                            workspaceError = err.message ?: "Failed to analyze file."
                                        }
                                    }
                                } finally {
                                    streamingText = ""
                                    streamingStatus = null
                                    isStreaming = false
                                    streamJob = null
                                }
                            }
                        },
                        onAttachBinaryFile = { fileName, bytes, mimeType ->
                            if (isStreaming) return@ChatWorkspaceScreen
                            isStreaming = true
                            streamingText = ""
                            streamingStatus = "Extracting text from $fileName..."
                            streamJob = scope.launch {
                                try {
                                    workspaceError = null
                                    val modelId = selectedModel?.id
                                    val providerId = selectedModel?.provider ?: "gemini"
                                    val convId = activeConversationId ?: run {
                                        val created = localConvStore.createConversation("PDF: $fileName", modelId.orEmpty())
                                        activeConversationId = created.id
                                        refreshConversations()
                                        created.id
                                    }
                                    chatMessages = chatMessages + AgentChatEntry(role = "user", content = "[PDF attached: $fileName]")
                                    if (convId.startsWith("local_")) {
                                        localConvStore.saveMessages(convId, chatMessages, modelId)
                                    }
                                    val extractResult = api.analyzeFile(activeServerUrl, fileName, bytes, mimeType)
                                    val extracted = extractResult.getOrElse { err ->
                                        if (err !is kotlinx.coroutines.CancellationException) {
                                            workspaceError = err.message ?: "Failed to read PDF."
                                        }
                                        return@launch
                                    }
                                    val pdfText = extracted.first.trim()
                                    val pageCount = extracted.second
                                    if (pdfText.isBlank()) {
                                        chatMessages = chatMessages + AgentChatEntry(
                                            role = "assistant",
                                            content = "I opened **$fileName**, but no selectable text was found (it may be a scanned image PDF).",
                                            mode = "info"
                                        )
                                        if (convId.startsWith("local_")) {
                                            localConvStore.saveMessages(convId, chatMessages, modelId)
                                            refreshConversations()
                                        }
                                        return@launch
                                    }
                                    val pageNote = if (pageCount != null && pageCount > 0) " ($pageCount pages)" else ""
                                    lastAttachedFileName = fileName
                                    lastAttachedFileContent = pdfText.take(16000)
                                    streamingStatus = "Summarizing $fileName$pageNote..."
                                    var resolvedMode = "chat"
                                    val localExecNotes = mutableListOf<String>()
                                    val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                    api.streamChat(
                                        serverUrl = activeServerUrl,
                                        message = "Summarize this PDF document$pageNote clearly and highlight key takeaways.",
                                        geminiApiKey = geminiKey,
                                        provider = providerId,
                                        model = modelId,
                                        fileName = fileName,
                                        fileContent = pdfText.take(16000),
                                        memoryContext = buildMergedContext(chatMessages.dropLast(1), localMemoryStore),
                                        onStatus = { streamingStatus = it },
                                        onDelta = { streamingText += it },
                                        onModeResolved = { m -> resolvedMode = m },
                                        onDeviceAction = { cmdId, actType, actPayload ->
                                            val execRes = deviceExecutor.execute(cmdId, actType, actPayload)
                                            val ok = execRes.optBoolean("ok", false)
                                            val msg = if (ok) execRes.optString("message") else execRes.optString("error").ifBlank { execRes.optString("message") }
                                            if (msg.isNotBlank()) localExecNotes.add(msg)
                                        }
                                    ).onSuccess { reply ->
                                        val finalReply = if (localExecNotes.isNotEmpty()) localExecNotes.joinToString("\n") else reply
                                        chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = finalReply, mode = resolvedMode)
                                        if (autoSpeak && finalReply.isNotBlank()) ttsHelper.speak(finalReply)
                                        if (convId.startsWith("local_")) {
                                            localConvStore.saveMessages(convId, chatMessages, modelId)
                                            refreshConversations()
                                        }
                                    }.onFailure { err ->
                                        if (err !is kotlinx.coroutines.CancellationException) {
                                            workspaceError = err.message ?: "Failed to summarize PDF."
                                        }
                                    }
                                } finally {
                                    streamingText = ""
                                    streamingStatus = null
                                    isStreaming = false
                                    streamJob = null
                                }
                            }
                        },
                        onAttachImageBase64 = { b64, mime ->
                            if (isStreaming) return@ChatWorkspaceScreen
                            lastAttachedImageBase64 = b64
                            lastImageWasGenerated = false
                            lastAttachedImageMime = mime
                            isStreaming = true
                            streamingStatus = "Analyzing image..."
                            streamJob = scope.launch {
                                try {
                                    workspaceError = null
                                    val modelId = selectedModel?.id
                                    val convId = activeConversationId ?: run {
                                        val created = localConvStore.createConversation("Image Analysis", modelId.orEmpty())
                                        activeConversationId = created.id
                                        refreshConversations()
                                        created.id
                                    }
                                    chatMessages = chatMessages + AgentChatEntry(role = "user", content = "[Image attached: $mime]")
                                    if (convId.startsWith("local_")) {
                                        localConvStore.saveMessages(convId, chatMessages, modelId)
                                    }
                                    val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                    api.analyzeImage(activeServerUrl, b64, mime, "Describe this image clearly and concisely.", geminiKey)
                                        .onSuccess { msg ->
                                            chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = msg, mode = "vision")
                                            if (autoSpeak && msg.isNotBlank()) ttsHelper.speak(msg)
                                            if (convId.startsWith("local_")) {
                                                localConvStore.saveMessages(convId, chatMessages, modelId)
                                                refreshConversations()
                                            }
                                        }
                                        .onFailure { err ->
                                            if (err !is kotlinx.coroutines.CancellationException) {
                                                workspaceError = err.message ?: "Failed to analyze image."
                                            }
                                        }
                                } finally {
                                    streamingStatus = null
                                    isStreaming = false
                                    streamJob = null
                                }
                            }
                        },
                        screenUseArmed = com.jarvis.companion.agent.JarvisAccessibilityService.isArmed(),
                        onStopScreenUse = {
                            com.jarvis.companion.agent.JarvisAccessibilityService.emergencyStop()
                        },
                        onOpenAttachmentNotice = { workspaceError = it }
                    )

                    SubRoute.PROJECTS -> SubPageScaffold("Projects", { subRoute = SubRoute.WORKSPACE }) {
                        ProjectsScreen(
                            projects = projects,
                            onCreateProject = { name, desc ->
                                localProjectStore.createProject(name, desc)
                                projects = localProjectStore.listProjects()
                            },
                            onDeleteProject = { projId ->
                                localProjectStore.deleteProject(projId)
                                projects = localProjectStore.listProjects()
                            },
                            onStartProjectChat = { proj ->
                                val created = localConvStore.createConversation(
                                    title = "Project: ${proj.name}",
                                    modelId = selectedModel?.id.orEmpty()
                                )
                                if (proj.description.isNotBlank()) {
                                    val seed = listOf(
                                        AgentChatEntry(
                                            role = "assistant",
                                            content = "Started project **${proj.name}**.\n\nNotes: ${proj.description}",
                                            mode = "project"
                                        )
                                    )
                                    localConvStore.saveMessages(created.id, seed, selectedModel?.id)
                                    chatMessages = seed
                                } else {
                                    chatMessages = emptyList()
                                }
                                activeConversationId = created.id
                                refreshConversations()
                                workspaceError = null
                                appMode = AppMode.CHAT
                                subRoute = SubRoute.WORKSPACE
                            }
                        )
                    }

                    SubRoute.MEMORIES -> SubPageScaffold("Memories", { subRoute = SubRoute.WORKSPACE }) {
                        MemoriesScreen(
                            memories = memories,
                            onAdd = { content, category ->
                                localMemoryStore.addMemory(content, category)
                                memories = localMemoryStore.listMemories()
                            },
                            onUpdate = { id, content, category ->
                                localMemoryStore.updateMemory(id, content, category)
                                memories = localMemoryStore.listMemories()
                            },
                            onDelete = { id ->
                                localMemoryStore.deleteMemory(id)
                                memories = localMemoryStore.listMemories()
                            }
                        )
                    }

                    SubRoute.DEVICES -> SubPageScaffold("Device Manager", { subRoute = SubRoute.WORKSPACE }) {
                        val effectiveCreds = credentials ?: PairedCredentials(
                            serverUrl = activeServerUrl,
                            wsUrl = activeServerUrl.replaceFirst("https://", "wss://") + "/ws/device",
                            deviceId = accountProfile?.id ?: "account-session",
                            deviceToken = "",
                            deviceName = accountProfile?.displayName?.ifBlank { "realme Pad 2" } ?: "realme Pad 2",
                            tokenExpiresAt = ""
                        )
                        DashboardScreen(
                            credentials = effectiveCreds,
                            telemetry = telemetry,
                            onReconnect = { credentials?.let { wsManager.connect(it) } },
                            onSendHeartbeat = { wsManager.sendHeartbeatNow() },
                            onRefreshDevice = {
                                val c = credentials ?: return@DashboardScreen
                                scope.launch { api.fetchMyDevice(c).onSuccess { deviceInfo = it } }
                            }
                        )
                    }

                    SubRoute.DEVICE_INFO -> SubPageScaffold("Device Info", { subRoute = SubRoute.DEVICES }) {
                        credentials?.let { DeviceInfoScreen(it, deviceInfo) }
                    }

                    SubRoute.DIAGNOSTICS -> SubPageScaffold("Agent Diagnostics", { subRoute = SubRoute.WORKSPACE }) {
                        AgentDiagnosticsScreen(
                            telemetry = telemetry,
                            onTestLaunch = { type, pkg, appName ->
                                val cmdId = "diag_${System.currentTimeMillis()}"
                                val payload = org.json.JSONObject()
                                    .put("package_name", pkg)
                                    .put("package", pkg)
                                    .put("app_name", appName)
                                    .put("page", "main")
                                deviceExecutor.execute(cmdId, type, payload)
                            }
                        )
                    }

                    SubRoute.API_KEYS -> SubPageScaffold("API Key Manager", { subRoute = SubRoute.WORKSPACE }) {
                        ApiKeyManagerScreen(serverUrl = activeServerUrl)
                    }

                    SubRoute.ACCOUNT -> SubPageScaffold("Account", { subRoute = SubRoute.WORKSPACE }) {
                        AccountScreen(
                            profile = accountProfile,
                            isLoading = accountBusy,
                            errorMessage = accountError,
                            onLogin = { email, password ->
                                scope.launch {
                                    accountBusy = true
                                    accountError = null
                                    api.login(activeServerUrl, email, password)
                                        .onSuccess { (tok, prof) ->
                                            storage.saveAccountSession(tok, prof)
                                            accountToken = tok
                                            accountProfile = prof
                                            refreshConversations("")
                                            subRoute = SubRoute.WORKSPACE
                                        }
                                        .onFailure { accountError = it.message }
                                    accountBusy = false
                                }
                            },
                            onRegister = { email, password, name ->
                                scope.launch {
                                    accountBusy = true
                                    accountError = null
                                    api.register(activeServerUrl, email, password, name)
                                        .onSuccess { (tok, prof) ->
                                            storage.saveAccountSession(tok, prof)
                                            accountToken = tok
                                            accountProfile = prof
                                            refreshConversations("")
                                            subRoute = SubRoute.WORKSPACE
                                        }
                                        .onFailure { accountError = it.message }
                                    accountBusy = false
                                }
                            },
                            onLogout = {
                                scope.launch {
                                    accountToken?.let { api.logout(activeServerUrl, it) }
                                    storage.clearAccountSession()
                                    accountToken = null
                                    accountProfile = null
                                    conversations = emptyList()
                                    activeConversationId = null
                                }
                            },
                            onLogoutAll = { revokeDevices ->
                                scope.launch {
                                    accountToken?.let { api.logoutAll(activeServerUrl, it, revokeDevices) }
                                    storage.clearAccountSession()
                                    accountToken = null
                                    accountProfile = null
                                    conversations = emptyList()
                                    activeConversationId = null
                                }
                            }
                        )
                    }

                    SubRoute.SETTINGS -> SubPageScaffold("Settings", { subRoute = SubRoute.WORKSPACE }) {
                        SettingsScreen(
                            heartbeatSeconds = heartbeatSeconds,
                            autoReconnect = autoReconnect,
                            onUpdateHeartbeat = {
                                heartbeatSeconds = it
                                storage.saveHeartbeatIntervalSeconds(it)
                            },
                            onUpdateAutoReconnect = {
                                autoReconnect = it
                                storage.saveAutoReconnect(it)
                            },
                            onUnpair = {
                                val c = credentials
                                scope.launch {
                                    if (c != null) api.unpairSelf(c)
                                    wsManager.disconnect()
                                    storage.clearCredentials()
                                    credentials = null
                                    deviceInfo = null
                                    subRoute = SubRoute.WORKSPACE
                                }
                            },
                            onOpenManualPairing = {
                                pairError = null
                                subRoute = SubRoute.PAIR
                            },
                            onOpenDevices = { subRoute = SubRoute.DEVICES },
                            onOpenDiagnostics = { subRoute = SubRoute.DIAGNOSTICS },
                            onOpenAssistantActivation = { subRoute = SubRoute.ACTIVATION },
                            darkTheme = darkTheme,
                            onToggleTheme = {
                                darkTheme = !darkTheme
                                uiPrefs.setDarkTheme(darkTheme)
                            },
                            reduceMotion = reduceMotion,
                            onToggleReduceMotion = {
                                reduceMotion = !reduceMotion
                                uiPrefs.setReduceMotion(reduceMotion)
                            },
                            autoSpeak = autoSpeak,
                            onToggleAutoSpeak = {
                                autoSpeak = !autoSpeak
                                uiPrefs.setAutoSpeak(autoSpeak)
                                if (!autoSpeak) ttsHelper.stop()
                            }
                        )
                    }

                    SubRoute.ACTIVATION -> SubPageScaffold("Assistant Activation", { subRoute = SubRoute.SETTINGS }) {
                        AssistantActivationScreen()
                    }

                    SubRoute.PAIR -> PairDeviceScreen(
                        isLoading = isPairing,
                        errorMessage = pairError,
                        onPair = { serverUrl, code, name ->
                            scope.launch {
                                isPairing = true
                                pairError = null
                                api.pairDevice(serverUrl, code, name)
                                    .onSuccess { paired ->
                                        storage.saveCredentials(paired)
                                        credentials = paired
                                        subRoute = SubRoute.DEVICES
                                    }
                                    .onFailure { pairError = it.message ?: "Pairing failed." }
                                isPairing = false
                            }
                        },
                        onBack = { subRoute = SubRoute.SETTINGS }
                    )
                }
            }

            if (isTablet) {
                Row(modifier = Modifier.fillMaxSize()) {
                    AnimatedVisibility(visible = tabletSidebarOpen) {
                        sidebarContent {}
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        mainContent()
                    }
                }
            } else {
                ModalNavigationDrawer(
                    drawerState = phoneDrawerState,
                    scrimColor = Color.Black.copy(alpha = 0.48f),
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerContainerColor = Color.Transparent,
                            drawerContentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.width(300.dp)
                        ) {
                            sidebarContent { scope.launch { phoneDrawerState.close() } }
                        }
                    }
                ) {
                    mainContent()
                }
            }
        }

        if (renamingConv != null) {
            val target = renamingConv!!
            AlertDialog(
                onDismissRequest = { renamingConv = null },
                title = { Text("Rename chat") },
                text = {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (renameText.isNotBlank()) {
                                if (target.id.startsWith("local_")) {
                                    localConvStore.renameConversation(target.id, renameText)
                                    refreshConversations()
                                } else {
                                    val tok = accountToken
                                    if (tok != null) {
                                        scope.launch {
                                            api.renameConversation(activeServerUrl, tok, target.id, renameText)
                                                .onSuccess { refreshConversations() }
                                        }
                                    }
                                }
                            }
                            renamingConv = null
                        }
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { renamingConv = null }) { Text("Cancel") }
                }
            )
        }
        val confirmReq = pendingAgentConfirm
        if (confirmReq != null) {
            AlertDialog(
                onDismissRequest = {
                    confirmReq.third.complete(false)
                    pendingAgentConfirm = null
                },
                title = { Text("Permission needed") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(confirmReq.first, fontWeight = FontWeight.Medium)
                        if (confirmReq.second.isNotBlank()) {
                            Text(
                                confirmReq.second,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            confirmReq.third.complete(true)
                            pendingAgentConfirm = null
                        }
                    ) { Text("Allow") }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            confirmReq.third.complete(false)
                            pendingAgentConfirm = null
                        }
                    ) { Text("Cancel") }
                }
            )
        }
        }
    }
}

@Composable
private fun SidebarNavRow(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SidebarQuickTile(
    icon: ImageVector,
    label: String,
    badge: String?,
    tint: Color,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    LiquidGlassSurface(
        cornerRadius = 18.dp,
        tintAlpha = if (active) 0.72f else 0.44f,
        borderAlpha = if (active) 0.42f else 0.18f,
        accentGlow = tint,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassIconBadge(
                    icon = icon,
                    tint = tint,
                    size = 30.dp,
                    iconSize = 16.dp
                )
                if (!badge.isNullOrBlank()) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tint
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = if (active) Color.White else Color.White.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SubPageScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                com.jarvis.companion.ui.components.LiquidGlassCircleButton(
                    icon = Icons.Rounded.ArrowBack,
                    contentDescription = "Back to chat",
                    onClick = onBack,
                    size = 42.dp,
                    iconSize = 19.dp
                )
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    ) { pad ->
        Box(modifier = Modifier.padding(pad).fillMaxSize()) {
            content()
        }
    }
}

private fun extractImagePrompt(text: String): String? {
    val clean = text.trim()
    if (clean.isEmpty()) return null
    val patterns = listOf(
        Regex("^/image\\s+(.+)$", RegexOption.IGNORE_CASE),
        Regex("^(?:create|generate|make)\\s+(?:an?\\s+)?(?:image|picture|photo|illustration|artwork)(?:\\s+(?:of|showing|depicting|for))?\\s+(.+)$", RegexOption.IGNORE_CASE),
        Regex("^(?:draw|paint)\\s+(?:me\\s+)?(?:an?\\s+)?(?:image|picture|illustration)?\\s*(?:of\\s+)?(.+)$", RegexOption.IGNORE_CASE)
    )
    for (re in patterns) {
        val m = re.matchEntire(clean) ?: continue
        val p = m.groupValues.getOrNull(1)?.trim().orEmpty()
        if (p.length >= 3) return p
    }
    return null
}

private fun extractImageEditPrompt(text: String, previousPrompt: String? = null): String? {
    val clean = text.trim()
    if (clean.isEmpty()) return null
    val patterns = listOf(
        Regex("^/edit\\s+(.+)$", RegexOption.IGNORE_CASE),
        Regex("^(?:edit|modify|transform|restyle|change|replace|remove|add)\\s+(?:this|the)\\s+(?:image|photo|picture|background)\\b.*$", RegexOption.IGNORE_CASE),
        Regex("^(?:make|turn)\\s+(?:this|it)(?:\\s+(?:image|photo|picture))?\\s+.+$", RegexOption.IGNORE_CASE)
    )
    if (patterns.any { it.matches(clean) }) {
        return if (!previousPrompt.isNullOrBlank()) "$previousPrompt, $clean" else clean
    }
    if (!previousPrompt.isNullOrBlank()) {
        val lower = clean.lowercase()
        val editFeedbackHints = listOf(
            "realistic", "photorealistic", "cartoon", "blurry", "sharper", "clearer",
            "more detailed", "better quality", "higher quality", "4k", "hd", "real life",
            "darker", "brighter", "color", "colour", "background", "lighting",
            "regenerate", "try again", "redo", "another one", "fix the", "less ", "more "
        )
        val looksLikeQuestion = lower.endsWith("?") ||
            lower.startsWith("what ") || lower.startsWith("who ") ||
            lower.startsWith("why ") || lower.startsWith("how ") ||
            lower.startsWith("where ") || lower.startsWith("when ")
        if (!looksLikeQuestion && clean.length <= 160 && editFeedbackHints.any { lower.contains(it) }) {
            return "$previousPrompt, $clean, photorealistic, ultra detailed"
        }
    }
    return null
}

private fun isImageFollowUpQuestion(text: String): Boolean {
    val lower = text.trim().lowercase()
    if (lower.isEmpty()) return false
    val markers = listOf(
        "image", "photo", "picture", "pic", "screenshot",
        "in it", "in this", "in that", "on it", "above",
        "what is this", "who is this", "which ", "where is this",
        "read the", "text in", "color of", "brand", "model",
        "how many", "describe", "identify", "tell me about it"
    )
    return markers.any { lower.contains(it) }
}

private fun buildMergedContext(
    recentMessages: List<AgentChatEntry>,
    memoryStore: com.jarvis.companion.data.LocalMemoryStore
): String {
    val baseMemory = memoryStore.buildContextSnippet()
    val recentTurns = recentMessages
        .takeLast(8)
        .joinToString("\n") { entry ->
            val roleLabel = if (entry.role == "user") "User" else "Assistant"
            "$roleLabel: ${entry.content.take(800)}"
        }
    return buildString {
        if (baseMemory.isNotBlank()) {
            append(baseMemory)
            append("\n\n")
        }
        if (recentTurns.isNotBlank()) {
            append("Recent conversation context:\n")
            append(recentTurns)
        }
    }.trim()
}

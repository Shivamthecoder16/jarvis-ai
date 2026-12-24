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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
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
import com.jarvis.companion.ui.screens.AgentGoalEntry
import com.jarvis.companion.ui.screens.ApiKeyManagerScreen
import com.jarvis.companion.ui.screens.ChatWorkspaceScreen
import com.jarvis.companion.ui.screens.DashboardScreen
import com.jarvis.companion.ui.screens.DeviceInfoScreen
import com.jarvis.companion.ui.screens.PairDeviceScreen
import com.jarvis.companion.ui.screens.SettingsScreen
import com.jarvis.companion.ui.theme.JarvisCompanionTheme
import kotlinx.coroutines.launch

private enum class SubRoute {
    WORKSPACE, DEVICES, DEVICE_INFO, API_KEYS, ACCOUNT, SETTINGS, PAIR
}

@Composable
fun JarvisCompanionApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = remember { SecureStorage(context) }
    val keyStorage = remember { ApiKeyStorage(context) }
    val api = remember { JarvisApiClient() }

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
    var tabletSidebarOpen by remember { mutableStateOf(true) }
    val phoneDrawerState = rememberDrawerState(DrawerValue.Closed)

    var models by remember { mutableStateOf<List<ModelCatalogItem>>(emptyList()) }
    var selectedModel by remember { mutableStateOf<ModelCatalogItem?>(null) }
    var conversations by remember { mutableStateOf<List<ConversationSummary>>(emptyList()) }
    var activeConversationId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var renamingConv by remember { mutableStateOf<ConversationSummary?>(null) }
    var renameText by remember { mutableStateOf("") }

    var chatMessages by remember { mutableStateOf<List<AgentChatEntry>>(emptyList()) }
    var streamingText by remember { mutableStateOf("") }
    var streamingStatus by remember { mutableStateOf<String?>(null) }
    var isStreaming by remember { mutableStateOf(false) }
    var agentGoals by remember { mutableStateOf<List<AgentGoalEntry>>(emptyList()) }
    var workspaceError by remember { mutableStateOf<String?>(null) }

    val defaultServerUrl = "https://jarvis-ai-545601576045.asia-south1.run.app"
    val activeServerUrl = credentials?.serverUrl ?: defaultServerUrl

    fun refreshModels() {
        scope.launch {
            api.fetchModels(activeServerUrl).onSuccess { list ->
                models = list
                if (selectedModel == null) {
                    selectedModel = list.firstOrNull { it.available && !it.isSimulated }
                        ?: list.firstOrNull { it.available }
                }
            }
        }
    }

    fun refreshConversations(query: String = searchQuery) {
        val tok = accountToken ?: return
        scope.launch {
            api.listConversations(activeServerUrl, tok, query)
                .onSuccess { conversations = it }
        }
    }

    fun refreshMessagesAndGoals() {
        scope.launch {
            api.fetchMessages(activeServerUrl).onSuccess { chatMessages = it }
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
            }
        )
    }
    val telemetry by wsManager.telemetry.collectAsState()

    LaunchedEffect(activeServerUrl, credentials, accountToken) {
        refreshModels()
        refreshMessagesAndGoals()
        val tok = accountToken
        if (tok != null) {
            refreshConversations("")
        }
        val creds = credentials
        if (creds != null) {
            wsManager.connect(creds)
            api.fetchMyDevice(creds).onSuccess { deviceInfo = it }
        } else {
            wsManager.disconnect()
        }
    }

    val sidebarContent: @Composable (closeIfPhone: () -> Unit) -> Unit = { closeIfPhone ->
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(280.dp)
                .background(MaterialTheme.colorScheme.surface)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("JARVIS", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(
                    onClick = {
                        activeConversationId = null
                        chatMessages = emptyList()
                        workspaceError = null
                        subRoute = SubRoute.WORKSPACE
                        appMode = AppMode.CHAT
                        closeIfPhone()
                    }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Chat")
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    searchQuery = it
                    refreshConversations(it)
                },
                placeholder = { Text("Search chats", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // Conversation History
            Text(
                text = "Chats",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp)
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (accountToken == null) {
                    item {
                        Text(
                            "Sign in under Account to save, rename, search, and sync conversations.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else if (conversations.isEmpty()) {
                    item {
                        Text(
                            "No saved conversations yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else {
                    items(conversations, key = { it.id }) { conv ->
                        val isActive = conv.id == activeConversationId && subRoute == SubRoute.WORKSPACE
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isActive) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                                .clickable {
                                    activeConversationId = conv.id
                                    subRoute = SubRoute.WORKSPACE
                                    appMode = AppMode.CHAT
                                    closeIfPhone()
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.ChatBubbleOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = conv.title,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    renamingConv = conv
                                    renameText = conv.title
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename", modifier = Modifier.size(14.dp))
                            }
                            IconButton(
                                onClick = {
                                    val tok = accountToken ?: return@IconButton
                                    scope.launch {
                                        api.deleteConversation(activeServerUrl, tok, conv.id)
                                            .onSuccess {
                                                if (activeConversationId == conv.id) activeConversationId = null
                                                refreshConversations()
                                            }
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            SidebarNavRow(Icons.Rounded.FolderOpen, "Projects (Coming Soon)", false) {
                workspaceError = "Projects folders are planned for Phase 3."
                subRoute = SubRoute.WORKSPACE
                closeIfPhone()
            }
            SidebarNavRow(Icons.Rounded.Devices, "Devices", subRoute == SubRoute.DEVICES) {
                subRoute = SubRoute.DEVICES
                closeIfPhone()
            }
            SidebarNavRow(Icons.Rounded.Key, "API Keys", subRoute == SubRoute.API_KEYS) {
                subRoute = SubRoute.API_KEYS
                closeIfPhone()
            }
            SidebarNavRow(Icons.Rounded.Person, accountProfile?.displayName?.ifBlank { "Account" } ?: "Sign In", subRoute == SubRoute.ACCOUNT) {
                subRoute = SubRoute.ACCOUNT
                closeIfPhone()
            }
            SidebarNavRow(Icons.Rounded.Settings, "Settings", subRoute == SubRoute.SETTINGS) {
                subRoute = SubRoute.SETTINGS
                closeIfPhone()
            }
        }
    }

    JarvisCompanionTheme {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isTablet = maxWidth >= 600.dp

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
                        onSelectModel = { selectedModel = it },
                        messages = chatMessages,
                        streamingText = streamingText,
                        streamingStatus = streamingStatus,
                        isStreaming = isStreaming,
                        goals = agentGoals,
                        errorMessage = workspaceError,
                        onSendChat = { text ->
                            scope.launch {
                                workspaceError = null
                                chatMessages = chatMessages + AgentChatEntry(role = "user", content = text)
                                isStreaming = true
                                streamingText = ""
                                streamingStatus = "Thinking..."
                                val tok = accountToken
                                if (tok != null && activeConversationId == null) {
                                    api.createConversation(activeServerUrl, tok, text.take(40))
                                        .onSuccess {
                                            activeConversationId = it.id
                                            refreshConversations()
                                        }
                                }
                                val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                api.streamChat(
                                    serverUrl = activeServerUrl,
                                    message = text,
                                    geminiApiKey = geminiKey,
                                    onStatus = { st -> streamingStatus = st },
                                    onDelta = { delta -> streamingText += delta }
                                ).onSuccess { reply ->
                                    val modeLabel = selectedModel?.provider ?: "demo"
                                    chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = reply, mode = modeLabel)
                                }.onFailure { err ->
                                    workspaceError = err.message ?: "Failed to get response."
                                }
                                streamingText = ""
                                streamingStatus = null
                                isStreaming = false
                            }
                        },
                        onCreateGoal = { goal ->
                            scope.launch {
                                workspaceError = null
                                isStreaming = true
                                api.createGoal(activeServerUrl, goal).onFailure { workspaceError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
                                isStreaming = false
                            }
                        },
                        onStepGoal = { goalId ->
                            scope.launch {
                                workspaceError = null
                                isStreaming = true
                                api.stepGoal(activeServerUrl, goalId).onFailure { workspaceError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
                                isStreaming = false
                            }
                        },
                        onStopGoal = { goalId ->
                            scope.launch {
                                api.stopGoal(activeServerUrl, goalId).onFailure { workspaceError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
                            }
                        },
                        onReplanGoal = { goalId ->
                            scope.launch {
                                isStreaming = true
                                api.replanGoal(activeServerUrl, goalId).onFailure { workspaceError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
                                isStreaming = false
                            }
                        },
                        onAttachFileContent = { fileName, content ->
                            scope.launch {
                                workspaceError = null
                                chatMessages = chatMessages + AgentChatEntry(role = "user", content = "Analyze attached file: $fileName")
                                isStreaming = true
                                streamingText = ""
                                streamingStatus = "Analyzing $fileName..."
                                val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                api.streamChat(
                                    serverUrl = activeServerUrl,
                                    message = "Analyze and summarize the attached file $fileName.",
                                    geminiApiKey = geminiKey,
                                    fileName = fileName,
                                    fileContent = content,
                                    onStatus = { streamingStatus = it },
                                    onDelta = { streamingText += it }
                                ).onSuccess { reply ->
                                    chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = reply, mode = selectedModel?.provider ?: "demo")
                                }.onFailure { workspaceError = it.message }
                                streamingText = ""
                                streamingStatus = null
                                isStreaming = false
                            }
                        },
                        onAttachImageBase64 = { b64, mime ->
                            scope.launch {
                                workspaceError = null
                                chatMessages = chatMessages + AgentChatEntry(role = "user", content = "[Image attached: $mime]")
                                isStreaming = true
                                api.analyzeImage(activeServerUrl, b64, mime, "Describe this image")
                                    .onSuccess { msg ->
                                        chatMessages = chatMessages + AgentChatEntry(role = "assistant", content = msg, mode = "vision")
                                    }
                                    .onFailure { workspaceError = it.message }
                                isStreaming = false
                            }
                        },
                        screenUseArmed = com.jarvis.companion.agent.JarvisAccessibilityService.isArmed(),
                        onStopScreenUse = {
                            com.jarvis.companion.agent.JarvisAccessibilityService.emergencyStop()
                        },
                        onOpenAttachmentNotice = { workspaceError = it }
                    )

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

                    SubRoute.API_KEYS -> SubPageScaffold("API Key Manager", { subRoute = SubRoute.WORKSPACE }) {
                        ApiKeyManagerScreen()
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
                            }
                        )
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
                    drawerContent = {
                        ModalDrawerSheet(modifier = Modifier.width(280.dp)) {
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
                            val tok = accountToken
                            if (tok != null && renameText.isNotBlank()) {
                                scope.launch {
                                    api.renameConversation(activeServerUrl, tok, target.id, renameText)
                                        .onSuccess { refreshConversations() }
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
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SubPageScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back to chat")
                }
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    ) { pad ->
        Box(modifier = Modifier.padding(pad).fillMaxSize()) {
            content()
        }
    }
}

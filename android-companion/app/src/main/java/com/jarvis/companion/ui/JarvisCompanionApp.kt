package com.jarvis.companion.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.jarvis.companion.data.AiProvider
import com.jarvis.companion.data.ApiKeyStorage
import com.jarvis.companion.data.DeviceInfo
import com.jarvis.companion.data.JarvisApiClient
import com.jarvis.companion.data.PairedCredentials
import com.jarvis.companion.data.SecureStorage
import com.jarvis.companion.network.JarvisWebSocketManager
import com.jarvis.companion.ui.screens.AccountProfile
import com.jarvis.companion.ui.screens.AccountScreen
import com.jarvis.companion.ui.screens.AgentChatEntry
import com.jarvis.companion.ui.screens.AgentGoalEntry
import com.jarvis.companion.ui.screens.AgentScreen
import com.jarvis.companion.ui.screens.ApiKeyManagerScreen
import com.jarvis.companion.ui.screens.DashboardScreen
import com.jarvis.companion.ui.screens.DeviceInfoScreen
import com.jarvis.companion.ui.screens.PairDeviceScreen
import com.jarvis.companion.ui.screens.SettingsScreen
import com.jarvis.companion.ui.screens.WelcomeScreen
import com.jarvis.companion.ui.theme.JarvisCompanionTheme
import kotlinx.coroutines.launch

private enum class Route {
    WELCOME, PAIR, DASHBOARD, AGENT, ACCOUNT, DEVICE_INFO, API_KEYS, SETTINGS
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

    // Agent state (Phase 2B)
    var chatMessages by remember { mutableStateOf<List<AgentChatEntry>>(emptyList()) }
    var agentGoals by remember { mutableStateOf<List<AgentGoalEntry>>(emptyList()) }
    var agentBusy by remember { mutableStateOf(false) }
    var agentError by remember { mutableStateOf<String?>(null) }

    // Multi-user account state (Phase M4)
    var accountToken by remember { mutableStateOf(storage.loadAccountToken()) }
    var accountProfile by remember { mutableStateOf<AccountProfile?>(storage.loadAccountProfile()) }
    var accountBusy by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }

    val hasSession = accountProfile != null || credentials != null
    var route by remember { mutableStateOf(if (hasSession) Route.AGENT else Route.ACCOUNT) }

    val defaultServerUrl = "https://jarvis-ai-545601576045.asia-south1.run.app"
    val activeServerUrl = credentials?.serverUrl ?: defaultServerUrl

    fun refreshAgent() {
        scope.launch {
            agentBusy = true
            agentError = null
            api.fetchMessages(activeServerUrl).onSuccess { chatMessages = it }.onFailure { agentError = it.message }
            api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }.onFailure { agentError = agentError ?: it.message }
            agentBusy = false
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
                pairError = "Device link expired. You can still use JARVIS with your account."
            }
        )
    }
    val telemetry by wsManager.telemetry.collectAsState()

    LaunchedEffect(credentials, accountProfile) {
        val creds = credentials
        if (creds != null) {
            wsManager.connect(creds)
            api.fetchMyDevice(creds).onSuccess { deviceInfo = it }
        } else {
            wsManager.disconnect()
        }
        if (creds != null || accountProfile != null) {
            refreshAgent()
        }
    }

    JarvisCompanionTheme {
        val signedInOrPaired = accountProfile != null || credentials != null
        val showBottomNav = signedInOrPaired && route in listOf(
            Route.DASHBOARD, Route.AGENT, Route.ACCOUNT, Route.API_KEYS, Route.SETTINGS, Route.DEVICE_INFO
        )
        Scaffold(
            bottomBar = {
                if (showBottomNav) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = route == Route.DASHBOARD,
                            onClick = { route = Route.DASHBOARD },
                            icon = { Icon(Icons.Rounded.Dashboard, contentDescription = "Home") },
                            label = { Text("Home") }
                        )
                        NavigationBarItem(
                            selected = route == Route.AGENT,
                            onClick = {
                                route = Route.AGENT
                                refreshAgent()
                            },
                            icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = "Agent") },
                            label = { Text("Agent") }
                        )
                        NavigationBarItem(
                            selected = route == Route.ACCOUNT,
                            onClick = { route = Route.ACCOUNT },
                            icon = { Icon(Icons.Rounded.Person, contentDescription = "Account") },
                            label = { Text("Account") }
                        )
                        NavigationBarItem(
                            selected = route == Route.API_KEYS,
                            onClick = { route = Route.API_KEYS },
                            icon = { Icon(Icons.Rounded.Key, contentDescription = "Keys") },
                            label = { Text("Keys") }
                        )
                        NavigationBarItem(
                            selected = route == Route.SETTINGS,
                            onClick = { route = Route.SETTINGS },
                            icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                            label = { Text("Settings") }
                        )
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.padding(padding)) {
                when (route) {
                    Route.API_KEYS -> ApiKeyManagerScreen()
                    Route.WELCOME -> WelcomeScreen(
                        onStartPairing = {
                            pairError = null
                            route = Route.PAIR
                        }
                    )

                    Route.PAIR -> PairDeviceScreen(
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
                                        route = Route.DASHBOARD
                                    }
                                    .onFailure { err ->
                                        pairError = err.message ?: "Pairing failed."
                                    }
                                isPairing = false
                            }
                        },
                        onBack = { route = Route.WELCOME }
                    )

                    Route.DASHBOARD -> {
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
                                scope.launch {
                                    api.fetchMyDevice(c)
                                        .onSuccess { deviceInfo = it }
                                        .onFailure { err ->
                                            if (err is SecurityException) {
                                                storage.clearCredentials()
                                                credentials = null
                                                pairError = err.message
                                            }
                                        }
                                }
                            }
                        )
                    }

                    Route.AGENT -> AgentScreen(
                        messages = chatMessages,
                        goals = agentGoals,
                        isBusy = agentBusy,
                        errorMessage = agentError,
                        onSendMessage = { text ->
                            scope.launch {
                                agentBusy = true
                                agentError = null
                                val geminiKey = keyStorage.readApiKeyForTest(AiProvider.GEMINI)
                                api.sendChat(activeServerUrl, text, geminiKey)
                                    .onFailure { agentError = it.message }
                                api.fetchMessages(activeServerUrl).onSuccess { chatMessages = it }
                                agentBusy = false
                            }
                        },
                        onCreateGoal = { goal ->
                            scope.launch {
                                agentBusy = true
                                agentError = null
                                api.createGoal(activeServerUrl, goal)
                                    .onFailure { agentError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
                                agentBusy = false
                            }
                        },
                        onStepGoal = { goalId ->
                            scope.launch {
                                agentBusy = true
                                agentError = null
                                api.stepGoal(activeServerUrl, goalId)
                                    .onFailure { agentError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
                                agentBusy = false
                            }
                        },
                        onStopGoal = { goalId ->
                            scope.launch {
                                agentBusy = true
                                api.stopGoal(activeServerUrl, goalId)
                                    .onFailure { agentError = it.message }
                                api.fetchGoals(activeServerUrl).onSuccess { agentGoals = it }
                                agentBusy = false
                            }
                        },
                        onRefresh = { refreshAgent() }
                    )

                    Route.ACCOUNT -> AccountScreen(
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
                                        route = Route.AGENT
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
                                        route = Route.AGENT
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
                                if (credentials == null) route = Route.ACCOUNT
                            }
                        },
                        onLogoutAll = { revokeDevices ->
                            scope.launch {
                                accountToken?.let { api.logoutAll(activeServerUrl, it, revokeDevices) }
                                storage.clearAccountSession()
                                accountToken = null
                                accountProfile = null
                                if (credentials == null) route = Route.ACCOUNT
                            }
                        }
                    )

                    Route.DEVICE_INFO -> credentials?.let { creds ->
                        DeviceInfoScreen(credentials = creds, deviceInfo = deviceInfo)
                    }

                    Route.SETTINGS -> SettingsScreen(
                        heartbeatSeconds = heartbeatSeconds,
                        autoReconnect = autoReconnect,
                        onUpdateHeartbeat = { sec ->
                            heartbeatSeconds = sec
                            storage.saveHeartbeatIntervalSeconds(sec)
                        },
                        onUpdateAutoReconnect = { enabled ->
                            autoReconnect = enabled
                            storage.saveAutoReconnect(enabled)
                        },
                        onUnpair = {
                            val creds = credentials
                            scope.launch {
                                if (creds != null) {
                                    api.unpairSelf(creds)
                                }
                                wsManager.disconnect()
                                storage.clearCredentials()
                                credentials = null
                                deviceInfo = null
                                route = if (accountProfile != null) Route.AGENT else Route.ACCOUNT
                            }
                        },
                        onOpenManualPairing = {
                            pairError = null
                            route = Route.PAIR
                        }
                    )
                }
            }
        }
    }
}

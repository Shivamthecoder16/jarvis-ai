package com.jarvis.companion.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Key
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
import com.jarvis.companion.data.DeviceInfo
import com.jarvis.companion.data.JarvisApiClient
import com.jarvis.companion.data.PairedCredentials
import com.jarvis.companion.data.SecureStorage
import com.jarvis.companion.network.JarvisWebSocketManager
import com.jarvis.companion.ui.screens.ApiKeyManagerScreen
import com.jarvis.companion.ui.screens.DashboardScreen
import com.jarvis.companion.ui.screens.DeviceInfoScreen
import com.jarvis.companion.ui.screens.PairDeviceScreen
import com.jarvis.companion.ui.screens.SettingsScreen
import com.jarvis.companion.ui.screens.WelcomeScreen
import com.jarvis.companion.ui.theme.JarvisCompanionTheme
import kotlinx.coroutines.launch

private enum class Route {
    WELCOME, PAIR, DASHBOARD, DEVICE_INFO, API_KEYS, SETTINGS
}

@Composable
fun JarvisCompanionApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = remember { SecureStorage(context) }
    val api = remember { JarvisApiClient() }

    var credentials by remember { mutableStateOf<PairedCredentials?>(storage.loadCredentials()) }
    var route by remember { mutableStateOf(if (credentials != null) Route.DASHBOARD else Route.WELCOME) }
    var deviceInfo by remember { mutableStateOf<DeviceInfo?>(null) }
    var pairError by remember { mutableStateOf<String?>(null) }
    var isPairing by remember { mutableStateOf(false) }
    var heartbeatSeconds by remember { mutableIntStateOf(storage.getHeartbeatIntervalSeconds()) }
    var autoReconnect by remember { mutableStateOf(storage.isAutoReconnectEnabled()) }

    val wsManager = remember {
        JarvisWebSocketManager(
            heartbeatIntervalSecondsProvider = { storage.getHeartbeatIntervalSeconds() },
            autoReconnectProvider = { storage.isAutoReconnectEnabled() },
            onAuthExpired = {
                storage.clearCredentials()
                credentials = null
                deviceInfo = null
                pairError = "Device token expired or was revoked. Please pair again."
                route = Route.PAIR
            }
        )
    }
    val telemetry by wsManager.telemetry.collectAsState()

    LaunchedEffect(credentials) {
        val creds = credentials
        if (creds != null) {
            wsManager.connect(creds)
            api.fetchMyDevice(creds).onSuccess { deviceInfo = it }
        } else {
            wsManager.disconnect()
        }
    }

    JarvisCompanionTheme {
        val showBottomNav = route in listOf(Route.DASHBOARD, Route.DEVICE_INFO, Route.API_KEYS, Route.SETTINGS)
        Scaffold(
            bottomBar = {
                if (showBottomNav) {
                    NavigationBar {
                        if (credentials != null) {
                            NavigationBarItem(
                                selected = route == Route.DASHBOARD,
                                onClick = { route = Route.DASHBOARD },
                                icon = { Icon(Icons.Rounded.Dashboard, contentDescription = "Dashboard") },
                                label = { Text("Dashboard") }
                            )
                            NavigationBarItem(
                                selected = route == Route.DEVICE_INFO,
                                onClick = { route = Route.DEVICE_INFO },
                                icon = { Icon(Icons.Rounded.Devices, contentDescription = "Device") },
                                label = { Text("Device") }
                            )
                        }
                        NavigationBarItem(
                            selected = route == Route.API_KEYS,
                            onClick = { route = Route.API_KEYS },
                            icon = { Icon(Icons.Rounded.Key, contentDescription = "API Keys") },
                            label = { Text("API Keys") }
                        )
                        if (credentials != null) {
                            NavigationBarItem(
                                selected = route == Route.SETTINGS,
                                onClick = { route = Route.SETTINGS },
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                                label = { Text("Settings") }
                            )
                        }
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

                    Route.DASHBOARD -> credentials?.let { creds ->
                        DashboardScreen(
                            credentials = creds,
                            telemetry = telemetry,
                            onReconnect = { wsManager.connect(creds) },
                            onSendHeartbeat = { wsManager.sendHeartbeatNow() },
                            onRefreshDevice = {
                                scope.launch {
                                    api.fetchMyDevice(creds)
                                        .onSuccess { deviceInfo = it }
                                        .onFailure { err ->
                                            if (err is SecurityException) {
                                                storage.clearCredentials()
                                                credentials = null
                                                pairError = err.message
                                                route = Route.PAIR
                                            }
                                        }
                                }
                            }
                        )
                    }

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
                                route = Route.WELCOME
                            }
                        }
                    )
                }
            }
        }
    }
}

package com.jarvis.companion.data

data class PairedCredentials(
    val serverUrl: String,
    val wsUrl: String,
    val deviceId: String,
    val deviceToken: String,
    val deviceName: String,
    val tokenExpiresAt: String
)

data class DeviceInfo(
    val id: String,
    val name: String,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val appVersion: String,
    val status: String,
    val online: Boolean,
    val wsConnected: Boolean,
    val lastSeenAt: String,
    val tokenExpiresAt: String
)

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    AUTH_EXPIRED,
    ERROR
}

data class ConnectionTelemetry(
    val state: ConnectionState = ConnectionState.DISCONNECTED,
    val lastHeartbeatAt: String = "—",
    val lastServerTime: String = "—",
    val reconnectAttempt: Int = 0,
    val lastError: String? = null
)

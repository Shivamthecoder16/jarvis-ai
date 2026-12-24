package com.jarvis.companion.network

import com.jarvis.companion.data.ConnectionState
import com.jarvis.companion.data.ConnectionTelemetry
import com.jarvis.companion.data.PairedCredentials
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Manages the authenticated WSS connection to JARVIS backend with:
 * - Periodic JSON heartbeats
 * - Exponential backoff reconnection with jitter
 * - Explicit handling for expired/revoked tokens (close code 4401)
 */
class JarvisWebSocketManager(
    private val heartbeatIntervalSecondsProvider: () -> Int,
    private val autoReconnectProvider: () -> Boolean,
    private val onAuthExpired: () -> Unit,
    private val onCommand: ((commandId: String, type: String, payload: JSONObject) -> JSONObject)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val _telemetry = MutableStateFlow(ConnectionTelemetry())
    val telemetry: StateFlow<ConnectionTelemetry> = _telemetry.asStateFlow()

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var activeCredentials: PairedCredentials? = null
    private var manualDisconnect = false
    private var attempt = 0

    fun connect(credentials: PairedCredentials) {
        manualDisconnect = false
        activeCredentials = credentials
        attempt = 0
        reconnectJob?.cancel()
        openSocket(credentials)
    }

    fun disconnect() {
        manualDisconnect = true
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        webSocket?.close(1000, "Client disconnected")
        webSocket = null
        _telemetry.value = _telemetry.value.copy(
            state = ConnectionState.DISCONNECTED,
            reconnectAttempt = 0
        )
    }

    fun sendHeartbeatNow() {
        val ws = webSocket ?: return
        val payload = JSONObject().apply {
            put("type", "heartbeat")
            put("client_time", Instant.now().toString())
        }
        ws.send(payload.toString())
    }

    private fun openSocket(credentials: PairedCredentials) {
        heartbeatJob?.cancel()
        webSocket?.cancel()

        val wsUrl = credentials.wsUrl.let {
            if (it.startsWith("wss://")) it else credentials.serverUrl.replaceFirst("https://", "wss://") + "/ws/device"
        }

        _telemetry.value = _telemetry.value.copy(
            state = if (attempt == 0) ConnectionState.CONNECTING else ConnectionState.RECONNECTING,
            reconnectAttempt = attempt,
            lastError = null
        )

        val request = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer ${credentials.deviceToken}")
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                attempt = 0
                _telemetry.value = _telemetry.value.copy(
                    state = ConnectionState.CONNECTED,
                    reconnectAttempt = 0,
                    lastError = null
                )
                startHeartbeatLoop()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val json = JSONObject(text)
                    val serverTime = json.optString("server_time", Instant.now().toString())
                    val msgType = json.optString("type")
                    when (msgType) {
                        "connected", "heartbeat_ack", "pong", "command_ack" -> {
                            _telemetry.value = _telemetry.value.copy(
                                state = ConnectionState.CONNECTED,
                                lastHeartbeatAt = Instant.now().toString(),
                                lastServerTime = serverTime
                            )
                        }
                        "ping", "cancel_task", "launch_app", "open_settings", "list_apps",
                        "app_info", "open_url", "ui_inspect", "ui_inspect_request",
                        "ui_tap", "ui_type", "ui_scroll", "go_back", "go_home" -> {
                            val cmdId = json.optString("id", json.optString("command_id", ""))
                            val payload = json.optJSONObject("payload") ?: JSONObject()
                            val handler = onCommand
                            if (handler != null) {
                                scope.launch {
                                    val reply = runCatching { handler(cmdId, msgType, payload) }
                                        .getOrElse {
                                            JSONObject()
                                                .put("type", "command_result")
                                                .put("command_id", cmdId)
                                                .put("ok", false)
                                                .put("message", "Execution error: ${it.message}")
                                        }
                                    webSocket.send(reply.toString())
                                }
                            }
                        }
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                heartbeatJob?.cancel()
                if (code == 4401) {
                    _telemetry.value = _telemetry.value.copy(
                        state = ConnectionState.AUTH_EXPIRED,
                        lastError = reason.ifBlank { "Device token expired or revoked." }
                    )
                    onAuthExpired()
                    return
                }
                if (!manualDisconnect) scheduleReconnect(reason.ifBlank { "Connection closed ($code)" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                heartbeatJob?.cancel()
                if (response?.code == 401) {
                    _telemetry.value = _telemetry.value.copy(
                        state = ConnectionState.AUTH_EXPIRED,
                        lastError = "Device token expired or revoked."
                    )
                    onAuthExpired()
                    return
                }
                if (!manualDisconnect) {
                    scheduleReconnect(t.message ?: "Network error")
                }
            }
        })
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                val intervalSec = heartbeatIntervalSecondsProvider().coerceIn(10, 60)
                delay(intervalSec * 1000L)
                sendHeartbeatNow()
            }
        }
    }

    private fun scheduleReconnect(errorMessage: String) {
        if (!autoReconnectProvider()) {
            _telemetry.value = _telemetry.value.copy(
                state = ConnectionState.ERROR,
                lastError = errorMessage
            )
            return
        }
        val creds = activeCredentials ?: return
        attempt += 1
        val baseDelayMs = min(30_000L, (1_000L * 2.0.pow((attempt - 1).coerceAtMost(5))).toLong())
        val jitterMs = Random.nextLong(0, 750)
        val totalDelay = baseDelayMs + jitterMs

        _telemetry.value = _telemetry.value.copy(
            state = ConnectionState.RECONNECTING,
            reconnectAttempt = attempt,
            lastError = errorMessage
        )

        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(totalDelay)
            if (!manualDisconnect) {
                openSocket(creds)
            }
        }
    }
}

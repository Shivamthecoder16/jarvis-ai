package com.jarvis.companion.data

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class JarvisApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun pairDevice(
        serverUrl: String,
        code: String,
        deviceName: String,
        appVersion: String = "1.0.0"
    ): Result<PairedCredentials> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().apply {
                put("code", code.trim())
                put("name", deviceName.trim().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}" })
                put("manufacturer", Build.MANUFACTURER ?: "Android")
                put("model", Build.MODEL ?: "Tablet")
                put("android_version", Build.VERSION.RELEASE ?: "14")
                put("app_version", appVersion)
            }
            val req = Request.Builder()
                .url("$base/api/devices/pair")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                    throw IllegalStateException(detail.ifBlank { "Pairing failed (HTTP ${resp.code})" })
                }
                val json = JSONObject(body)
                val defaultWs = base.replaceFirst("https://", "wss://") + "/ws/device"
                PairedCredentials(
                    serverUrl = base,
                    wsUrl = json.optString("ws_url", defaultWs).ifBlank { defaultWs },
                    deviceId = json.getString("device_id"),
                    deviceToken = json.getString("device_token"),
                    deviceName = deviceName.trim().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}" },
                    tokenExpiresAt = json.optString("token_expires_at", "")
                )
            }
        }
    }

    suspend fun fetchMyDevice(creds: PairedCredentials): Result<DeviceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${creds.serverUrl.trimEnd('/')}/api/devices/me")
                .header("Authorization", "Bearer ${creds.deviceToken}")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    throw SecurityException("Device token expired or revoked.")
                }
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Failed to fetch device status (HTTP ${resp.code})")
                }
                val d = JSONObject(body).getJSONObject("device")
                DeviceInfo(
                    id = d.getString("id"),
                    name = d.optString("name", creds.deviceName),
                    manufacturer = d.optString("manufacturer", ""),
                    model = d.optString("model", ""),
                    androidVersion = d.optString("android_version", ""),
                    appVersion = d.optString("app_version", "1.0.0"),
                    status = d.optString("status", "active"),
                    online = d.optBoolean("online", false),
                    wsConnected = d.optBoolean("ws_connected", false),
                    lastSeenAt = d.optString("last_seen_at", ""),
                    tokenExpiresAt = d.optString("token_expires_at", "")
                )
            }
        }
    }

    suspend fun unpairSelf(creds: PairedCredentials): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${creds.serverUrl.trimEnd('/')}/api/devices/unpair")
                .header("Authorization", "Bearer ${creds.deviceToken}")
                .post("{}".toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 401) {
                    throw IllegalStateException("Unpair failed (HTTP ${resp.code})")
                }
            }
        }
    }

    private fun normalizeHttpsUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.startsWith("https://")) {
            "Backend URL must start with https:// for secure pairing."
        }
        return trimmed
    }
}

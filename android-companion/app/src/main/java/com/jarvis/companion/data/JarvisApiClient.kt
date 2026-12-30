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

    // --- Phase 2B: Agent Chat & Goal Controls ---
    suspend fun fetchMessages(serverUrl: String, limit: Int = 30): Result<List<com.jarvis.companion.ui.screens.AgentChatEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeHttpsUrl(serverUrl)
                val req = Request.Builder().url("$base/api/messages?limit=$limit").get().build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IllegalStateException("Messages failed (HTTP ${resp.code})")
                    val arr = JSONObject(body).optJSONArray("messages")
                    buildList {
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val m = arr.getJSONObject(i)
                                add(
                                    com.jarvis.companion.ui.screens.AgentChatEntry(
                                        role = m.optString("role", "assistant"),
                                        content = m.optString("content", ""),
                                        mode = m.optString("mode", "demo")
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

    suspend fun sendChat(serverUrl: String, message: String, geminiApiKey: String? = null): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeHttpsUrl(serverUrl)
                val payload = JSONObject().put("message", message)
                val reqBuilder = Request.Builder()
                    .url("$base/api/chat")
                    .post(payload.toString().toRequestBody(jsonMedia))
                if (!geminiApiKey.isNullOrBlank()) {
                    reqBuilder.header("X-Gemini-API-Key", geminiApiKey.trim())
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                        throw IllegalStateException(detail.ifBlank { "Chat failed (HTTP ${resp.code})" })
                    }
                    val json = JSONObject(body)
                    val msgContent = json.optJSONObject("message")?.optString("content", "").orEmpty()
                    val reply = msgContent.ifBlank { json.optString("reply", "") }.trim()
                    if (reply.isEmpty()) {
                        throw IllegalStateException("The backend returned an empty response.")
                    }
                    reply
                }
            }
        }

    suspend fun fetchGoals(serverUrl: String): Result<List<com.jarvis.companion.ui.screens.AgentGoalEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeHttpsUrl(serverUrl)
                val req = Request.Builder().url("$base/api/agent/goals").get().build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IllegalStateException("Goals failed (HTTP ${resp.code})")
                    val arr = JSONObject(body).optJSONArray("goals")
                    buildList {
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val g = arr.getJSONObject(i)
                                add(
                                    com.jarvis.companion.ui.screens.AgentGoalEntry(
                                        id = g.getString("id"),
                                        goal = g.optString("goal", ""),
                                        status = g.optString("status", "planned"),
                                        summary = g.optString("summary", "")
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

    suspend fun createGoal(serverUrl: String, goal: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeHttpsUrl(serverUrl)
                val payload = JSONObject().put("goal", goal).put("model_route", "auto").put("max_steps", 10)
                val req = Request.Builder().url("$base/api/agent/goals").post(payload.toString().toRequestBody(jsonMedia)).build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                        throw IllegalStateException(detail.ifBlank { "Plan failed (HTTP ${resp.code})" })
                    }
                }
            }
        }

    suspend fun stepGoal(serverUrl: String, goalId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeHttpsUrl(serverUrl)
                val req = Request.Builder().url("$base/api/agent/goals/$goalId/step").post("{}".toRequestBody(jsonMedia)).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Step failed (HTTP ${resp.code})")
                }
            }
        }

    suspend fun stopGoal(serverUrl: String, goalId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeHttpsUrl(serverUrl)
                val req = Request.Builder().url("$base/api/agent/goals/$goalId/stop").post("{}".toRequestBody(jsonMedia)).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Stop failed (HTTP ${resp.code})")
                }
            }
        }

    // --- Phase M4: Multi-User Account Auth + Brevo Email OTP ---
    sealed class AuthFlowResult {
        data class Authenticated(
            val token: String,
            val profile: com.jarvis.companion.ui.screens.AccountProfile
        ) : AuthFlowResult()
        data class OtpRequired(
            val challenge: com.jarvis.companion.ui.screens.OtpChallenge
        ) : AuthFlowResult()
    }

    suspend fun login(
        serverUrl: String,
        email: String,
        password: String
    ): Result<AuthFlowResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().put("email", email).put("password", password)
            val req = Request.Builder().url("$base/api/auth/login").post(payload.toString().toRequestBody(jsonMedia)).build()
            parseAuthFlowResponse(req)
        }
    }

    suspend fun register(
        serverUrl: String,
        email: String,
        password: String,
        displayName: String
    ): Result<AuthFlowResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().put("email", email).put("password", password).put("display_name", displayName)
            val req = Request.Builder().url("$base/api/auth/register").post(payload.toString().toRequestBody(jsonMedia)).build()
            parseAuthFlowResponse(req)
        }
    }

    suspend fun verifyOtp(
        serverUrl: String,
        challengeId: String,
        code: String
    ): Result<Pair<String, com.jarvis.companion.ui.screens.AccountProfile>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().put("challenge_id", challengeId).put("code", code)
            val req = Request.Builder().url("$base/api/auth/otp/verify").post(payload.toString().toRequestBody(jsonMedia)).build()
            parseAuthResponse(req)
        }
    }

    suspend fun resendOtp(
        serverUrl: String,
        challengeId: String
    ): Result<com.jarvis.companion.ui.screens.OtpChallenge> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().put("challenge_id", challengeId)
            val req = Request.Builder().url("$base/api/auth/otp/resend").post(payload.toString().toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                    throw IllegalStateException(detail.ifBlank { "Resend failed (HTTP ${resp.code})" })
                }
                val json = JSONObject(body)
                com.jarvis.companion.ui.screens.OtpChallenge(
                    challengeId = json.getString("challenge_id"),
                    email = json.optString("email", ""),
                    purpose = json.optString("purpose", "login")
                )
            }
        }
    }

    suspend fun logout(serverUrl: String, sessionToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val req = Request.Builder()
                .url("$base/api/auth/logout")
                .header("Authorization", "Bearer $sessionToken")
                .post("{}".toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { /* best effort */ }
        }
    }

    suspend fun logoutAll(serverUrl: String, sessionToken: String, revokeDevices: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeHttpsUrl(serverUrl)
                val payload = JSONObject().put("revoke_devices", revokeDevices)
                val req = Request.Builder()
                    .url("$base/api/auth/logout-all")
                    .header("Authorization", "Bearer $sessionToken")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()
                client.newCall(req).execute().use { /* best effort */ }
            }
        }

    private fun parseAuthFlowResponse(req: Request): AuthFlowResult {
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                throw IllegalStateException(detail.ifBlank { "Auth failed (HTTP ${resp.code})" })
            }
            val json = JSONObject(body)
            if (json.optBoolean("otp_required", false)) {
                return AuthFlowResult.OtpRequired(
                    com.jarvis.companion.ui.screens.OtpChallenge(
                        challengeId = json.getString("challenge_id"),
                        email = json.optString("email", ""),
                        purpose = json.optString("purpose", "login")
                    )
                )
            }
            val u = json.getJSONObject("user")
            val token = json.getJSONObject("session").getString("access_token")
            val profile = com.jarvis.companion.ui.screens.AccountProfile(
                id = u.getString("id"),
                email = u.optString("email", ""),
                displayName = u.optString("display_name", ""),
                emailVerified = u.optBoolean("email_verified", false)
            )
            return AuthFlowResult.Authenticated(token, profile)
        }
    }

    private fun parseAuthResponse(req: Request): Pair<String, com.jarvis.companion.ui.screens.AccountProfile> {
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                throw IllegalStateException(detail.ifBlank { "Auth failed (HTTP ${resp.code})" })
            }
            val json = JSONObject(body)
            val u = json.getJSONObject("user")
            val token = json.getJSONObject("session").getString("access_token")
            val profile = com.jarvis.companion.ui.screens.AccountProfile(
                id = u.getString("id"),
                email = u.optString("email", ""),
                displayName = u.optString("display_name", ""),
                emailVerified = u.optBoolean("email_verified", false)
            )
            return Pair(token, profile)
        }
    }

    // --- Phase 2: Dynamic Model Catalog ---
    suspend fun fetchModels(serverUrl: String): Result<List<ModelCatalogItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val req = Request.Builder().url("$base/api/models").get().build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Models failed (HTTP ${resp.code})")
                val arr = JSONObject(body).optJSONArray("models")
                buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val m = arr.getJSONObject(i)
                            add(
                                ModelCatalogItem(
                                    id = m.optString("id", ""),
                                    provider = m.optString("provider", ""),
                                    displayName = m.optString("display_name", m.optString("id", "")),
                                    category = m.optString("category", "fast"),
                                    description = m.optString("description", ""),
                                    available = m.optBoolean("available", false),
                                    requiresClientKey = m.optBoolean("requires_client_key", false),
                                    isSimulated = m.optBoolean("is_simulated", false)
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    // --- Phase 2: Real SSE Streaming Chat ---
    suspend fun streamChat(
        serverUrl: String,
        message: String,
        geminiApiKey: String? = null,
        provider: String? = null,
        model: String? = null,
        fileName: String? = null,
        fileContent: String? = null,
        memoryContext: String? = null,
        onStatus: (String) -> Unit = {},
        onDelta: (String) -> Unit = {},
        onModeResolved: (String) -> Unit = {},
        onDeviceAction: (commandId: String, type: String, payload: JSONObject) -> Unit = { _, _, _ -> },
        onPendingApproval: (approvalId: String, summary: String, riskLevel: String) -> Unit = { _, _, _ -> }
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().put("message", message)
            if (!provider.isNullOrBlank()) payload.put("provider", provider.trim())
            if (!model.isNullOrBlank()) payload.put("model", model.trim())
            if (!memoryContext.isNullOrBlank()) payload.put("memory_context", memoryContext.take(4000))
            if (!fileName.isNullOrBlank() && !fileContent.isNullOrBlank()) {
                payload.put(
                    "file_context",
                    JSONObject().put("filename", fileName).put("content", fileContent.take(12000))
                )
            }
            val reqBuilder = Request.Builder()
                .url("$base/api/chat/stream")
                .header("Accept", "text/event-stream")
                .post(payload.toString().toRequestBody(jsonMedia))
            if (!geminiApiKey.isNullOrBlank()) {
                reqBuilder.header("X-Gemini-API-Key", geminiApiKey.trim())
            }
            val fullReply = StringBuilder()
            var streamError: String? = null
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                    throw IllegalStateException(detail.ifBlank { "Request failed (HTTP ${resp.code})" })
                }
                val reader = resp.body?.byteStream()?.bufferedReader()
                    ?: throw IllegalStateException("Server returned an empty response stream.")
                reader.use { br ->
                    var line = br.readLine()
                    while (line != null) {
                        if (line.startsWith("data:")) {
                            val raw = line.removePrefix("data:").trim()
                            if (raw.isNotEmpty()) {
                                val ev = runCatching { JSONObject(raw) }.getOrNull()
                                when (ev?.optString("type")) {
                                    "status" -> onStatus(ev.optString("message", ""))
                                    "error" -> streamError = ev.optString("message", "Unknown backend error.")
                                    "device_action" -> {
                                        val act = ev.optJSONObject("action")
                                        val actType = act?.optString("type", "").orEmpty()
                                        if (act != null && actType.isNotBlank()) {
                                            val cmdId = act.optString("command_id", "")
                                            val actPayload = act.optJSONObject("payload") ?: JSONObject()
                                            onDeviceAction(cmdId, actType, actPayload)
                                        }
                                    }
                                    "token" -> {
                                        val delta = ev.optString("delta", "")
                                        if (delta.isNotEmpty()) {
                                            fullReply.append(delta)
                                            onDelta(delta)
                                        }
                                    }
                                    "done" -> {
                                        val resObj = ev.optJSONObject("result")
                                        val actualMode = resObj?.optString("mode", "").orEmpty()
                                        if (actualMode.isNotBlank()) {
                                            onModeResolved(actualMode)
                                        }
                                        val msgContent = resObj?.optJSONObject("message")?.optString("content", "").orEmpty()
                                        val directReply = resObj?.optString("reply", "").orEmpty()
                                        val resolved = msgContent.ifBlank { directReply }
                                        if (fullReply.isEmpty() && resolved.isNotBlank()) {
                                            fullReply.append(resolved)
                                            onDelta(resolved)
                                        }
                                        val approvals = resObj?.optJSONArray("pending_approvals")
                                            ?: resObj?.optJSONObject("meta")?.optJSONArray("pending_approvals")
                                        if (approvals != null && approvals.length() > 0) {
                                            val first = approvals.optJSONObject(0)
                                            val aId = first?.optString("id", "").orEmpty()
                                            if (aId.isNotBlank()) {
                                                val preview = first?.optJSONObject("preview")
                                                val summary = preview?.optString("summary", "")
                                                    ?.ifBlank { first?.optString("tool_name", "Action requires confirmation") }
                                                    ?: "Action requires confirmation"
                                                val risk = first?.optString("risk_level", "HIGH").orEmpty().ifBlank { "HIGH" }
                                                onPendingApproval(aId, summary, risk)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        line = br.readLine()
                    }
                }
            }
            if (!streamError.isNullOrBlank()) {
                throw IllegalStateException(streamError)
            }
            val finalReply = fullReply.toString().trim()
            if (finalReply.isEmpty()) {
                throw IllegalStateException("The backend returned an empty response. Check your model/API key configuration.")
            }
            finalReply
        }
    }

    // --- Phase 2: Account Conversations CRUD ---
    suspend fun listConversations(
        serverUrl: String,
        sessionToken: String,
        query: String = ""
    ): Result<List<ConversationSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val suffix = if (query.isNotBlank()) "?q=${java.net.URLEncoder.encode(query.trim(), "UTF-8")}" else ""
            val req = Request.Builder()
                .url("$base/api/account/conversations$suffix")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Conversations failed (HTTP ${resp.code})")
                val arr = JSONObject(body).optJSONArray("conversations")
                buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val c = arr.getJSONObject(i)
                            add(
                                ConversationSummary(
                                    id = c.getString("id"),
                                    title = c.optString("title", "New Conversation"),
                                    updatedAt = c.optString("updated_at", ""),
                                    messageCount = c.optJSONArray("messages")?.length() ?: 0
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun createConversation(
        serverUrl: String,
        sessionToken: String,
        title: String
    ): Result<ConversationSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().put("title", title.ifBlank { "New Conversation" })
            val req = Request.Builder()
                .url("$base/api/account/conversations")
                .header("Authorization", "Bearer $sessionToken")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Create chat failed (HTTP ${resp.code})")
                val c = JSONObject(body).getJSONObject("conversation")
                ConversationSummary(
                    id = c.getString("id"),
                    title = c.optString("title", title),
                    updatedAt = c.optString("updated_at", "")
                )
            }
        }
    }

    suspend fun renameConversation(
        serverUrl: String,
        sessionToken: String,
        convId: String,
        newTitle: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject().put("title", newTitle.trim())
            val req = Request.Builder()
                .url("$base/api/account/conversations/$convId")
                .header("Authorization", "Bearer $sessionToken")
                .patch(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Rename failed (HTTP ${resp.code})")
            }
        }
    }

    suspend fun deleteConversation(
        serverUrl: String,
        sessionToken: String,
        convId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val req = Request.Builder()
                .url("$base/api/account/conversations/$convId")
                .header("Authorization", "Bearer $sessionToken")
                .delete()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Delete failed (HTTP ${resp.code})")
            }
        }
    }

    // --- Phase 3: Vision Analysis ---
    suspend fun analyzeImage(
        serverUrl: String,
        imageBase64: String,
        mimeType: String,
        prompt: String,
        geminiApiKey: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject()
                .put("image_base64", imageBase64)
                .put("mime_type", mimeType)
                .put("prompt", prompt)
            val reqBuilder = Request.Builder()
                .url("$base/api/vision/analyze")
                .post(payload.toString().toRequestBody(jsonMedia))
            if (!geminiApiKey.isNullOrBlank()) {
                reqBuilder.header("X-Gemini-API-Key", geminiApiKey.trim())
            }
            val req = reqBuilder.build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful) {
                    throw IllegalStateException(json?.optString("detail").orEmpty().ifBlank { "Vision failed (HTTP ${resp.code})" })
                }
                json?.optString("message", "Image validated.") ?: "Image validated."
            }
        }
    }

    // --- Phase 4: Image & Video Generation (real Gemini image generation with honest status) ---
    data class GeneratedImageResult(
        val ok: Boolean,
        val message: String,
        val imageBase64: String? = null,
        val mimeType: String = "image/png",
        val model: String? = null
    )

    suspend fun generateImage(
        serverUrl: String,
        prompt: String,
        aspectRatio: String = "1:1",
        quality: String = "standard",
        geminiApiKey: String? = null,
        inputImageBase64: String? = null,
        inputImageMime: String = "image/png"
    ): Result<GeneratedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject()
                .put("prompt", prompt)
                .put("aspect_ratio", aspectRatio)
                .put("quality", quality)
            if (!inputImageBase64.isNullOrBlank()) {
                payload.put("input_image_base64", inputImageBase64)
                payload.put("input_image_mime", inputImageMime)
            }
            val reqBuilder = Request.Builder()
                .url("$base/api/media/generate")
                .post(payload.toString().toRequestBody(jsonMedia))
            if (!geminiApiKey.isNullOrBlank()) {
                reqBuilder.header("X-Gemini-API-Key", geminiApiKey.trim())
            }
            val req = reqBuilder.build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful) {
                    val detail = json?.optString("detail").orEmpty().ifBlank { "Image generation failed (HTTP ${resp.code})" }
                    throw IllegalStateException(detail)
                }
                val ok = json?.optBoolean("ok", false) ?: false
                val msg = json?.optString("message", "Image generation unavailable.") ?: "HTTP ${resp.code}"
                val b64 = json?.optString("image_base64")?.takeIf { it.isNotBlank() }
                val mime = json?.optString("mime_type").orEmpty().ifBlank { "image/png" }
                val model = json?.optString("model")?.takeIf { it.isNotBlank() }
                GeneratedImageResult(
                    ok = ok && !b64.isNullOrBlank(),
                    message = msg,
                    imageBase64 = b64,
                    mimeType = mime,
                    model = model
                )
            }
        }
    }

    suspend fun verifyApiKey(
        serverUrl: String,
        provider: String,
        apiKey: String
    ): Result<Pair<Boolean, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject()
                .put("provider", provider)
                .put("api_key", apiKey)
            val req = Request.Builder()
                .url("$base/api/providers/verify")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Verification failed (HTTP ${resp.code}).")
                }
                val ok = json?.optBoolean("ok", false) ?: false
                val msg = json?.optString("message").orEmpty().ifBlank { if (ok) "Connected!" else "Key rejected." }
                ok to msg
            }
        }
    }

    /**
     * Uploads a PDF (or UTF-8 file) to POST /api/files/analyze and returns
     * Pair(extractedText, optionalPageCount).
     */
    suspend fun analyzeFile(
        serverUrl: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String = "application/pdf"
    ): Result<Pair<String, Int?>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val safeMime = mimeType.ifBlank { "application/octet-stream" }
            val fileBody = bytes.toRequestBody(safeMime.toMediaType())
            val multipart = okhttp3.MultipartBody.Builder()
                .setType(okhttp3.MultipartBody.FORM)
                .addFormDataPart("file", fileName.ifBlank { "document.pdf" }, fileBody)
                .build()
            val req = Request.Builder()
                .url("$base/api/files/analyze")
                .post(multipart)
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful) {
                    val detail = json?.optString("detail").orEmpty()
                    throw IllegalStateException(detail.ifBlank { "File analysis failed (HTTP ${resp.code})." })
                }
                val analysis = json?.optJSONObject("analysis")
                    ?: throw IllegalStateException("Empty file analysis response.")
                val text = analysis.optString("content_preview_raw").orEmpty()
                val pages = if (analysis.has("page_count") && !analysis.isNull("page_count")) {
                    analysis.optInt("page_count")
                } else null
                text to pages
            }
        }
    }

    suspend fun generateVideo(
        serverUrl: String,
        prompt: String,
        aspectRatio: String = "16:9",
        durationSeconds: Int = 4
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject()
                .put("prompt", prompt)
                .put("aspect_ratio", aspectRatio)
                .put("duration_seconds", durationSeconds)
            val req = Request.Builder()
                .url("$base/api/media/video/generate")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                json?.optString("message", "Video generation unavailable.") ?: "HTTP ${resp.code}"
            }
        }
    }

    // --- Phase 6: Bounded Goal Replanning ---
    suspend fun replanGoal(serverUrl: String, goalId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val req = Request.Builder()
                .url("$base/api/agent/goals/$goalId/replan")
                .post("{}".toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                    throw IllegalStateException(detail.ifBlank { "Replan failed (HTTP ${resp.code})" })
                }
            }
        }
    }

    suspend fun pingServer(serverUrl: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val req = Request.Builder().url("$base/api/ping").get().build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun planScreenStep(
        serverUrl: String,
        goal: String,
        currentPackage: String,
        uiElements: org.json.JSONArray,
        history: org.json.JSONArray,
        stepIndex: Int,
        maxSteps: Int = 8,
        memoryContext: String = "",
        apiKeyOverride: String? = null,
        provider: String? = null,
        model: String? = null
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject()
                .put("goal", goal)
                .put("current_package", currentPackage)
                .put("ui_elements", uiElements)
                .put("history", history)
                .put("step_index", stepIndex)
                .put("max_steps", maxSteps)
            if (memoryContext.isNotBlank()) payload.put("memory_context", memoryContext)
            if (!provider.isNullOrBlank()) payload.put("provider", provider)
            if (!model.isNullOrBlank()) payload.put("model", model)
            val reqBuilder = Request.Builder()
                .url("$base/api/agent/step")
                .post(payload.toString().toRequestBody(jsonMedia))
            if (!apiKeyOverride.isNullOrBlank()) {
                reqBuilder.header("X-Gemini-API-Key", apiKeyOverride.trim())
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                    throw IllegalStateException(detail.ifBlank { "Screen planner error (HTTP ${resp.code})" })
                }
                JSONObject(body)
            }
        }
    }

    suspend fun decideApproval(
        serverUrl: String,
        approvalId: String,
        approve: Boolean,
        confirmHighRisk: Boolean = true,
        note: String = ""
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeHttpsUrl(serverUrl)
            val payload = JSONObject()
                .put("decision", if (approve) "approve" else "reject")
                .put("confirm_high_risk", approve && confirmHighRisk)
                .put("note", note.take(500))
            val req = Request.Builder()
                .url("$base/api/approvals/$approvalId/decide")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = runCatching { JSONObject(body).optString("detail") }.getOrDefault("")
                    throw IllegalStateException(detail.ifBlank { "Approval decision failed (HTTP ${resp.code})" })
                }
                JSONObject(body)
            }
        }
    }
}


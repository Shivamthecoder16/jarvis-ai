package com.jarvis.companion.data

import android.content.Context
import com.jarvis.companion.ui.screens.AgentChatEntry
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local-first conversation persistence stored in app-private SharedPreferences so users
 * can create, save, reopen, rename, delete, and search conversations without signing in.
 */
class LocalConversationStore(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_local_conversations", Context.MODE_PRIVATE)

    fun listConversations(query: String = ""): List<ConversationSummary> {
        val q = query.trim().lowercase()
        val arr = loadRawArray()
        val out = mutableListOf<ConversationSummary>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title", "New Conversation")
            val msgs = obj.optJSONArray("messages") ?: JSONArray()
            if (q.isNotEmpty() && !title.lowercase().contains(q) && !msgs.toString().lowercase().contains(q)) {
                continue
            }
            out.add(
                ConversationSummary(
                    id = obj.optString("id"),
                    title = title,
                    modelId = obj.optString("model_id", ""),
                    updatedAt = obj.optString("updated_at", ""),
                    messageCount = msgs.length()
                )
            )
        }
        return out.sortedByDescending { it.updatedAt }
    }

    fun getMessages(convId: String): List<AgentChatEntry> {
        val arr = loadRawArray()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") == convId) {
                val msgs = obj.optJSONArray("messages") ?: return emptyList()
                return buildList {
                    for (j in 0 until msgs.length()) {
                        val m = msgs.optJSONObject(j) ?: continue
                        add(
                            AgentChatEntry(
                                role = m.optString("role", "assistant"),
                                content = m.optString("content", ""),
                                mode = m.optString("mode", "demo")
                            )
                        )
                    }
                }
            }
        }
        return emptyList()
    }

    fun createConversation(title: String, modelId: String = ""): ConversationSummary {
        val id = "local_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val now = System.currentTimeMillis().toString()
        val obj = JSONObject()
            .put("id", id)
            .put("title", title.trim().ifBlank { "New Conversation" }.take(80))
            .put("model_id", modelId)
            .put("updated_at", now)
            .put("messages", JSONArray())
        val arr = loadRawArray()
        arr.put(obj)
        saveRawArray(arr)
        return ConversationSummary(id = id, title = obj.getString("title"), modelId = modelId, updatedAt = now)
    }

    fun saveMessages(convId: String, messages: List<AgentChatEntry>, modelId: String? = null) {
        val arr = loadRawArray()
        val jsonMsgs = JSONArray()
        messages.forEach { m ->
            jsonMsgs.put(
                JSONObject()
                    .put("role", m.role)
                    .put("content", m.content)
                    .put("mode", m.mode)
            )
        }
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") == convId) {
                obj.put("messages", jsonMsgs)
                obj.put("updated_at", System.currentTimeMillis().toString())
                if (!modelId.isNullOrBlank()) obj.put("model_id", modelId)
                saveRawArray(arr)
                return
            }
        }
    }

    fun renameConversation(convId: String, newTitle: String) {
        val clean = newTitle.trim().take(80)
        if (clean.isEmpty()) return
        val arr = loadRawArray()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") == convId) {
                obj.put("title", clean)
                obj.put("updated_at", System.currentTimeMillis().toString())
                saveRawArray(arr)
                return
            }
        }
    }

    fun deleteConversation(convId: String) {
        val arr = loadRawArray()
        val next = JSONArray()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") != convId) next.put(obj)
        }
        saveRawArray(next)
    }

    private fun loadRawArray(): JSONArray {
        val raw = prefs.getString(KEY_CONVS, "[]") ?: "[]"
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    private fun saveRawArray(arr: JSONArray) {
        prefs.edit().putString(KEY_CONVS, arr.toString()).apply()
    }

    private companion object {
        const val KEY_CONVS = "conversations_json"
    }
}

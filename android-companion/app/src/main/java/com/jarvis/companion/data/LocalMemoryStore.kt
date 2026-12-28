package com.jarvis.companion.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class LocalMemoryItem(
    val id: String,
    val content: String,
    val category: String = "Preference",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * On-device persistent memory store for JARVIS.
 * Lets users view, add, edit, delete, and search what JARVIS remembers across chats and Agent Mode.
 */
class LocalMemoryStore(context: Context) {

    private val prefs = context.getSharedPreferences("jarvis_local_memories", Context.MODE_PRIVATE)
    private val keyItems = "memories_json"

    fun listMemories(): List<LocalMemoryItem> {
        val raw = prefs.getString(keyItems, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val content = obj.optString("content").trim()
                    if (content.isNotBlank()) {
                        add(
                            LocalMemoryItem(
                                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                content = content,
                                category = obj.optString("category", "Preference").ifBlank { "Preference" },
                                updatedAt = obj.optLong("updated_at", 0L)
                            )
                        )
                    }
                }
            }.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    fun addMemory(content: String, category: String = "Preference"): LocalMemoryItem {
        val item = LocalMemoryItem(
            id = UUID.randomUUID().toString().take(12),
            content = content.trim(),
            category = category.trim().ifBlank { "Preference" },
            updatedAt = System.currentTimeMillis()
        )
        saveAll(listOf(item) + listMemories())
        return item
    }

    fun updateMemory(id: String, newContent: String, newCategory: String = "Preference") {
        val next = listMemories().map {
            if (it.id == id) {
                it.copy(
                    content = newContent.trim(),
                    category = newCategory.trim().ifBlank { it.category },
                    updatedAt = System.currentTimeMillis()
                )
            } else {
                it
            }
        }
        saveAll(next)
    }

    fun deleteMemory(id: String) {
        saveAll(listMemories().filterNot { it.id == id })
    }

    fun buildContextSnippet(maxItems: Int = 12): String {
        val items = listMemories().take(maxItems)
        if (items.isEmpty()) return ""
        return items.joinToString("\n") { "- [${it.category}] ${it.content}" }
    }

    /**
     * Automatically learns explicit user facts/preferences from natural chat messages.
     * Avoids saving duplicates or very short/long noise.
     */
    fun autoLearnFromUserMessage(rawText: String): LocalMemoryItem? {
        val text = rawText.trim()
        if (text.length < 8 || text.length > 240) return null
        val matchers = listOf(
            "Fact" to Regex("^(?:please\\s+)?remember(?:\\s+that)?\\s+(.+)$", RegexOption.IGNORE_CASE),
            "Profile" to Regex("^my\\s+name\\s+is\\s+([A-Za-z][A-Za-z .'-]{1,40})$", RegexOption.IGNORE_CASE),
            "Preference" to Regex("^(?:i\\s+prefer|always\\s+answer|please\\s+always)\\s+(.+)$", RegexOption.IGNORE_CASE)
        )
        for ((category, regex) in matchers) {
            val m = regex.matchEntire(text) ?: continue
            val captured = m.groupValues.getOrNull(1)?.trim()?.trimEnd('.', '!') ?: continue
            if (captured.length < 3) continue
            val fact = when (category) {
                "Profile" -> "User's name is $captured"
                "Preference" -> text.replaceFirstChar { it.uppercase() }
                else -> captured.replaceFirstChar { it.uppercase() }
            }
            val exists = listMemories().any { it.content.equals(fact, ignoreCase = true) }
            if (exists) return null
            return addMemory(fact, category)
        }
        return null
    }

    private fun saveAll(items: List<LocalMemoryItem>) {
        val arr = JSONArray()
        items.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("content", m.content)
                    .put("category", m.category)
                    .put("updated_at", m.updatedAt)
            )
        }
        prefs.edit().putString(keyItems, arr.toString()).apply()
    }
}

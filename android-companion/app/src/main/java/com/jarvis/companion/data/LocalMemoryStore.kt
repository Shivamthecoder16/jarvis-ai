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

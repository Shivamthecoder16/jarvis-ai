package com.jarvis.companion.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class LocalProject(
    val id: String,
    val name: String,
    val description: String = "",
    val createdAt: String = ""
)

/**
 * Local-first project folders persisted in app-private SharedPreferences so users
 * can organize work and custom instructions without requiring sign-in.
 */
class LocalProjectStore(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_local_projects", Context.MODE_PRIVATE)

    fun listProjects(): List<LocalProject> {
        val arr = loadRawArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    LocalProject(
                        id = obj.optString("id"),
                        name = obj.optString("name", "Untitled Project"),
                        description = obj.optString("description", ""),
                        createdAt = obj.optString("created_at", "")
                    )
                )
            }
        }.sortedByDescending { it.createdAt }
    }

    fun createProject(name: String, description: String = ""): LocalProject {
        val cleanName = name.trim().ifBlank { "Untitled Project" }.take(60)
        val cleanDesc = description.trim().take(240)
        val id = "proj_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val now = System.currentTimeMillis().toString()
        val arr = loadRawArray()
        arr.put(
            JSONObject()
                .put("id", id)
                .put("name", cleanName)
                .put("description", cleanDesc)
                .put("created_at", now)
        )
        saveRawArray(arr)
        return LocalProject(id = id, name = cleanName, description = cleanDesc, createdAt = now)
    }

    fun deleteProject(projectId: String) {
        val arr = loadRawArray()
        val next = JSONArray()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") != projectId) next.put(obj)
        }
        saveRawArray(next)
    }

    private fun loadRawArray(): JSONArray {
        val raw = prefs.getString(KEY_PROJECTS, "[]") ?: "[]"
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    private fun saveRawArray(arr: JSONArray) {
        prefs.edit().putString(KEY_PROJECTS, arr.toString()).apply()
    }

    private companion object {
        const val KEY_PROJECTS = "projects_json"
    }
}

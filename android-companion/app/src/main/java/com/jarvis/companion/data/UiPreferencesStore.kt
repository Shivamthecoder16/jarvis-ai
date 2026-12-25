package com.jarvis.companion.data

import android.content.Context

/**
 * Persists user interface preferences locally so Dark Mode, Reduce Motion,
 * Speak Replies, and the last selected AI model survive app restarts.
 */
class UiPreferencesStore(context: Context) {

    private val prefs = context.getSharedPreferences("jarvis_ui_prefs", Context.MODE_PRIVATE)

    fun isDarkTheme(): Boolean = prefs.getBoolean("dark_theme", true)
    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean("dark_theme", enabled).apply()
    }

    fun isReduceMotion(): Boolean = prefs.getBoolean("reduce_motion", false)
    fun setReduceMotion(enabled: Boolean) {
        prefs.edit().putBoolean("reduce_motion", enabled).apply()
    }

    fun isAutoSpeak(): Boolean = prefs.getBoolean("auto_speak", false)
    fun setAutoSpeak(enabled: Boolean) {
        prefs.edit().putBoolean("auto_speak", enabled).apply()
    }

    fun getLastModelId(): String = prefs.getString("last_model_id", "") ?: ""
    fun setLastModelId(modelId: String) {
        prefs.edit().putString("last_model_id", modelId).apply()
    }
}

package com.jarvis.companion.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Hardware/Keystore-backed encrypted storage for the paired device token and server URL.
 * No server secrets or AI API keys are ever stored in this app.
 */
class SecureStorage(context: Context) {

    private val prefs: SharedPreferences

    init {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        prefs = EncryptedSharedPreferences.create(
            context,
            "jarvis_companion_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveCredentials(creds: PairedCredentials) {
        prefs.edit()
            .putString(KEY_SERVER_URL, creds.serverUrl.trimEnd('/'))
            .putString(KEY_WS_URL, creds.wsUrl)
            .putString(KEY_DEVICE_ID, creds.deviceId)
            .putString(KEY_DEVICE_TOKEN, creds.deviceToken)
            .putString(KEY_DEVICE_NAME, creds.deviceName)
            .putString(KEY_TOKEN_EXPIRES_AT, creds.tokenExpiresAt)
            .apply()
    }

    fun loadCredentials(): PairedCredentials? {
        val serverUrl = prefs.getString(KEY_SERVER_URL, null) ?: return null
        val wsUrl = prefs.getString(KEY_WS_URL, null) ?: return null
        val deviceId = prefs.getString(KEY_DEVICE_ID, null) ?: return null
        val token = prefs.getString(KEY_DEVICE_TOKEN, null) ?: return null
        val name = prefs.getString(KEY_DEVICE_NAME, "realme Pad 2") ?: "realme Pad 2"
        val expires = prefs.getString(KEY_TOKEN_EXPIRES_AT, "") ?: ""
        return PairedCredentials(serverUrl, wsUrl, deviceId, token, name, expires)
    }

    fun clearCredentials() {
        prefs.edit().clear().apply()
    }

    fun saveHeartbeatIntervalSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_HEARTBEAT_SECONDS, seconds.coerceIn(10, 60)).apply()
    }

    fun getHeartbeatIntervalSeconds(): Int = prefs.getInt(KEY_HEARTBEAT_SECONDS, 20)

    fun saveAutoReconnect(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_RECONNECT, enabled).apply()
    }

    fun isAutoReconnectEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_RECONNECT, true)

    fun saveAccountSession(token: String, profile: com.jarvis.companion.ui.screens.AccountProfile) {
        prefs.edit()
            .putString(KEY_SESSION_TOKEN, token)
            .putString(KEY_ACCOUNT_ID, profile.id)
            .putString(KEY_ACCOUNT_EMAIL, profile.email)
            .putString(KEY_ACCOUNT_NAME, profile.displayName)
            .putBoolean(KEY_ACCOUNT_VERIFIED, profile.emailVerified)
            .apply()
    }

    fun loadAccountToken(): String? = prefs.getString(KEY_SESSION_TOKEN, null)

    fun loadAccountProfile(): com.jarvis.companion.ui.screens.AccountProfile? {
        val id = prefs.getString(KEY_ACCOUNT_ID, null) ?: return null
        val email = prefs.getString(KEY_ACCOUNT_EMAIL, null) ?: return null
        val name = prefs.getString(KEY_ACCOUNT_NAME, "") ?: ""
        val verified = prefs.getBoolean(KEY_ACCOUNT_VERIFIED, false)
        return com.jarvis.companion.ui.screens.AccountProfile(id, email, name, verified)
    }

    fun clearAccountSession() {
        prefs.edit()
            .remove(KEY_SESSION_TOKEN)
            .remove(KEY_ACCOUNT_ID)
            .remove(KEY_ACCOUNT_EMAIL)
            .remove(KEY_ACCOUNT_NAME)
            .remove(KEY_ACCOUNT_VERIFIED)
            .apply()
    }

    private companion object {
        const val KEY_SERVER_URL = "server_url"
        const val KEY_WS_URL = "ws_url"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_DEVICE_TOKEN = "device_token"
        const val KEY_DEVICE_NAME = "device_name"
        const val KEY_TOKEN_EXPIRES_AT = "token_expires_at"
        const val KEY_HEARTBEAT_SECONDS = "heartbeat_seconds"
        const val KEY_AUTO_RECONNECT = "auto_reconnect"
        const val KEY_SESSION_TOKEN = "account_session_token"
        const val KEY_ACCOUNT_ID = "account_id"
        const val KEY_ACCOUNT_EMAIL = "account_email"
        const val KEY_ACCOUNT_NAME = "account_name"
        const val KEY_ACCOUNT_VERIFIED = "account_verified"
    }
}

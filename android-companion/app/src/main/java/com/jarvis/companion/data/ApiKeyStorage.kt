package com.jarvis.companion.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Android Keystore-backed encrypted storage for provider API keys.
 *
 * Security guarantees:
 * - Stored in app-private storage encrypted with AES256-GCM (values) & AES256-SIV (keys).
 * - Survives app restarts and normal app updates (NOT permanent: cleared on uninstall/reset).
 * - Model selection is stored separately from secret credentials.
 * - Never logged, never backed up (allowBackup=false), never sent to JARVIS cloud backend.
 */
class ApiKeyStorage(context: Context) {

    private val secretPrefs: SharedPreferences
    private val configPrefs: SharedPreferences

    init {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        secretPrefs = EncryptedSharedPreferences.create(
            context,
            "jarvis_provider_credentials_enc",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

        // Separate non-secret preferences for provider & model selection
        configPrefs = context.getSharedPreferences(
            "jarvis_provider_model_prefs",
            Context.MODE_PRIVATE
        )
    }

    // --- Credential operations (encrypted) ---

    fun saveApiKey(provider: AiProvider, rawKey: String) {
        val clean = rawKey.trim()
        require(clean.isNotEmpty()) { "API key cannot be blank." }
        secretPrefs.edit().putString(credKey(provider), clean).apply()
    }

    fun hasApiKey(provider: AiProvider): Boolean {
        return !secretPrefs.getString(credKey(provider), null).isNullOrBlank()
    }

    fun getMaskedApiKey(provider: AiProvider): String {
        return ApiKeyValidator.mask(secretPrefs.getString(credKey(provider), null))
    }

    /** Internal read used strictly when running a permitted connection test. */
    fun readApiKeyForTest(provider: AiProvider): String? {
        return secretPrefs.getString(credKey(provider), null)
    }

    fun deleteApiKey(provider: AiProvider) {
        secretPrefs.edit().remove(credKey(provider)).apply()
    }

    // --- Model & provider selection (stored separately from secrets) ---

    fun getSelectedProvider(): AiProvider {
        return AiProvider.fromId(configPrefs.getString(KEY_ACTIVE_PROVIDER, AiProvider.GEMINI.id))
    }

    fun setSelectedProvider(provider: AiProvider) {
        configPrefs.edit().putString(KEY_ACTIVE_PROVIDER, provider.id).apply()
    }

    fun getSelectedModel(provider: AiProvider): String {
        return configPrefs.getString(modelKey(provider), provider.defaultModel) ?: provider.defaultModel
    }

    fun setSelectedModel(provider: AiProvider, model: String) {
        val clean = model.trim().ifBlank { provider.defaultModel }
        configPrefs.edit().putString(modelKey(provider), clean).apply()
    }

    fun getConfigurationStatus(provider: AiProvider): ProviderConnectionStatus {
        return if (!provider.requiresApiKey) {
            ProviderConnectionStatus.CONFIGURED
        } else if (hasApiKey(provider)) {
            ProviderConnectionStatus.CONFIGURED
        } else {
            ProviderConnectionStatus.NOT_CONFIGURED
        }
    }

    private fun credKey(provider: AiProvider): String = "api_key_${provider.id}"
    private fun modelKey(provider: AiProvider): String = "model_${provider.id}"

    private companion object {
        const val KEY_ACTIVE_PROVIDER = "active_provider"
    }
}

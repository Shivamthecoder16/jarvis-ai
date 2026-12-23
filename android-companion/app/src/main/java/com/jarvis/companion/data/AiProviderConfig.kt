package com.jarvis.companion.data

/**
 * Modular AI provider definitions separating provider metadata, model selection,
 * and credential configuration status.
 */
enum class AiProvider(
    val id: String,
    val displayName: String,
    val requiresApiKey: Boolean,
    val defaultModel: String,
    val availableModels: List<String>,
    val keyPrefixHint: String
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        requiresApiKey = true,
        defaultModel = "gemini-3.5-flash-lite",
        availableModels = listOf("gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.5-pro"),
        keyPrefixHint = "AIza..."
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI-Compatible",
        requiresApiKey = true,
        defaultModel = "gpt-4o-mini",
        availableModels = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini"),
        keyPrefixHint = "sk-..."
    ),
    ANTHROPIC(
        id = "anthropic",
        displayName = "Anthropic Claude",
        requiresApiKey = true,
        defaultModel = "claude-3-5-sonnet-latest",
        availableModels = listOf("claude-3-5-sonnet-latest", "claude-3-5-haiku-latest"),
        keyPrefixHint = "sk-ant-..."
    ),
    OLLAMA(
        id = "ollama",
        displayName = "Ollama (Local — No Key)",
        requiresApiKey = false,
        defaultModel = "llama3.1",
        availableModels = listOf("llama3.1", "qwen2.5", "mistral"),
        keyPrefixHint = "No API key required"
    );

    companion object {
        fun fromId(id: String?): AiProvider = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

/**
 * Honest connection/configuration states.
 * CONNECTED is only ever set after a real, permitted network connection test succeeds.
 */
enum class ProviderConnectionStatus(val label: String) {
    NOT_CONFIGURED("Not Configured"),
    CONFIGURED("Configured (Unverified)"),
    UNAVAILABLE("Unavailable (External AI Disabled in Phase 1)"),
    CONNECTED("Connected")
}

data class ProviderTestResult(
    val status: ProviderConnectionStatus,
    val message: String,
    val testedAtIso: String? = null
)

/**
 * Clean masking & validation helper. Never returns or logs raw secrets.
 */
object ApiKeyValidator {
    fun mask(rawKey: String?): String {
        val clean = rawKey?.trim().orEmpty()
        if (clean.isEmpty()) return "Not saved"
        if (clean.length <= 8) return "••••••••"
        return "${clean.take(4)}••••••••${clean.takeLast(4)}"
    }

    fun validateFormat(provider: AiProvider, rawKey: String): String? {
        if (!provider.requiresApiKey) return null
        val clean = rawKey.trim()
        if (clean.isEmpty()) return "API key cannot be empty."
        if (clean.contains(" ") || clean.contains("\n") || clean.contains("\r")) {
            return "API key must not contain spaces or line breaks."
        }
        if (clean.length < 16) {
            return "API key looks too short. Please check the full key."
        }
        return null
    }
}

/**
 * Modular provider adapter contract for Phase 1C+ activation.
 */
interface AiProviderAdapter {
    val provider: AiProvider
    suspend fun testConfiguration(apiKey: String?, model: String): ProviderTestResult
}

/**
 * Phase 1 safe adapter: validates local configuration ONLY without activating
 * external AI services or transmitting credentials over the network.
 */
class Phase1LocalOnlyProviderAdapter(
    override val provider: AiProvider
) : AiProviderAdapter {
    override suspend fun testConfiguration(apiKey: String?, model: String): ProviderTestResult {
        if (provider.requiresApiKey) {
            val validationError = ApiKeyValidator.validateFormat(provider, apiKey.orEmpty())
            if (validationError != null) {
                return ProviderTestResult(
                    status = ProviderConnectionStatus.NOT_CONFIGURED,
                    message = validationError
                )
            }
        }
        return ProviderTestResult(
            status = ProviderConnectionStatus.UNAVAILABLE,
            message = "Local format check passed for ${provider.displayName} (model: $model). " +
                "External AI connections are disabled in Phase 1, so this key has not been sent " +
                "or verified against ${provider.displayName} servers."
        )
    }
}

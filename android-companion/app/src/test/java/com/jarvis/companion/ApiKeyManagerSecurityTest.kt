package com.jarvis.companion

import com.jarvis.companion.data.AiProvider
import com.jarvis.companion.data.ApiKeyValidator
import com.jarvis.companion.data.Phase1LocalOnlyProviderAdapter
import com.jarvis.companion.data.ProviderConnectionStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiKeyManagerSecurityTest {

    @Test
    fun maskNeverExposesPlaintextKey() {
        val sample = "AIzaSyExampleFakeKeyForUnitTest9876"
        val masked = ApiKeyValidator.mask(sample)
        assertNotEquals(sample, masked)
        assertTrue(masked.startsWith("AIza"))
        assertTrue(masked.endsWith("9876"))
        assertTrue(masked.contains("••••••••"))
        assertFalse(masked.contains("ExampleFakeKey"))
    }

    @Test
    fun maskHandlesBlankAndShortValues() {
        assertEquals("Not saved", ApiKeyValidator.mask(""))
        assertEquals("Not saved", ApiKeyValidator.mask(null))
        assertEquals("••••••••", ApiKeyValidator.mask("short1"))
    }

    @Test
    fun validateFormatRejectsInvalidKeys() {
        assertNotNull(ApiKeyValidator.validateFormat(AiProvider.GEMINI, ""))
        assertNotNull(ApiKeyValidator.validateFormat(AiProvider.GEMINI, "short"))
        assertNotNull(ApiKeyValidator.validateFormat(AiProvider.GEMINI, "AIzaSyContains Space In Key"))
        assertNull(ApiKeyValidator.validateFormat(AiProvider.GEMINI, "AIzaSyValidSyntheticTestKey123456"))
        // Local Ollama does not require a key
        assertNull(ApiKeyValidator.validateFormat(AiProvider.OLLAMA, ""))
    }

    @Test
    fun phase1AdapterNeverClaimsConnectedWithoutLiveTest() = runBlocking {
        val adapter = Phase1LocalOnlyProviderAdapter(AiProvider.GEMINI)
        val result = adapter.testConfiguration("AIzaSyValidSyntheticTestKey123456", "gemini-3.5-flash-lite")
        assertEquals(ProviderConnectionStatus.UNAVAILABLE, result.status)
        assertTrue(result.message.contains("No external AI call was made"))
    }

    @Test
    fun phase1AdapterReportsNotConfiguredOnInvalidKey() = runBlocking {
        val adapter = Phase1LocalOnlyProviderAdapter(AiProvider.OPENAI)
        val result = adapter.testConfiguration("bad", "gpt-4o-mini")
        assertEquals(ProviderConnectionStatus.NOT_CONFIGURED, result.status)
    }

    @Test
    fun providersHaveDistinctIdsAndNonEmptyModels() {
        val ids = AiProvider.entries.map { it.id }.toSet()
        assertEquals(AiProvider.entries.size, ids.size)
        AiProvider.entries.forEach { provider ->
            assertTrue(provider.availableModels.contains(provider.defaultModel))
        }
    }
}

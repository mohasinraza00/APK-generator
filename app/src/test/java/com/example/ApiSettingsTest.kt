package com.example

import com.example.data.local.SecurePreferences
import com.example.ui.viewmodel.ApiKeysUiState
import com.example.ui.viewmodel.ApiKeysViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiSettingsTest {

    @Test
    fun portalUrlsAreVerifiedHttpsEndpoints() {
        assertEquals("https://github.com/settings/tokens", ApiKeysViewModel.GITHUB_TOKENS_URL)
        assertEquals("https://aistudio.google.com/api-keys", ApiKeysViewModel.GEMINI_KEYS_URL)
        assertEquals("https://console.groq.com/keys", ApiKeysViewModel.GROQ_KEYS_URL)
        assertEquals("https://docs.appetize.io/account/api-tokens", ApiKeysViewModel.APPETIZE_TOKENS_URL)

        listOf(
            ApiKeysViewModel.GITHUB_TOKENS_URL,
            ApiKeysViewModel.GEMINI_KEYS_URL,
            ApiKeysViewModel.GROQ_KEYS_URL,
            ApiKeysViewModel.APPETIZE_TOKENS_URL
        ).forEach { url ->
            assertTrue("Expected https URL: $url", url.startsWith("https://"))
        }
    }

    @Test
    fun defaultUiStateSupportsAllFourKeysWithGeminiDefault() {
        val state = ApiKeysUiState()
        assertEquals(SecurePreferences.AI_ENGINE_GEMINI, state.selectedAiEngine)
        assertFalse(state.tokenConnected)
        assertFalse(state.geminiConfigured)
        assertFalse(state.groqConfigured)
        assertFalse(state.appetizeConfigured)
        assertFalse(state.isVerifying)
        assertFalse(state.isVerifyingGemini)
        assertFalse(state.isVerifyingGroq)
        assertFalse(state.isVerifyingAppetize)
    }

    @Test
    fun engineConstantsMatchExpectedValues() {
        assertEquals("gemini", SecurePreferences.AI_ENGINE_GEMINI)
        assertEquals("groq", SecurePreferences.AI_ENGINE_GROQ)
        assertTrue(SecurePreferences.DEFAULT_GROQ_MODEL.isNotBlank())
    }
}

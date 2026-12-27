package com.example.ui.viewmodel

import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.SecurePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ApiKeysUiState(
    val tokenInput: String = "",
    val tokenConnected: Boolean = false,
    val githubUsername: String = "",
    val isVerifying: Boolean = false,
    val defaultRepoPrivate: Boolean = true,
    val selectedAiEngine: String = SecurePreferences.AI_ENGINE_GEMINI,
    val geminiKeyInput: String = "",
    val geminiConfigured: Boolean = false,
    val isVerifyingGemini: Boolean = false,
    val groqKeyInput: String = "",
    val groqConfigured: Boolean = false,
    val isVerifyingGroq: Boolean = false,
    val appetizeTokenInput: String = "",
    val appetizeConfigured: Boolean = false,
    val isVerifyingAppetize: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null
)

class ApiKeysViewModel(private val container: AppContainer) : ViewModel() {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<ApiKeysUiState> = _uiState.asStateFlow()

    private fun loadInitialState(): ApiKeysUiState {
        val prefs = container.securePreferences
        val existingToken = prefs.getGithubToken()
        val existingGemini = prefs.getGeminiApiKey()
        val existingGroq = prefs.getGroqApiKey()
        val existingAppetize = prefs.getAppetizeToken()
        return ApiKeysUiState(
            tokenInput = existingToken,
            tokenConnected = existingToken.isNotBlank(),
            githubUsername = prefs.getGithubUser(),
            defaultRepoPrivate = prefs.isDefaultRepoPrivate(),
            selectedAiEngine = prefs.getAiFixerEngine(),
            geminiKeyInput = existingGemini,
            geminiConfigured = existingGemini.isNotBlank(),
            groqKeyInput = existingGroq,
            groqConfigured = existingGroq.isNotBlank(),
            appetizeTokenInput = existingAppetize,
            appetizeConfigured = existingAppetize.isNotBlank()
        )
    }

    fun updateTokenInput(value: String) {
        _uiState.update { it.copy(tokenInput = value, errorMessage = null) }
    }

    fun updateGeminiKeyInput(value: String) {
        _uiState.update { it.copy(geminiKeyInput = value, errorMessage = null) }
    }

    fun updateGroqKeyInput(value: String) {
        _uiState.update { it.copy(groqKeyInput = value, errorMessage = null) }
    }

    fun updateAppetizeTokenInput(value: String) {
        _uiState.update { it.copy(appetizeTokenInput = value, errorMessage = null) }
    }

    fun selectAiEngine(engine: String) {
        val normalized = if (engine == SecurePreferences.AI_ENGINE_GROQ) {
            SecurePreferences.AI_ENGINE_GROQ
        } else {
            SecurePreferences.AI_ENGINE_GEMINI
        }
        container.securePreferences.setAiFixerEngine(normalized)
        _uiState.update {
            it.copy(
                selectedAiEngine = normalized,
                errorMessage = null,
                infoMessage = null
            )
        }
    }

    fun updateDefaultRepoPrivate(isPrivate: Boolean) {
        container.securePreferences.setDefaultRepoPrivate(isPrivate)
        _uiState.update { it.copy(defaultRepoPrivate = isPrivate) }
    }

    fun showTransientError(message: String) {
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    fun verifyAndSaveGitHubToken() {
        val candidate = _uiState.value.tokenInput.trim()
        if (candidate.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter your GitHub Personal Access Token.") }
            return
        }
        val prefs = container.securePreferences
        val previousToken = prefs.getGithubToken()
        val previousUser = prefs.getGithubUser()

        viewModelScope.launch {
            _uiState.update { it.copy(isVerifying = true, errorMessage = null, infoMessage = null) }
            // Temporarily store so OkHttp interceptor sends the new token for verification.
            prefs.setGithubToken(candidate)
            val result = container.gitHubClient.verifyToken()
            result.onSuccess { user ->
                prefs.setGithubUser(user.login, user.avatarUrl.orEmpty())
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        tokenInput = candidate,
                        tokenConnected = true,
                        githubUsername = user.login,
                        infoMessage = "GitHub connected as @${user.login}."
                    )
                }
            }.onFailure { err ->
                if (previousToken.isNotBlank()) {
                    prefs.setGithubToken(previousToken)
                    prefs.setGithubUser(previousUser, "")
                } else {
                    prefs.clearGithubToken()
                }
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        tokenConnected = previousToken.isNotBlank(),
                        githubUsername = if (previousToken.isNotBlank()) previousUser else "",
                        errorMessage = err.message ?: "Invalid GitHub token. Check scopes (repo, workflow) and try again."
                    )
                }
            }
        }
    }

    fun clearGitHubToken() {
        container.securePreferences.clearGithubToken()
        _uiState.update {
            it.copy(
                tokenInput = "",
                tokenConnected = false,
                githubUsername = "",
                errorMessage = null,
                infoMessage = "GitHub token removed from this device."
            )
        }
    }

    fun verifyAndSaveGeminiKey() {
        val candidate = _uiState.value.geminiKeyInput.trim()
        if (candidate.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter your Gemini API key.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isVerifyingGemini = true, errorMessage = null, infoMessage = null) }
            val result = withContext(Dispatchers.IO) { verifyGeminiKeyRemote(candidate) }
            result.onSuccess {
                container.securePreferences.setGeminiApiKey(candidate)
                _uiState.update {
                    it.copy(
                        isVerifyingGemini = false,
                        geminiKeyInput = candidate,
                        geminiConfigured = true,
                        infoMessage = "Gemini API key verified and saved securely."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isVerifyingGemini = false,
                        errorMessage = err.message ?: "Could not verify Gemini API key."
                    )
                }
            }
        }
    }

    fun clearGeminiApiKey() {
        container.securePreferences.clearGeminiApiKey()
        _uiState.update {
            it.copy(
                geminiKeyInput = "",
                geminiConfigured = false,
                errorMessage = null,
                infoMessage = "Gemini API key removed."
            )
        }
    }

    fun verifyAndSaveGroqKey() {
        val candidate = _uiState.value.groqKeyInput.trim()
        if (candidate.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter your Groq API key.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isVerifyingGroq = true, errorMessage = null, infoMessage = null) }
            val result = withContext(Dispatchers.IO) { verifyGroqKeyRemote(candidate) }
            result.onSuccess {
                container.securePreferences.setGroqApiKey(candidate)
                _uiState.update {
                    it.copy(
                        isVerifyingGroq = false,
                        groqKeyInput = candidate,
                        groqConfigured = true,
                        infoMessage = "Groq API key verified and saved securely."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isVerifyingGroq = false,
                        errorMessage = err.message ?: "Could not verify Groq API key."
                    )
                }
            }
        }
    }

    fun clearGroqApiKey() {
        container.securePreferences.clearGroqApiKey()
        _uiState.update {
            it.copy(
                groqKeyInput = "",
                groqConfigured = false,
                errorMessage = null,
                infoMessage = "Groq API key removed."
            )
        }
    }

    fun verifyAndSaveAppetizeToken() {
        val candidate = _uiState.value.appetizeTokenInput.trim()
        if (candidate.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter your Appetize API token.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isVerifyingAppetize = true, errorMessage = null, infoMessage = null) }
            val result = withContext(Dispatchers.IO) { verifyAppetizeTokenRemote(candidate) }
            result.onSuccess {
                container.securePreferences.setAppetizeToken(candidate)
                _uiState.update {
                    it.copy(
                        isVerifyingAppetize = false,
                        appetizeTokenInput = candidate,
                        appetizeConfigured = true,
                        infoMessage = "Appetize API token verified and saved securely."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isVerifyingAppetize = false,
                        errorMessage = err.message ?: "Could not verify Appetize API token."
                    )
                }
            }
        }
    }

    fun clearAppetizeToken() {
        container.securePreferences.clearAppetizeToken()
        _uiState.update {
            it.copy(
                appetizeTokenInput = "",
                appetizeConfigured = false,
                errorMessage = null,
                infoMessage = "Appetize API token removed."
            )
        }
    }

    private fun verifyGeminiKeyRemote(apiKey: String): Result<Unit> = runCatching {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models")
            .header("x-goog-api-key", apiKey)
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException(
                    when (resp.code) {
                        400, 401, 403 -> "Invalid Gemini API key. Check the key from Google AI Studio and try again."
                        429 -> "Gemini rate limit reached. Key looks active, please retry in a moment."
                        else -> "Gemini verification failed (HTTP ${resp.code})."
                    }
                )
            }
        }
    }

    private fun verifyGroqKeyRemote(apiKey: String): Result<Unit> = runCatching {
        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/models")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException(
                    when (resp.code) {
                        401, 403 -> "Invalid Groq API key. Check the key from Groq Console and try again."
                        429 -> "Groq rate limit reached. Please retry in a moment."
                        else -> "Groq verification failed (HTTP ${resp.code})."
                    }
                )
            }
        }
    }

    private fun verifyAppetizeTokenRemote(token: String): Result<Unit> = runCatching {
        val basicAuth = Base64.encodeToString("$token:".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val request = Request.Builder()
            .url("https://api.appetize.io/v1/apps")
            .header("Authorization", "Basic $basicAuth")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException(
                    when (resp.code) {
                        401, 403 -> "Invalid Appetize API token. Copy the token from Organization -> API Tokens."
                        else -> "Appetize verification failed (HTTP ${resp.code})."
                    }
                )
            }
        }
    }

    companion object {
        const val GITHUB_TOKENS_URL = "https://github.com/settings/tokens"
        const val GEMINI_KEYS_URL = "https://aistudio.google.com/api-keys"
        const val GROQ_KEYS_URL = "https://console.groq.com/keys"
        const val APPETIZE_TOKENS_URL = "https://docs.appetize.io/account/api-tokens"
    }
}

package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StoredKeystore(
    val keystoreBytes: ByteArray,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String
)

class SecurePreferences(context: Context) {

    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private val _tokenPresent = MutableStateFlow(getGithubToken().isNotBlank())
    val tokenPresent: StateFlow<Boolean> = _tokenPresent.asStateFlow()

    private val _githubUsername = MutableStateFlow(prefs.getString(KEY_GITHUB_USER, "").orEmpty())
    val githubUsername: StateFlow<String> = _githubUsername.asStateFlow()

    private val _geminiConfigured = MutableStateFlow(getGeminiApiKey().isNotBlank())
    val geminiConfigured: StateFlow<Boolean> = _geminiConfigured.asStateFlow()

    private val _aiFixerConfigured = MutableStateFlow(isAnyAiFixerConfigured())
    val aiFixerConfigured: StateFlow<Boolean> = _aiFixerConfigured.asStateFlow()

    private val _groqConfigured = MutableStateFlow(getGroqApiKey().isNotBlank())
    val groqConfigured: StateFlow<Boolean> = _groqConfigured.asStateFlow()

    private val _appetizeConfigured = MutableStateFlow(getAppetizeToken().isNotBlank())
    val appetizeConfigured: StateFlow<Boolean> = _appetizeConfigured.asStateFlow()

    private val _aiFixerEngine = MutableStateFlow(getAiFixerEngine())
    val aiFixerEngine: StateFlow<String> = _aiFixerEngine.asStateFlow()

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback on unusual emulator environments without hardware keystore support
            context.getSharedPreferences(FILE_NAME_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    fun getGithubToken(): String = prefs.getString(KEY_GITHUB_TOKEN, "").orEmpty().trim()

    fun setGithubToken(token: String) {
        val cleaned = token.trim()
        prefs.edit { putString(KEY_GITHUB_TOKEN, cleaned) }
        _tokenPresent.value = cleaned.isNotBlank()
    }

    fun clearGithubToken() {
        prefs.edit {
            remove(KEY_GITHUB_TOKEN)
            remove(KEY_GITHUB_USER)
            remove(KEY_GITHUB_AVATAR)
        }
        _tokenPresent.value = false
        _githubUsername.value = ""
    }

    fun getGithubUser(): String = prefs.getString(KEY_GITHUB_USER, "").orEmpty()

    fun setGithubUser(username: String, avatarUrl: String) {
        prefs.edit {
            putString(KEY_GITHUB_USER, username)
            putString(KEY_GITHUB_AVATAR, avatarUrl)
        }
        _githubUsername.value = username
    }

    fun getGeminiApiKey(): String = prefs.getString(KEY_GEMINI_API_KEY, "").orEmpty().trim()

    fun setGeminiApiKey(apiKey: String) {
        val cleaned = apiKey.trim()
        prefs.edit { putString(KEY_GEMINI_API_KEY, cleaned) }
        _geminiConfigured.value = cleaned.isNotBlank()
        _aiFixerConfigured.value = isAnyAiFixerConfigured()
    }

    fun clearGeminiApiKey() {
        prefs.edit { remove(KEY_GEMINI_API_KEY) }
        _geminiConfigured.value = false
        _aiFixerConfigured.value = isAnyAiFixerConfigured()
    }

    fun getGroqApiKey(): String = prefs.getString(KEY_GROQ_API_KEY, "").orEmpty().trim()

    fun setGroqApiKey(apiKey: String) {
        val cleaned = apiKey.trim()
        prefs.edit { putString(KEY_GROQ_API_KEY, cleaned) }
        _groqConfigured.value = cleaned.isNotBlank()
        _aiFixerConfigured.value = isAnyAiFixerConfigured()
    }

    fun clearGroqApiKey() {
        prefs.edit { remove(KEY_GROQ_API_KEY) }
        _groqConfigured.value = false
        _aiFixerConfigured.value = isAnyAiFixerConfigured()
    }

    fun getAppetizeToken(): String = prefs.getString(KEY_APPETIZE_TOKEN, "").orEmpty().trim()

    fun setAppetizeToken(token: String) {
        val cleaned = token.trim()
        prefs.edit { putString(KEY_APPETIZE_TOKEN, cleaned) }
        _appetizeConfigured.value = cleaned.isNotBlank()
    }

    fun clearAppetizeToken() {
        prefs.edit { remove(KEY_APPETIZE_TOKEN) }
        _appetizeConfigured.value = false
    }

    fun getAiFixerEngine(): String =
        prefs.getString(KEY_AI_FIXER_ENGINE, AI_ENGINE_GEMINI).orEmpty()
            .takeIf { it == AI_ENGINE_GEMINI || it == AI_ENGINE_GROQ }
            ?: AI_ENGINE_GEMINI

    fun setAiFixerEngine(engine: String) {
        val normalized = if (engine == AI_ENGINE_GROQ) AI_ENGINE_GROQ else AI_ENGINE_GEMINI
        prefs.edit { putString(KEY_AI_FIXER_ENGINE, normalized) }
        _aiFixerEngine.value = normalized
    }

    fun isAnyAiFixerConfigured(): Boolean =
        getGeminiApiKey().isNotBlank() || getGroqApiKey().isNotBlank()

    fun getGeminiModel(): String {
        val stored = prefs.getString(KEY_GEMINI_MODEL, DEFAULT_GEMINI_MODEL).orEmpty().trim()
        return if (stored.isBlank() || stored in LEGACY_GEMINI_MODELS) {
            DEFAULT_GEMINI_MODEL
        } else {
            stored
        }
    }

    fun setGeminiModel(model: String) {
        prefs.edit { putString(KEY_GEMINI_MODEL, model.trim()) }
    }

    fun getGroqModel(): String {
        val stored = prefs.getString(KEY_GROQ_MODEL, DEFAULT_GROQ_MODEL).orEmpty().trim()
        return if (stored.isBlank() || stored in LEGACY_GROQ_MODELS) {
            DEFAULT_GROQ_MODEL
        } else {
            stored
        }
    }

    fun setGroqModel(model: String) {
        prefs.edit { putString(KEY_GROQ_MODEL, model) }
    }

    fun isDefaultRepoPrivate(): Boolean = prefs.getBoolean(KEY_DEFAULT_PRIVATE, true)

    fun setDefaultRepoPrivate(isPrivate: Boolean) {
        prefs.edit { putBoolean(KEY_DEFAULT_PRIVATE, isPrivate) }
    }

    fun getUpdateSource(): String = UPDATE_SOURCE_GITHUB

    fun setUpdateSource(source: String) {
        prefs.edit { putString(KEY_UPDATE_SOURCE, UPDATE_SOURCE_GITHUB) }
    }

    fun getUpdateRepo(): String {
        val saved = prefs.getString(KEY_UPDATE_REPO, DEFAULT_UPDATE_REPO).orEmpty().trim()
        return if (saved.isBlank() || saved.equals(LEGACY_UPDATE_REPO, ignoreCase = true)) {
            DEFAULT_UPDATE_REPO
        } else {
            saved
        }
    }

    fun setUpdateRepo(repo: String) {
        val cleaned = repo.trim()
        prefs.edit { putString(KEY_UPDATE_REPO, cleaned) }
    }

    fun isAutoUpdateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPDATE_ENABLED, true)

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_UPDATE_ENABLED, enabled) }
    }

    fun getSkippedUpdateTag(): String = prefs.getString(KEY_SKIPPED_UPDATE_TAG, "").orEmpty()

    fun setSkippedUpdateTag(tag: String) {
        prefs.edit { putString(KEY_SKIPPED_UPDATE_TAG, tag.trim()) }
    }

    fun saveProjectKeystore(projectId: Long, keystore: StoredKeystore) {
        val b64 = Base64.encodeToString(keystore.keystoreBytes, Base64.NO_WRAP)
        prefs.edit {
            putString(ksKey(projectId, "data"), b64)
            putString(ksKey(projectId, "store_pw"), keystore.storePassword)
            putString(ksKey(projectId, "alias"), keystore.keyAlias)
            putString(ksKey(projectId, "key_pw"), keystore.keyPassword)
        }
    }

    fun getProjectKeystore(projectId: Long): StoredKeystore? {
        val b64 = prefs.getString(ksKey(projectId, "data"), null) ?: return null
        val storePw = prefs.getString(ksKey(projectId, "store_pw"), null) ?: return null
        val alias = prefs.getString(ksKey(projectId, "alias"), null) ?: return null
        val keyPw = prefs.getString(ksKey(projectId, "key_pw"), null) ?: return null
        return try {
            StoredKeystore(
                keystoreBytes = Base64.decode(b64, Base64.NO_WRAP),
                storePassword = storePw,
                keyAlias = alias,
                keyPassword = keyPw
            )
        } catch (_: Exception) {
            null
        }
    }

    fun deleteProjectKeystore(projectId: Long) {
        prefs.edit {
            remove(ksKey(projectId, "data"))
            remove(ksKey(projectId, "store_pw"))
            remove(ksKey(projectId, "alias"))
            remove(ksKey(projectId, "key_pw"))
        }
    }

    fun getOrCreateApkSignerPassword(): String {
        val existing = prefs.getString(KEY_APK_SIGNER_PW, null)
        if (!existing.isNullOrBlank()) return existing
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val random = java.security.SecureRandom()
        val generated = buildString(24) {
            repeat(24) { append(chars[random.nextInt(chars.length)]) }
        }
        prefs.edit { putString(KEY_APK_SIGNER_PW, generated) }
        return generated
    }

    fun getLinkedFolderUri(): String = prefs.getString(KEY_LINKED_FOLDER_URI, "").orEmpty()

    fun setLinkedFolderUri(uriString: String) {
        prefs.edit { putString(KEY_LINKED_FOLDER_URI, uriString.trim()) }
    }

    fun getDefaultBuildOptions(): com.example.core.BuildOptimizationConfig =
        com.example.core.BuildOptimizationConfig(
            autoHealEnabled = prefs.getBoolean(KEY_AUTO_HEAL_ENABLED, true),
            r8MinifyEnabled = prefs.getBoolean(KEY_R8_MINIFY_ENABLED, false),
            r8ShrinkResources = prefs.getBoolean(KEY_R8_SHRINK_RESOURCES, false),
            r8SafeCompatMode = prefs.getBoolean(KEY_R8_SAFE_COMPAT, true)
        )

    fun saveDefaultBuildOptions(config: com.example.core.BuildOptimizationConfig) {
        prefs.edit {
            putBoolean(KEY_AUTO_HEAL_ENABLED, config.autoHealEnabled)
            putBoolean(KEY_R8_MINIFY_ENABLED, config.r8MinifyEnabled)
            putBoolean(KEY_R8_SHRINK_RESOURCES, config.effectiveShrinkResources)
            putBoolean(KEY_R8_SAFE_COMPAT, config.r8SafeCompatMode)
        }
    }

    fun saveProjectBuildOptions(projectId: Long, config: com.example.core.BuildOptimizationConfig) {
        prefs.edit {
            putBoolean(optKey(projectId, "auto_heal"), config.autoHealEnabled)
            putBoolean(optKey(projectId, "r8_minify"), config.r8MinifyEnabled)
            putBoolean(optKey(projectId, "r8_shrink_res"), config.effectiveShrinkResources)
            putBoolean(optKey(projectId, "r8_safe_compat"), config.r8SafeCompatMode)
        }
    }

    fun getProjectBuildOptions(projectId: Long): com.example.core.BuildOptimizationConfig {
        val fallback = getDefaultBuildOptions()
        return com.example.core.BuildOptimizationConfig(
            autoHealEnabled = prefs.getBoolean(optKey(projectId, "auto_heal"), fallback.autoHealEnabled),
            r8MinifyEnabled = prefs.getBoolean(optKey(projectId, "r8_minify"), fallback.r8MinifyEnabled),
            r8ShrinkResources = prefs.getBoolean(optKey(projectId, "r8_shrink_res"), fallback.r8ShrinkResources),
            r8SafeCompatMode = prefs.getBoolean(optKey(projectId, "r8_safe_compat"), fallback.r8SafeCompatMode)
        )
    }

    fun hasAutoHealedRun(runId: Long): Boolean {
        if (runId <= 0L) return false
        return runId.toString() in getCsvSet(KEY_AUTO_HEALED_RUN_IDS)
    }

    fun markRunAutoHealed(runId: Long) {
        if (runId <= 0L) return
        val updated = (getCsvSet(KEY_AUTO_HEALED_RUN_IDS) + runId.toString()).toList().takeLast(60)
        prefs.edit { putString(KEY_AUTO_HEALED_RUN_IDS, updated.joinToString(",")) }
    }

    fun isAutoHealRetryBuild(buildId: Long): Boolean {
        if (buildId <= 0L) return false
        return buildId.toString() in getCsvSet(KEY_AUTO_HEAL_RETRY_BUILD_IDS)
    }

    fun markBuildAsAutoHealRetry(buildId: Long) {
        if (buildId <= 0L) return
        val updated = (getCsvSet(KEY_AUTO_HEAL_RETRY_BUILD_IDS) + buildId.toString()).toList().takeLast(60)
        prefs.edit { putString(KEY_AUTO_HEAL_RETRY_BUILD_IDS, updated.joinToString(",")) }
    }

    fun getAutoHealAttemptsForProject(projectId: Long): Int {
        if (projectId <= 0L) return 0
        return prefs.getInt(optKey(projectId, "auto_heal_attempts"), 0).coerceAtLeast(0)
    }

    fun setAutoHealAttemptsForProject(projectId: Long, count: Int) {
        if (projectId <= 0L) return
        prefs.edit { putInt(optKey(projectId, "auto_heal_attempts"), count.coerceAtLeast(0)) }
    }

    fun hasAutoHealFixSignature(projectId: Long, signature: String): Boolean {
        if (projectId <= 0L || signature.isBlank()) return false
        return signature in getCsvSet(optKey(projectId, "auto_heal_sigs"))
    }

    fun recordAutoHealFixSignature(projectId: Long, signature: String) {
        if (projectId <= 0L || signature.isBlank()) return
        val key = optKey(projectId, "auto_heal_sigs")
        val updated = (getCsvSet(key) + signature).toList().takeLast(20)
        prefs.edit { putString(key, updated.joinToString(",")) }
    }

    fun getAutoHealHistory(projectId: Long): List<String> {
        if (projectId <= 0L) return emptyList()
        val raw = prefs.getString(optKey(projectId, "auto_heal_history"), "").orEmpty()
        return raw.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .takeLast(5)
    }

    fun recordAutoHealAttemptNote(projectId: Long, note: String) {
        if (projectId <= 0L || note.isBlank()) return
        val sanitized = note.replace('\n', ' ').replace('\r', ' ').trim().take(220)
        val updated = (getAutoHealHistory(projectId) + sanitized).takeLast(5)
        prefs.edit { putString(optKey(projectId, "auto_heal_history"), updated.joinToString("\n")) }
    }

    fun resetAutoHealCycle(projectId: Long) {
        if (projectId <= 0L) return
        prefs.edit {
            putInt(optKey(projectId, "auto_heal_attempts"), 0)
            remove(optKey(projectId, "auto_heal_sigs"))
            remove(optKey(projectId, "auto_heal_history"))
        }
    }

    private fun getCsvSet(key: String): LinkedHashSet<String> {
        val raw = prefs.getString(key, "").orEmpty()
        return raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toCollection(LinkedHashSet())
    }

    private fun optKey(projectId: Long, field: String): String = "bopt_${projectId}_$field"

    private fun ksKey(projectId: Long, field: String): String = "ks_${projectId}_$field"

    companion object {
        private const val FILE_NAME = "mohasin_secure_prefs"
        private const val FILE_NAME_FALLBACK = "mohasin_secure_prefs_fallback"
        private const val KEY_GITHUB_TOKEN = "github_token"
        private const val KEY_GITHUB_USER = "github_user"
        private const val KEY_GITHUB_AVATAR = "github_avatar"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_GROQ_API_KEY = "groq_api_key"
        private const val KEY_GROQ_MODEL = "groq_model"
        private const val KEY_APPETIZE_TOKEN = "appetize_api_token"
        private const val KEY_AI_FIXER_ENGINE = "ai_fixer_engine"
        private const val KEY_DEFAULT_PRIVATE = "default_repo_private"
        private const val KEY_UPDATE_SOURCE = "auto_update_source"
        private const val KEY_CUSTOM_UPDATE_URL = "auto_update_custom_url"
        private const val KEY_UPDATE_REPO = "auto_update_repo"
        private const val KEY_AUTO_UPDATE_ENABLED = "auto_update_enabled"
        private const val KEY_SKIPPED_UPDATE_TAG = "skipped_update_tag"
        private const val KEY_APK_SIGNER_PW = "apk_editor_signer_pw"
        private const val KEY_LINKED_FOLDER_URI = "linked_saf_folder_uri"
        private const val KEY_AUTO_HEAL_ENABLED = "opt_auto_heal_enabled"
        private const val KEY_R8_MINIFY_ENABLED = "opt_r8_minify_enabled"
        private const val KEY_R8_SHRINK_RESOURCES = "opt_r8_shrink_resources"
        private const val KEY_R8_SAFE_COMPAT = "opt_r8_safe_compat"
        private const val KEY_AUTO_HEALED_RUN_IDS = "auto_healed_run_ids"
        private const val KEY_AUTO_HEAL_RETRY_BUILD_IDS = "auto_heal_retry_build_ids"
        const val AI_ENGINE_GEMINI = "gemini"
        const val AI_ENGINE_GROQ = "groq"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val DEFAULT_GROQ_MODEL = "openai/gpt-oss-120b"
        val LEGACY_GEMINI_MODELS = setOf(
            "gemini-1.5-flash",
            "gemini-1.5-pro",
            "gemini-2.0-flash",
            "gemini-2.5-flash"
        )
        val LEGACY_GROQ_MODELS = setOf(
            "llama-3.3-70b-versatile",
            "llama3-70b-8192",
            "llama3-8b-8192",
            "mixtral-8x7b-32768"
        )
        private const val LEGACY_UPDATE_REPO = "mohasinrazabd88-1/APK-builder"
        const val DEFAULT_UPDATE_REPO = "mohasinraza00/APK-generator"
        const val DEFAULT_GITHUB_RELEASES_LATEST_URL = "https://github.com/mohasinraza00/APK-generator/releases/latest"
        const val UPDATE_SOURCE_GITHUB = "github"
    }
}

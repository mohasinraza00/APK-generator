package com.example.directpush

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Isolated encrypted storage used exclusively by the standalone Direct GitHub Push tool.
 * Completely separate from the app's main SecurePreferences.
 */
class DirectPushStorage(context: Context) {

    private val prefs: SharedPreferences = createPrefs(context.applicationContext)

    private fun createPrefs(appContext: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            appContext.getSharedPreferences(PREFS_FALLBACK_NAME, Context.MODE_PRIVATE)
        }
    }

    fun getToken(): String = prefs.getString(KEY_TOKEN, "").orEmpty().trim()

    fun saveToken(token: String) {
        prefs.edit { putString(KEY_TOKEN, token.trim()) }
    }

    fun getUsername(): String = prefs.getString(KEY_USERNAME, "").orEmpty().trim()

    fun saveUsername(username: String) {
        prefs.edit { putString(KEY_USERNAME, username.trim()) }
    }

    fun getLastRepoFullName(): String = prefs.getString(KEY_LAST_REPO, "").orEmpty().trim()

    fun saveLastRepoFullName(fullName: String) {
        prefs.edit { putString(KEY_LAST_REPO, fullName.trim()) }
    }

    fun clearCredentials() {
        prefs.edit {
            remove(KEY_TOKEN)
            remove(KEY_USERNAME)
            remove(KEY_LAST_REPO)
        }
    }

    companion object {
        private const val PREFS_NAME = "direct_github_push_prefs"
        private const val PREFS_FALLBACK_NAME = "direct_github_push_prefs_fallback"
        private const val KEY_TOKEN = "dp_github_token"
        private const val KEY_USERNAME = "dp_github_username"
        private const val KEY_LAST_REPO = "dp_last_repo"
    }
}

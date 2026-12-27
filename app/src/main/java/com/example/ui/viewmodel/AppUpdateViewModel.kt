package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.BuildConfig
import com.example.core.AppUpdateHelper
import com.example.core.CustomUpdateInfo
import com.example.data.local.SecurePreferences
import com.example.data.remote.GitHubReleaseAsset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val showDialog: Boolean = false,
    val customUpdate: CustomUpdateInfo? = null,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadSpeedBytesPerSec: Long = 0L,
    val downloadedFile: File? = null,
    val needsInstallPermission: Boolean = false,
    val dialogError: String? = null,
    val autoUpdateEnabled: Boolean = true,
    val statusMessage: String? = null,
    val statusIsError: Boolean = false,
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val currentVersionCode: Int = BuildConfig.VERSION_CODE
) {
    val downloadProgress: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null

    val hasDirectDownload: Boolean
        get() = customUpdate != null && AppUpdateHelper.isValidHttpUrl(customUpdate.apkUrl)

    val browserUrl: String
        get() = customUpdate?.apkUrl.orEmpty()

    val skipKey: String
        get() = customUpdate?.let { "github:${it.versionName}" }.orEmpty()

    val updateTagForFile: String
        get() = customUpdate?.let { "github_${it.versionName}" }.orEmpty()
}

class AppUpdateViewModel(private val container: AppContainer) : ViewModel() {

    private val prefs = container.securePreferences
    private var autoCheckDone = false
    private var downloadJob: Job? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cache(null)
            .build()
    }

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(autoUpdateEnabled = container.securePreferences.isAutoUpdateEnabled())
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.setAutoUpdateEnabled(enabled)
        _uiState.update { it.copy(autoUpdateEnabled = enabled) }
    }

    fun autoCheckOnLaunch() {
        if (autoCheckDone) return
        autoCheckDone = true
        if (!prefs.isAutoUpdateEnabled()) return
        checkForUpdates(manual = false)
    }

    fun reopenUpdateDialogIfAvailable() {
        val state = _uiState.value
        if (state.customUpdate != null &&
            AppUpdateHelper.isUpdateNewer(state.customUpdate, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
        ) {
            _uiState.update { it.copy(showDialog = true, dialogError = null) }
        } else {
            checkForUpdates(manual = true)
        }
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (_uiState.value.isChecking || _uiState.value.isDownloading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isChecking = true,
                    dialogError = null,
                    statusMessage = if (manual) "Checking GitHub Releases…" else it.statusMessage,
                    statusIsError = false
                )
            }

            val result = fetchGitHubReleaseUpdate()
            result.onSuccess { info ->
                val isNewer = AppUpdateHelper.isUpdateNewer(
                    info,
                    BuildConfig.VERSION_CODE,
                    BuildConfig.VERSION_NAME
                )
                val skipKey = "github:${info.versionName}"
                if (!isNewer) {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            customUpdate = info,
                            statusMessage = "You are on the latest version (v${BuildConfig.VERSION_NAME})",
                            statusIsError = false
                        )
                    }
                    return@onSuccess
                }
                if (!manual && skipKey == prefs.getSkippedUpdateTag()) {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            customUpdate = info,
                            statusMessage = "Update available: v${info.versionName} (GitHub Releases)",
                            statusIsError = false
                        )
                    }
                    return@onSuccess
                }

                val tagForFile = "github_${info.versionName}"
                val cachedApk = AppUpdateHelper.getUpdateApkFile(container.appContext, tagForFile)
                val alreadyDownloaded = cachedApk.exists() && cachedApk.length() > 0L

                _uiState.update {
                    it.copy(
                        isChecking = false,
                        showDialog = true,
                        customUpdate = info,
                        downloadedFile = if (alreadyDownloaded) cachedApk else null,
                        needsInstallPermission = false,
                        dialogError = null,
                        statusMessage = "Update available: v${info.versionName} (GitHub Releases)",
                        statusIsError = false
                    )
                }
            }.onFailure { err ->
                val detail = err.message?.takeIf { it.isNotBlank() } ?: "Network error"
                _uiState.update {
                    it.copy(
                        isChecking = false,
                        statusMessage = if (manual) {
                            "Could not check GitHub updates ($detail). Tap to retry."
                        } else {
                            it.statusMessage
                        },
                        statusIsError = manual
                    )
                }
            }
        }
    }

    private suspend fun fetchGitHubReleaseUpdate(): Result<CustomUpdateInfo> = runCatching {
        val repoSlug = AppUpdateHelper.parseRepoSlug(prefs.getUpdateRepo())
            ?: AppUpdateHelper.parseRepoSlug(SecurePreferences.DEFAULT_UPDATE_REPO)
            ?: error("Invalid GitHub repository")
        val (owner, repo) = repoSlug

        // 1. Public GitHub Releases API (no token required, avoids stale token 401 on public repos)
        val publicResult = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("https://api.github.com/repos/$owner/$repo/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", APP_USER_AGENT)
                    .cacheControl(CacheControl.Builder().noStore().build())
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val tag = obj.optString("tag_name").trim()
                    val notes = obj.optString("body").trim()
                    val assetsArr = obj.optJSONArray("assets")
                    val assets = buildList {
                        if (assetsArr != null) {
                            for (i in 0 until assetsArr.length()) {
                                val a = assetsArr.optJSONObject(i) ?: continue
                                add(
                                    GitHubReleaseAsset(
                                        id = a.optLong("id"),
                                        name = a.optString("name"),
                                        size = a.optLong("size"),
                                        contentType = a.optString("content_type"),
                                        url = a.optString("url"),
                                        browserDownloadUrl = a.optString("browser_download_url")
                                    )
                                )
                            }
                        }
                    }
                    val bestApk = AppUpdateHelper.selectBestApkAsset(assets)
                        ?: error("No APK asset in latest release")
                    val apkUrl = bestApk.browserDownloadUrl.takeIf { AppUpdateHelper.isValidHttpUrl(it) }
                        ?: bestApk.url.takeIf { AppUpdateHelper.isValidHttpUrl(it) }
                        ?: error("No APK download link in latest release")
                    CustomUpdateInfo(
                        versionCode = 0,
                        versionName = tag.removePrefix("v").removePrefix("V").ifBlank { "latest" },
                        notes = notes.ifBlank { "Latest APK from GitHub Releases (${bestApk.name})." },
                        apkUrl = apkUrl,
                        sizeBytes = bestApk.size.coerceAtLeast(0L),
                        sourceLabel = "GitHub Releases"
                    )
                }
            }
        }
        publicResult.getOrNull()?.let { return@runCatching it }

        // 2. Fallback to authenticated GitHub API for private repositories
        if (prefs.getGithubToken().isNotBlank()) {
            val authRelease = container.gitHubClient.getLatestRelease(owner, repo).getOrNull()
            if (authRelease != null) {
                val bestApk = AppUpdateHelper.selectBestApkAsset(authRelease.assets)
                val apkUrl = bestApk?.url?.takeIf { AppUpdateHelper.isValidHttpUrl(it) }
                    ?: bestApk?.browserDownloadUrl?.takeIf { AppUpdateHelper.isValidHttpUrl(it) }
                if (bestApk != null && apkUrl != null) {
                    return@runCatching CustomUpdateInfo(
                        versionCode = 0,
                        versionName = authRelease.tagName.removePrefix("v").removePrefix("V").ifBlank { "latest" },
                        notes = authRelease.body?.trim().orEmpty()
                            .ifBlank { "Latest APK from GitHub Releases (${bestApk.name})." },
                        apkUrl = apkUrl,
                        sizeBytes = bestApk.size.coerceAtLeast(0L),
                        sourceLabel = "GitHub Releases"
                    )
                }
            }
        }

        throw publicResult.exceptionOrNull() ?: IllegalStateException("No GitHub release found")
    }

    fun startDownloadAndInstall() {
        val state = _uiState.value
        val existingFile = state.downloadedFile
        if (existingFile != null && existingFile.exists() && existingFile.length() > 0L) {
            triggerInstall(existingFile)
            return
        }

        val info = state.customUpdate ?: return
        if (!AppUpdateHelper.isValidHttpUrl(info.apkUrl)) {
            _uiState.update { it.copy(dialogError = "Invalid APK download URL.") }
            return
        }

        val targetFile = AppUpdateHelper.getUpdateApkFile(container.appContext, state.updateTagForFile)
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    downloadSpeedBytesPerSec = 0L,
                    dialogError = null,
                    needsInstallPermission = false
                )
            }
            AppUpdateHelper.cleanupOldUpdates(container.appContext, keepFileName = targetFile.name)

            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val isGitHubApiAsset = info.apkUrl.startsWith("https://api.github.com/", ignoreCase = true)
                    val ghToken = prefs.getGithubToken()
                    val request = Request.Builder()
                        .url(info.apkUrl)
                        .cacheControl(CacheControl.Builder().noStore().build())
                        .header("User-Agent", APP_USER_AGENT)
                        .apply {
                            if (isGitHubApiAsset) {
                                header("Accept", "application/octet-stream")
                                if (ghToken.isNotBlank()) header("Authorization", "Bearer $ghToken")
                            }
                        }
                        .get()
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("Download failed (HTTP ${response.code}).")
                        }
                        val contentType = response.header("Content-Type").orEmpty().lowercase()
                        if (contentType.startsWith("text/html")) {
                            error("GitHub returned a webpage instead of the APK. Tap Browser to download.")
                        }
                        val body = response.body ?: error("Empty download response.")
                        val serverLength = body.contentLength().coerceAtLeast(0L)
                        val contentLength = if (serverLength > 0L) serverLength else info.sizeBytes.coerceAtLeast(0L)
                        var copied = 0L
                        var lastReported = 0L
                        val startMs = System.currentTimeMillis()
                        var lastSampleMs = startMs
                        var lastSampleBytes = 0L

                        partFile.parentFile?.mkdirs()
                        if (partFile.exists()) partFile.delete()

                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                while (true) {
                                    kotlinx.coroutines.currentCoroutineContext().let { ctx ->
                                        if (!ctx[Job]!!.isActive) throw CancellationException("Cancelled")
                                    }
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    output.write(buffer, 0, read)
                                    copied += read
                                    val nowMs = System.currentTimeMillis()
                                    if (copied - lastReported >= 64 * 1024L ||
                                        nowMs - lastSampleMs >= 450L ||
                                        (contentLength in 1..copied)
                                    ) {
                                        val elapsedSec = ((nowMs - lastSampleMs).coerceAtLeast(1L)) / 1000.0
                                        val speed = ((copied - lastSampleBytes) / elapsedSec).toLong().coerceAtLeast(0L)
                                        lastReported = copied
                                        if (nowMs - lastSampleMs >= 450L) {
                                            lastSampleMs = nowMs
                                            lastSampleBytes = copied
                                        }
                                        _uiState.update {
                                            it.copy(
                                                downloadedBytes = copied,
                                                totalBytes = if (contentLength > 0L) contentLength else 0L,
                                                downloadSpeedBytesPerSec = speed
                                            )
                                        }
                                    }
                                }
                                output.flush()
                            }
                        }

                        if (copied <= 0L) {
                            partFile.delete()
                            error("Downloaded file is empty.")
                        }
                        if (info.sha256.isNotBlank()) {
                            val actualSha = AppUpdateHelper.computeSha256(partFile)
                            if (!actualSha.equals(info.sha256, ignoreCase = true)) {
                                partFile.delete()
                                error("Downloaded APK failed SHA-256 verification. Please retry or use Browser.")
                            }
                        }
                        if (targetFile.exists()) targetFile.delete()
                        if (!partFile.renameTo(targetFile)) {
                            partFile.copyTo(targetFile, overwrite = true)
                            partFile.delete()
                        }
                        _uiState.update {
                            it.copy(
                                downloadedBytes = copied,
                                totalBytes = if (contentLength > 0L) contentLength else copied,
                                downloadSpeedBytesPerSec = 0L
                            )
                        }
                        targetFile
                    }
                }.onFailure {
                    if (partFile.exists()) partFile.delete()
                }
            }

            if (res.exceptionOrNull() is CancellationException) {
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadSpeedBytesPerSec = 0L,
                        downloadedBytes = 0L,
                        totalBytes = 0L,
                        dialogError = "Download cancelled."
                    )
                }
                return@launch
            }

            res.onSuccess { file ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadSpeedBytesPerSec = 0L,
                        downloadedFile = file,
                        dialogError = null
                    )
                }
                triggerInstall(file)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadSpeedBytesPerSec = 0L,
                        dialogError = err.message ?: "APK download failed. You can also try Browser."
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update {
            it.copy(
                isDownloading = false,
                downloadSpeedBytesPerSec = 0L,
                downloadedBytes = 0L,
                totalBytes = 0L,
                dialogError = "Download cancelled."
            )
        }
    }

    fun installDownloadedApk() {
        val file = _uiState.value.downloadedFile ?: return
        if (!file.exists()) {
            _uiState.update { it.copy(downloadedFile = null) }
            startDownloadAndInstall()
            return
        }
        triggerInstall(file)
    }

    private fun triggerInstall(file: File) {
        val ctx = container.appContext
        if (!AppUpdateHelper.canRequestPackageInstalls(ctx)) {
            _uiState.update {
                it.copy(
                    needsInstallPermission = true,
                    dialogError = "Allow “Install unknown apps” permission first, then tap Install again."
                )
            }
            AppUpdateHelper.openInstallPermissionSettings(ctx)
            return
        }
        val launched = AppUpdateHelper.launchApkInstaller(ctx, file)
        if (!launched) {
            _uiState.update {
                it.copy(dialogError = "Could not open the installer. Try downloading the update in your browser.")
            }
        } else {
            _uiState.update { it.copy(needsInstallPermission = false, dialogError = null) }
        }
    }

    fun openReleaseInBrowser() {
        val url = _uiState.value.browserUrl
        if (AppUpdateHelper.isValidHttpUrl(url)) {
            AppUpdateHelper.openInBrowser(container.appContext, url)
        }
    }

    fun openGitHubReleaseLink() {
        val url = _uiState.value.customUpdate
            ?.takeIf { AppUpdateHelper.isValidHttpUrl(it.apkUrl) }
            ?.apkUrl
            ?: SecurePreferences.DEFAULT_GITHUB_RELEASES_LATEST_URL
        AppUpdateHelper.openInBrowser(container.appContext, url)
    }

    fun openInstallPermissionSettings() {
        AppUpdateHelper.openInstallPermissionSettings(container.appContext)
    }

    fun dismissDialog() {
        if (_uiState.value.isDownloading) return
        _uiState.update { it.copy(showDialog = false, dialogError = null) }
    }

    fun skipThisVersion() {
        val key = _uiState.value.skipKey
        if (key.isNotBlank()) {
            prefs.setSkippedUpdateTag(key)
        }
        _uiState.update { it.copy(showDialog = false, dialogError = null) }
    }

    companion object {
        private const val APP_USER_AGENT = "MohasinBuilder-Android/${BuildConfig.VERSION_NAME}"
    }
}

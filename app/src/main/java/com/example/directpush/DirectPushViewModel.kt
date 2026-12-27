package com.example.directpush

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DirectPushUiState(
    // Step 1: Isolated GitHub Token
    val tokenInput: String = "",
    val tokenVerified: Boolean = false,
    val username: String = "",
    val isVerifyingToken: Boolean = false,

    // Step 2: Repository Select or Create
    val repos: List<DirectPushRepo> = emptyList(),
    val isLoadingRepos: Boolean = false,
    val repoSearchQuery: String = "",
    val selectedRepo: DirectPushRepo? = null,
    val createMode: Boolean = false,
    val newRepoName: String = "",
    val newRepoDescription: String = "",
    val newRepoPrivate: Boolean = true,
    val isCreatingRepo: Boolean = false,

    // Step 3: Files & Push Options
    val sourceLabel: String = "",
    val sourceMode: DirectPushSourceMode = DirectPushSourceMode.ZIP,
    val pendingFiles: List<DirectPushFile> = emptyList(),
    val totalPendingBytes: Long = 0L,
    val isReadingFiles: Boolean = false,
    val branchInput: String = "main",
    val commitMessageInput: String = "Push project files for manual build",
    val skipBuildJunk: Boolean = true,
    val includeManualWorkflow: Boolean = true,

    // Live Push Progress & Result
    val phase: DirectPushPhase = DirectPushPhase.IDLE,
    val doneFiles: Int = 0,
    val totalFiles: Int = 0,
    val doneBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Double = 0.0,
    val elapsedMs: Long = 0L,
    val result: DirectPushResult? = null,

    // Feedback Messages
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val isPushing: Boolean
        get() = phase == DirectPushPhase.PUSHING_BLOBS || phase == DirectPushPhase.FINALIZING_COMMIT

    val progressFraction: Float
        get() = if (totalFiles > 0) (doneFiles.toFloat() / totalFiles.toFloat()).coerceIn(0f, 1f) else 0f

    val canPush: Boolean
        get() = tokenVerified &&
            selectedRepo != null &&
            pendingFiles.isNotEmpty() &&
            !isPushing &&
            !isReadingFiles &&
            !isCreatingRepo

    val filteredRepos: List<DirectPushRepo>
        get() {
            val q = repoSearchQuery.trim()
            if (q.isBlank()) return repos
            return repos.filter {
                it.fullName.contains(q, ignoreCase = true) ||
                    it.name.contains(q, ignoreCase = true)
            }
        }
}

/**
 * Fully independent ViewModel for Direct GitHub Push.
 * Uses only its own DirectPushStorage and DirectPushGitHubService.
 */
class DirectPushViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = DirectPushStorage(application)
    private val service = DirectPushGitHubService()

    private val _uiState = MutableStateFlow(DirectPushUiState())
    val uiState: StateFlow<DirectPushUiState> = _uiState.asStateFlow()

    private var pushJob: Job? = null
    private var timerJob: Job? = null

    init {
        val savedToken = storage.getToken()
        val savedUser = storage.getUsername()
        if (savedToken.isNotBlank()) {
            _uiState.update {
                it.copy(
                    tokenInput = savedToken,
                    tokenVerified = true,
                    username = savedUser
                )
            }
            refreshRepos(silent = true)
        }
    }

    fun updateTokenInput(value: String) {
        _uiState.update { it.copy(tokenInput = value, errorMessage = null) }
    }

    fun verifyAndSaveToken() {
        val candidate = _uiState.value.tokenInput.trim()
        if (candidate.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter a GitHub Personal Access Token.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isVerifyingToken = true,
                    phase = DirectPushPhase.VERIFYING_TOKEN,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            val verifyRes = service.verifyToken(candidate)
            verifyRes.onSuccess { login ->
                storage.saveToken(candidate)
                storage.saveUsername(login)
                _uiState.update {
                    it.copy(
                        tokenInput = candidate,
                        tokenVerified = true,
                        username = login,
                        isVerifyingToken = false,
                        phase = DirectPushPhase.IDLE,
                        infoMessage = "Connected to @$login"
                    )
                }
                refreshRepos(silent = false)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isVerifyingToken = false,
                        tokenVerified = false,
                        phase = DirectPushPhase.ERROR,
                        errorMessage = err.message ?: "Failed to verify GitHub token."
                    )
                }
            }
        }
    }

    fun clearToken() {
        storage.clearCredentials()
        _uiState.update {
            it.copy(
                tokenInput = "",
                tokenVerified = false,
                username = "",
                repos = emptyList(),
                selectedRepo = null,
                result = null,
                phase = DirectPushPhase.IDLE,
                infoMessage = "Token cleared from this standalone tool.",
                errorMessage = null
            )
        }
    }

    fun refreshRepos(silent: Boolean = false) {
        val token = storage.getToken().ifBlank { _uiState.value.tokenInput.trim() }
        if (token.isBlank()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingRepos = true,
                    errorMessage = if (silent) it.errorMessage else null
                )
            }
            val res = service.listRepositories(token)
            res.onSuccess { list ->
                val lastFullName = storage.getLastRepoFullName()
                val currentSelected = _uiState.value.selectedRepo
                val restored = currentSelected?.let { sel -> list.firstOrNull { it.fullName == sel.fullName } }
                    ?: list.firstOrNull { it.fullName == lastFullName }
                _uiState.update {
                    it.copy(
                        repos = list,
                        selectedRepo = restored ?: it.selectedRepo,
                        branchInput = restored?.defaultBranch ?: it.branchInput,
                        isLoadingRepos = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingRepos = false,
                        errorMessage = if (silent) null else (err.message ?: "Could not load repositories.")
                    )
                }
            }
        }
    }

    fun updateRepoSearch(query: String) {
        _uiState.update { it.copy(repoSearchQuery = query) }
    }

    fun setCreateMode(create: Boolean) {
        _uiState.update { it.copy(createMode = create, errorMessage = null) }
    }

    fun selectRepo(repo: DirectPushRepo) {
        storage.saveLastRepoFullName(repo.fullName)
        _uiState.update {
            it.copy(
                selectedRepo = repo,
                branchInput = repo.defaultBranch.ifBlank { "main" },
                createMode = false,
                result = null,
                errorMessage = null
            )
        }
    }

    fun updateNewRepoName(name: String) {
        _uiState.update { it.copy(newRepoName = name, errorMessage = null) }
    }

    fun updateNewRepoDescription(desc: String) {
        _uiState.update { it.copy(newRepoDescription = desc) }
    }

    fun updateNewRepoPrivate(isPrivate: Boolean) {
        _uiState.update { it.copy(newRepoPrivate = isPrivate) }
    }

    fun createNewRepository() {
        val token = storage.getToken().ifBlank { _uiState.value.tokenInput.trim() }
        if (!_uiState.value.tokenVerified || token.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Connect your GitHub token first.") }
            return
        }
        val cleaned = DirectPushHelpers.sanitizeRepoName(_uiState.value.newRepoName)
        val validationErr = DirectPushHelpers.validateRepoName(cleaned)
        if (validationErr != null) {
            _uiState.update { it.copy(errorMessage = validationErr) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCreatingRepo = true,
                    phase = DirectPushPhase.CREATING_REPO,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            val res = service.createRepository(
                token = token,
                repoName = cleaned,
                isPrivate = _uiState.value.newRepoPrivate,
                description = _uiState.value.newRepoDescription
            )
            res.onSuccess { created ->
                storage.saveLastRepoFullName(created.fullName)
                _uiState.update {
                    it.copy(
                        repos = listOf(created) + it.repos.filterNot { r -> r.fullName == created.fullName },
                        selectedRepo = created,
                        branchInput = created.defaultBranch.ifBlank { "main" },
                        newRepoName = "",
                        newRepoDescription = "",
                        createMode = false,
                        isCreatingRepo = false,
                        phase = DirectPushPhase.IDLE,
                        result = null,
                        infoMessage = "Created ${created.fullName} and selected it."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCreatingRepo = false,
                        phase = DirectPushPhase.ERROR,
                        errorMessage = err.message ?: "Failed to create repository."
                    )
                }
            }
        }
    }

    fun updateBranchInput(branch: String) {
        _uiState.update { it.copy(branchInput = branch) }
    }

    fun updateCommitMessage(message: String) {
        _uiState.update { it.copy(commitMessageInput = message) }
    }

    fun setSkipBuildJunk(skip: Boolean) {
        _uiState.update { it.copy(skipBuildJunk = skip) }
    }

    fun setIncludeManualWorkflow(include: Boolean) {
        _uiState.update { it.copy(includeManualWorkflow = include) }
    }

    fun importZip(uri: Uri) {
        loadFilesInternal(DirectPushSourceMode.ZIP) {
            DirectPushFileReader.readFromZip(
                resolver = getApplication<Application>().contentResolver,
                zipUri = uri,
                skipBuildJunk = _uiState.value.skipBuildJunk
            )
        }
    }

    fun importFolder(treeUri: Uri) {
        loadFilesInternal(DirectPushSourceMode.FOLDER) {
            DirectPushFileReader.readFromFolder(
                resolver = getApplication<Application>().contentResolver,
                treeUri = treeUri,
                skipBuildJunk = _uiState.value.skipBuildJunk
            )
        }
    }

    fun importMultipleFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        loadFilesInternal(DirectPushSourceMode.FILES) {
            DirectPushFileReader.readFromMultipleFiles(
                resolver = getApplication<Application>().contentResolver,
                uris = uris,
                skipBuildJunk = _uiState.value.skipBuildJunk
            )
        }
    }

    private fun loadFilesInternal(
        mode: DirectPushSourceMode,
        loader: suspend () -> Pair<String, List<DirectPushFile>>
    ) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isReadingFiles = true,
                    sourceMode = mode,
                    phase = DirectPushPhase.READING_FILES,
                    result = null,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            val res = runCatching { loader() }
            res.onSuccess { (label, files) ->
                if (files.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isReadingFiles = false,
                            phase = DirectPushPhase.IDLE,
                            pendingFiles = emptyList(),
                            totalPendingBytes = 0L,
                            sourceLabel = "",
                            errorMessage = "No pushable files found in selection."
                        )
                    }
                    return@onSuccess
                }
                val totalBytes = files.sumOf { it.bytes.size.toLong() }
                val suggestedRepo = if (_uiState.value.newRepoName.isBlank()) {
                    DirectPushHelpers.sanitizeRepoName(label.substringBeforeLast('.'))
                } else {
                    _uiState.value.newRepoName
                }
                _uiState.update {
                    it.copy(
                        isReadingFiles = false,
                        phase = DirectPushPhase.IDLE,
                        sourceLabel = label,
                        pendingFiles = files,
                        totalPendingBytes = totalBytes,
                        newRepoName = suggestedRepo,
                        infoMessage = "Ready: ${files.size} files (${DirectPushHelpers.formatBytes(totalBytes)})"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isReadingFiles = false,
                        phase = DirectPushPhase.ERROR,
                        errorMessage = err.message ?: "Failed to read selected files."
                    )
                }
            }
        }
    }

    fun clearSelectedFiles() {
        _uiState.update {
            it.copy(
                sourceLabel = "",
                pendingFiles = emptyList(),
                totalPendingBytes = 0L,
                result = null,
                errorMessage = null
            )
        }
    }

    fun startFastPush() {
        val snapshot = _uiState.value
        val token = storage.getToken().ifBlank { snapshot.tokenInput.trim() }
        val repo = snapshot.selectedRepo
        if (!snapshot.tokenVerified || token.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Connect your GitHub token in Step 1.") }
            return
        }
        if (repo == null) {
            _uiState.update { it.copy(errorMessage = "Select or create a repository in Step 2.") }
            return
        }
        if (snapshot.pendingFiles.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Pick a ZIP, folder, or files in Step 3.") }
            return
        }

        pushJob?.cancel()
        timerJob?.cancel()

        val startedAt = System.currentTimeMillis()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(400L)
                _uiState.update { it.copy(elapsedMs = System.currentTimeMillis() - startedAt) }
            }
        }

        pushJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    phase = DirectPushPhase.PUSHING_BLOBS,
                    doneFiles = 0,
                    totalFiles = snapshot.pendingFiles.size + if (snapshot.includeManualWorkflow) 1 else 0,
                    doneBytes = 0L,
                    totalBytes = snapshot.totalPendingBytes,
                    speedBytesPerSec = 0.0,
                    elapsedMs = 0L,
                    result = null,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            val pushRes = service.pushFilesFast(
                token = token,
                repo = repo,
                branch = snapshot.branchInput,
                commitMessage = snapshot.commitMessageInput,
                files = snapshot.pendingFiles,
                includeManualWorkflow = snapshot.includeManualWorkflow,
                onProgress = { phase, doneFiles, totalFiles, doneBytes, totalBytes, speed ->
                    _uiState.update {
                        it.copy(
                            phase = phase,
                            doneFiles = doneFiles,
                            totalFiles = totalFiles,
                            doneBytes = doneBytes,
                            totalBytes = totalBytes,
                            speedBytesPerSec = speed
                        )
                    }
                }
            )
            timerJob?.cancel()
            if (pushRes.exceptionOrNull() is CancellationException) {
                _uiState.update {
                    it.copy(
                        phase = DirectPushPhase.IDLE,
                        infoMessage = "Push cancelled."
                    )
                }
                return@launch
            }
            pushRes.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        phase = DirectPushPhase.DONE,
                        elapsedMs = result.durationMs,
                        result = result,
                        infoMessage = "Pushed ${result.filesUploaded} files in ${DirectPushHelpers.formatDuration(result.durationMs)}!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        phase = DirectPushPhase.ERROR,
                        errorMessage = err.message ?: "Push failed."
                    )
                }
            }
        }
    }

    fun cancelPush() {
        pushJob?.cancel()
        timerJob?.cancel()
        pushJob = null
        timerJob = null
        _uiState.update {
            it.copy(
                phase = DirectPushPhase.IDLE,
                infoMessage = "Push cancelled."
            )
        }
    }

    fun openUrl(url: String) {
        if (url.isBlank()) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(intent)
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    override fun onCleared() {
        pushJob?.cancel()
        timerJob?.cancel()
        super.onCleared()
    }
}

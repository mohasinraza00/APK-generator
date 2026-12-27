package com.example.ui.viewmodel

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.AppStorageManager
import com.example.core.AppUpdateHelper
import com.example.core.AutoDownloadHelper
import com.example.core.SavedArtifactRecord
import com.example.core.BuildMonitorService
import com.example.core.BuildOptimizationConfig
import com.example.core.BuildOptimizationPatcher
import com.example.core.KeystoreGenerator
import com.example.core.PendingBuildCache
import com.example.core.WorkflowTemplates
import com.example.data.local.BuildEntity
import com.example.data.local.BuildStatus
import com.example.data.local.BuildTarget
import com.example.data.local.ProjectEntity
import com.example.data.local.StoredKeystore
import com.example.data.remote.GeminiFixProposal
import com.example.data.remote.WorkflowJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BuildStatusUiState(
    val project: ProjectEntity? = null,
    val build: BuildEntity? = null,
    val buildHistory: List<BuildEntity> = emptyList(),
    val jobs: List<WorkflowJob> = emptyList(),
    val isPipelineRunning: Boolean = false,
    val isCancelling: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val pushCurrentFile: String = "",
    val pushDone: Int = 0,
    val pushTotal: Int = 0,
    val isAnalyzingWithGemini: Boolean = false,
    val geminiProposal: GeminiFixProposal? = null,
    val isApplyingGeminiFix: Boolean = false,
    val downloadInProgressKey: String? = null,
    val downloadBytesDone: Long = 0L,
    val downloadBytesTotal: Long = 0L,
    val keystoreInfo: StoredKeystore? = null,
    val geminiConfigured: Boolean = false,
    val buildOptions: BuildOptimizationConfig = BuildOptimizationConfig(),
    val buildOptionsDirty: Boolean = false,
    val isApplyingBuildOptions: Boolean = false,
    val isAutoHealing: Boolean = false,
    val isAutoDownloading: Boolean = false,
    val autoDownloadFileName: String? = null,
    val autoDownloadLocation: String? = null,
    val autoDownloadSavedUri: Uri? = null,
    val autoDownloadExtension: String? = null,
    val autoDownloadError: String? = null,
    val savedArtifacts: Map<String, SavedArtifactRecord> = emptyMap()
) {
    val downloadProgress: Float?
        get() = if (downloadBytesTotal > 0L) {
            (downloadBytesDone.toFloat() / downloadBytesTotal.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

class BuildStatusViewModel(
    private val container: AppContainer,
    private val projectId: Long,
    private val initialBuildId: Long
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BuildStatusUiState(
            geminiConfigured = container.securePreferences.isAnyAiFixerConfigured(),
            keystoreInfo = container.securePreferences.getProjectKeystore(projectId),
            buildOptions = container.securePreferences.getProjectBuildOptions(projectId)
        )
    )
    val uiState: StateFlow<BuildStatusUiState> = _uiState.asStateFlow()

    private var activeBuildId: Long = initialBuildId
    private var monitorJob: Job? = null
    private var staleSyncStarted: Boolean = false
    private var isLaunchingRetry: Boolean = false
    private var pipelineStartedForId: Long = -1L
    private var autoHealCancelledInSession: Boolean = false
    private val autoDownloadedBuildIds = mutableSetOf<Long>()
    private var lastCheckedArtifactsSignature: String = ""

    init {
        observeData()
    }

    private fun observeData() {
        viewModelScope.launch {
            container.projectRepository.observeProject(projectId).collect { project ->
                _uiState.update {
                    it.copy(
                        project = project,
                        keystoreInfo = container.securePreferences.getProjectKeystore(projectId),
                        geminiConfigured = container.securePreferences.isAnyAiFixerConfigured()
                    )
                }
            }
        }
        viewModelScope.launch {
            container.projectRepository.observeBuildsForProject(projectId).collect { builds ->
                _uiState.update { it.copy(buildHistory = builds) }
                val target = if (activeBuildId > 0L) {
                    builds.firstOrNull { it.id == activeBuildId } ?: builds.firstOrNull()
                } else {
                    builds.firstOrNull()
                }
                if (target != null) {
                    activeBuildId = target.id
                    _uiState.update { it.copy(build = target) }
                    refreshSavedArtifacts(target)
                    maybeStartOrResume(target)
                }
                if (!staleSyncStarted && builds.any { it.status == BuildStatus.BUILDING.name && it.runId != null && it.id != activeBuildId }) {
                    staleSyncStarted = true
                    viewModelScope.launch {
                        syncStaleRunningBuilds(builds)
                    }
                }
            }
        }
    }

    private fun maybeStartOrResume(build: BuildEntity) {
        if (pipelineStartedForId == build.id) return
        val pendingZip = PendingBuildCache.consume(build.id)
        if (pendingZip != null) {
            pipelineStartedForId = build.id
            monitorJob?.cancel()
            monitorJob = viewModelScope.launch {
                runFullPipeline(build.id, pendingZip)
            }
            return
        }

        if (PendingBuildCache.consumeNeedsDispatch(build.id)) {
            pipelineStartedForId = build.id
            monitorJob?.cancel()
            monitorJob = viewModelScope.launch {
                val project = container.projectRepository.getProject(projectId) ?: return@launch
                dispatchAndPollExistingBuild(project, build.id)
            }
            return
        }

        // If build is actively running on GitHub Actions, resume live polling
        if (build.status == BuildStatus.BUILDING.name && build.runId != null) {
            if (container.securePreferences.hasAutoHealedRun(build.runId)) {
                pipelineStartedForId = build.id
                viewModelScope.launch {
                    val project = container.projectRepository.getProject(projectId) ?: return@launch
                    syncSingleBuildFromGitHub(project, build)
                }
                return
            }
            pipelineStartedForId = build.id
            monitorJob?.cancel()
            monitorJob = viewModelScope.launch {
                val project = container.projectRepository.getProject(projectId) ?: return@launch
                pollRunUntilDone(project, build.id, build.runId)
            }
        }
    }

    private suspend fun dispatchAndPollExistingBuild(project: ProjectEntity, buildId: Long) {
        _uiState.update { it.copy(isPipelineRunning = true, errorMessage = null, infoMessage = null) }
        val target = BuildTarget.fromStored(container.projectRepository.getBuild(buildId)?.buildTarget)
        BuildMonitorService.start(
            context = container.appContext,
            projectId = project.id,
            buildId = buildId,
            projectName = project.name,
            message = "Starting ${target.labelBn} build…"
        )
        try {
            val prevIds = container.gitHubClient
                .listWorkflowRuns(project.repoOwner, project.repoName)
                .getOrDefault(emptyList())
                .map { it.id }
                .toSet()

            container.gitHubClient.dispatchBuildWorkflow(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                target = target
            ).getOrThrow()

            val runId = waitForNewRunId(project, prevIds)
            if (runId == null) {
                failBuild(buildId, "Could not find the new workflow run.")
                return
            }
            updateBuildRecord(buildId) {
                it.copy(
                    runId = runId,
                    stepMessage = "Building ${target.labelBn}… (#$runId)"
                )
            }
            container.projectRepository.getProject(projectId)?.let { latest ->
                container.projectRepository.updateProject(
                    latest.copy(lastRunId = runId, updatedAt = System.currentTimeMillis())
                )
            }
            pollRunUntilDone(project, buildId, runId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            failBuild(buildId, e.message ?: "Failed to start build.")
        } finally {
            _uiState.update { it.copy(isPipelineRunning = false) }
        }
    }

    fun enqueueRebuild(target: BuildTarget, onReady: (Long) -> Unit) {
        val project = _uiState.value.project ?: return
        val currentBuild = _uiState.value.build
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val newBuildId = container.projectRepository.saveBuild(
                BuildEntity(
                    projectId = project.id,
                    commitSha = currentBuild?.commitSha ?: project.lastCommitSha,
                    status = BuildStatus.BUILDING.name,
                    buildTarget = target.name,
                    versionName = currentBuild?.versionName ?: project.lastVersionName,
                    versionCode = currentBuild?.versionCode ?: project.lastVersionCode,
                    stepIndex = 4,
                    stepMessage = "Starting ${target.labelBn} build…",
                    startedAt = now
                )
            )
            container.projectRepository.updateProject(
                project.copy(
                    lastStatus = BuildStatus.BUILDING.name,
                    lastBuildId = newBuildId,
                    updatedAt = now
                )
            )
            PendingBuildCache.markNeedsDispatch(newBuildId)
            onReady(newBuildId)
        }
    }

    private suspend fun runFullPipeline(
        buildId: Long,
        zip: com.example.core.ZipValidationResult
    ) {
        _uiState.update { it.copy(isPipelineRunning = true, errorMessage = null, infoMessage = null) }
        val project = container.projectRepository.getProject(projectId)
        if (project == null) {
            _uiState.update { it.copy(isPipelineRunning = false, errorMessage = "Project not found.") }
            return
        }

        autoHealCancelledInSession = false
        container.securePreferences.resetAutoHealCycle(projectId)
        BuildMonitorService.start(
            context = container.appContext,
            projectId = project.id,
            buildId = buildId,
            projectName = project.name,
            message = "Starting file push to GitHub…"
        )

        try {
            // Persist a durable local snapshot so the built project stays saved even after clearing cache
            AppStorageManager.saveProjectSnapshot(container.appContext, projectId, zip.extractedDir)

            // Step 2: Push all extracted files to GitHub atomically
            updateStatus(buildId, BuildStatus.PUSHING, 1, "Pushing files to GitHub…")
            val activeBuild = container.projectRepository.getBuild(buildId)
            val versionTag = activeBuild?.let { " v${it.versionName} (${it.versionCode})" }.orEmpty()
            val pushResult = container.gitHubClient.pushProjectFiles(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                files = zip.files,
                commitMessage = "Upload Android project$versionTag via Mohasin Builder (${zip.files.size} files)"
            ) { pushed, total, currentFile ->
                _uiState.update {
                    it.copy(
                        pushDone = pushed,
                        pushTotal = total,
                        pushCurrentFile = currentFile
                    )
                }
                if (pushed == 1 || pushed == total || pushed % 5 == 0) {
                    BuildMonitorService.updateProgress(
                        context = container.appContext,
                        projectName = project.name,
                        message = "Pushing files ($pushed/$total): $currentFile",
                        done = pushed,
                        total = total
                    )
                }
            }.getOrThrow()

            val activeBranch = pushResult.branch
            updateBuildRecord(buildId) { it.copy(commitSha = pushResult.commitSha) }
            container.projectRepository.updateProject(
                project.copy(
                    defaultBranch = activeBranch,
                    lastCommitSha = pushResult.commitSha,
                    updatedAt = System.currentTimeMillis()
                )
            )

            // Step 3: Auto-generate unique Keystore (once per project) & push GitHub Secrets
            updateStatus(
                buildId,
                BuildStatus.SETTING_SECRETS,
                2,
                "Generating keystore & configuring GitHub Secrets…"
            )
            BuildMonitorService.updateProgress(
                context = container.appContext,
                projectName = project.name,
                message = "Generating keystore & configuring GitHub Secrets…"
            )
            var keystore = container.securePreferences.getProjectKeystore(projectId)
            if (keystore == null) {
                keystore = KeystoreGenerator.generate(
                    appLabel = project.name,
                    alias = project.keystoreAlias.ifBlank { "mohasin_release" }
                )
                container.securePreferences.saveProjectKeystore(projectId, keystore)
                _uiState.update { it.copy(keystoreInfo = keystore) }
            }
            container.gitHubClient.uploadKeystoreSecrets(
                owner = project.repoOwner,
                repo = project.repoName,
                keystore = keystore
            ).getOrThrow()

            container.projectRepository.getProject(projectId)?.let { latest ->
                container.projectRepository.updateProject(
                    latest.copy(
                        keystoreGenerated = true,
                        keystoreAlias = keystore.keyAlias,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }

            // Step 4: Add GitHub Actions workflow file
            updateStatus(
                buildId,
                BuildStatus.ADDING_WORKFLOW,
                3,
                "Adding GitHub Actions workflow…"
            )
            container.gitHubClient.putWorkflowFile(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = activeBranch
            ).getOrThrow()

            // Brief delay so GitHub indexes the workflow before dispatch
            delay(2_500L)

            // Step 5: Dispatch workflow & monitor live status
            val target = BuildTarget.fromStored(container.projectRepository.getBuild(buildId)?.buildTarget)
            updateStatus(buildId, BuildStatus.BUILDING, 4, "Starting ${target.labelBn} build…")
            val previousRunIds = container.gitHubClient
                .listWorkflowRuns(project.repoOwner, project.repoName)
                .getOrDefault(emptyList())
                .map { it.id }
                .toSet()

            container.gitHubClient.dispatchBuildWorkflow(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = activeBranch,
                target = target
            ).getOrThrow()

            val newRunId = waitForNewRunId(project, previousRunIds)
            if (newRunId == null) {
                failBuild(
                    buildId,
                    "GitHub Actions build did not start. Check that Actions are enabled in your repository."
                )
                return
            }

            updateBuildRecord(buildId) {
                it.copy(
                    runId = newRunId,
                    stepMessage = "Building… (#$newRunId)"
                )
            }
            container.projectRepository.getProject(projectId)?.let { latest ->
                container.projectRepository.updateProject(
                    latest.copy(lastRunId = newRunId, updatedAt = System.currentTimeMillis())
                )
            }

            pollRunUntilDone(project, buildId, newRunId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            failBuild(buildId, e.message ?: "Build failed due to an unexpected error.")
        } finally {
            _uiState.update { it.copy(isPipelineRunning = false) }
        }
    }

    private suspend fun waitForNewRunId(
        project: ProjectEntity,
        previousIds: Set<Long>
    ): Long? {
        repeat(15) {
            delay(3_000L)
            val runs = container.gitHubClient
                .listWorkflowRuns(project.repoOwner, project.repoName)
                .getOrDefault(emptyList())
            val found = runs.firstOrNull { it.id !in previousIds }
            if (found != null) return found.id
        }
        return null
    }

    private suspend fun pollRunUntilDone(
        project: ProjectEntity,
        buildId: Long,
        runId: Long
    ) {
        _uiState.update { it.copy(isPipelineRunning = true) }
        if (!BuildMonitorService.activeState.value.isActive) {
            BuildMonitorService.start(
                context = container.appContext,
                projectId = project.id,
                buildId = buildId,
                projectName = project.name,
                message = "Monitoring GitHub Actions build (#$runId)…"
            )
        }
        var pendingAutoRetryProject: ProjectEntity? = null
        try {
            while (true) {
                val run = container.gitHubClient
                    .getWorkflowRun(project.repoOwner, project.repoName, runId)
                    .getOrNull()

                if (run != null) {
                    val jobs = container.gitHubClient
                        .listWorkflowJobs(project.repoOwner, project.repoName, runId)
                        .getOrDefault(emptyList())
                    _uiState.update { it.copy(jobs = jobs) }

                    val activeStepName = jobs.flatMap { it.steps }
                        .firstOrNull { it.status == "in_progress" }
                        ?.name

                    if (run.status == "completed") {
                        when (run.conclusion) {
                            "success" -> collectArtifactsAndFinish(project, buildId, runId, run.htmlUrl)
                            "cancelled" -> markBuildCancelled(
                                buildId = buildId,
                                message = "Workflow was cancelled.",
                                htmlUrl = run.htmlUrl
                            )
                            else -> {
                                val logs = container.gitHubClient
                                    .fetchRunFailureLogs(project.repoOwner, project.repoName, runId)
                                    .getOrDefault("Could not load build logs.")

                                val aiConfiguredNow = container.securePreferences.isAnyAiFixerConfigured()
                                _uiState.update { it.copy(geminiConfigured = aiConfiguredNow) }

                                val alreadyHealedRun = container.securePreferences.hasAutoHealedRun(runId)
                                val attemptsUsed = container.securePreferences.getAutoHealAttemptsForProject(projectId)
                                val canAutoHeal = shouldRunAutoHeal(
                                    autoHealEnabled = _uiState.value.buildOptions.autoHealEnabled,
                                    aiConfigured = aiConfiguredNow,
                                    cancelledInSession = autoHealCancelledInSession,
                                    alreadyHealedThisRun = alreadyHealedRun,
                                    attemptsUsed = attemptsUsed,
                                    maxAttempts = MAX_AUTO_HEAL_ATTEMPTS,
                                    logs = logs
                                )

                                var autoHealFailureNote: String? = null
                                var nextAttemptNumber = 0
                                if (canAutoHeal) {
                                    nextAttemptNumber = attemptsUsed + 1
                                    container.securePreferences.markRunAutoHealed(runId)
                                    val (healed, note) = attemptAutoHealCommit(
                                        project = project,
                                        failedBuildId = buildId,
                                        logs = logs,
                                        htmlUrl = run.htmlUrl,
                                        attemptNumber = nextAttemptNumber,
                                        maxAttempts = MAX_AUTO_HEAL_ATTEMPTS
                                    )
                                    if (healed) {
                                        container.securePreferences.setAutoHealAttemptsForProject(projectId, nextAttemptNumber)
                                        // Mark THIS failed build as FAILED right away so it never stays stuck on "Running"
                                        failBuild(
                                            buildId = buildId,
                                            message = "Failed — Auto-Heal ($nextAttemptNumber/$MAX_AUTO_HEAL_ATTEMPTS) applied a fix and started retry.",
                                            logText = logs,
                                            htmlUrl = run.htmlUrl,
                                            postNotification = false
                                        )
                                        pendingAutoRetryProject = project
                                        break
                                    }
                                    autoHealFailureNote = note
                                }

                                val failureMessage = when {
                                    !autoHealFailureNote.isNullOrBlank() ->
                                        "Build failed (${run.conclusion ?: "failure"}). $autoHealFailureNote"
                                    attemptsUsed >= MAX_AUTO_HEAL_ATTEMPTS && _uiState.value.buildOptions.autoHealEnabled && aiConfiguredNow ->
                                        "Build failed after $MAX_AUTO_HEAL_ATTEMPTS/$MAX_AUTO_HEAL_ATTEMPTS Auto-Heal attempts. Stopped automatically to prevent a loop."
                                    else ->
                                        "Build failed (${run.conclusion ?: "failure"})."
                                }
                                failBuild(
                                    buildId = buildId,
                                    message = failureMessage,
                                    logText = logs,
                                    htmlUrl = run.htmlUrl
                                )
                            }
                        }
                        break
                    } else {
                        val msg = when (run.status) {
                            "queued" -> "Waiting in queue…"
                            "in_progress" -> activeStepName?.let { "Running: $it" } ?: "Building…"
                            else -> "Building…"
                        }

                        BuildMonitorService.updateProgress(
                            context = container.appContext,
                            projectName = project.name,
                            message = "$msg (#$runId)"
                        )

                        updateBuildRecord(buildId) {
                            it.copy(
                                status = BuildStatus.BUILDING.name,
                                stepIndex = 4,
                                stepMessage = msg,
                                htmlUrl = run.htmlUrl
                            )
                        }
                    }
                }
                delay(6_000L)
            }
        } finally {
            _uiState.update { it.copy(isPipelineRunning = false) }
        }
        // Launch the auto-retry OUTSIDE the current monitorJob so it never cancels itself
        if (pendingAutoRetryProject != null) {
            monitorJob = null
            val retryAttempt = container.securePreferences.getAutoHealAttemptsForProject(projectId)
            viewModelScope.launch {
                retryBuild(fromAutoHeal = true, autoHealAttemptNumber = retryAttempt)
            }
        }
    }

    private suspend fun collectArtifactsAndFinish(
        project: ProjectEntity,
        buildId: Long,
        runId: Long,
        htmlUrl: String
    ) {
        container.securePreferences.resetAutoHealCycle(projectId)
        updateStatus(buildId, BuildStatus.COLLECTING_ARTIFACTS, 5, "Collecting APK & AAB artifacts…")
        val artifacts = container.gitHubClient
            .listArtifacts(project.repoOwner, project.repoName, runId)
            .getOrDefault(emptyList())

        val debugArt = artifacts.firstOrNull { it.name == WorkflowTemplates.ARTIFACT_DEBUG_APK }
        val releaseArt = artifacts.firstOrNull { it.name == WorkflowTemplates.ARTIFACT_RELEASE_APK }
        val aabArt = artifacts.firstOrNull { it.name == WorkflowTemplates.ARTIFACT_RELEASE_AAB }

        val now = System.currentTimeMillis()
        updateBuildRecord(buildId) {
            it.copy(
                status = BuildStatus.SUCCESS.name,
                stepIndex = 6,
                stepMessage = "All files are ready to download!",
                finishedAt = now,
                htmlUrl = htmlUrl,
                debugApkArtifactId = debugArt?.id,
                debugApkSize = debugArt?.sizeInBytes ?: 0L,
                releaseApkArtifactId = releaseArt?.id,
                releaseApkSize = releaseArt?.sizeInBytes ?: 0L,
                releaseAabArtifactId = aabArt?.id,
                releaseAabSize = aabArt?.sizeInBytes ?: 0L
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = BuildStatus.SUCCESS.name,
                    lastBuildId = buildId,
                    lastRunId = runId,
                    updatedAt = now
                )
            )
        }
        BuildMonitorService.finish(
            context = container.appContext,
            projectName = project.name,
            success = true,
            message = "Build finished! Auto-downloading your file…"
        )

        val currentBuild = container.projectRepository.getBuild(buildId)
        val target = BuildTarget.fromStored(currentBuild?.buildTarget)
        val primarySelection = when (target) {
            BuildTarget.RELEASE_APK -> releaseArt?.let { Triple(it, "release", "apk") }
                ?: debugArt?.let { Triple(it, "debug", "apk") }
                ?: aabArt?.let { Triple(it, "aab", "aab") }
            BuildTarget.RELEASE_AAB -> aabArt?.let { Triple(it, "aab", "aab") }
                ?: releaseArt?.let { Triple(it, "release", "apk") }
                ?: debugArt?.let { Triple(it, "debug", "apk") }
            BuildTarget.DEBUG_APK -> debugArt?.let { Triple(it, "debug", "apk") }
                ?: releaseArt?.let { Triple(it, "release", "apk") }
                ?: aabArt?.let { Triple(it, "aab", "aab") }
        }

        if (primarySelection != null && autoDownloadedBuildIds.add(buildId)) {
            val (artifact, variant, ext) = primarySelection
            val existingRecord = withContext(Dispatchers.IO) {
                val cachedMap = AutoDownloadHelper.findValidSavedRecords(
                    context = container.appContext,
                    artifactIdsByKey = mapOf(variant to artifact.id)
                )
                cachedMap[variant]
            }
            if (existingRecord != null) {
                _uiState.update {
                    it.copy(
                        isAutoDownloading = false,
                        autoDownloadFileName = existingRecord.fileName,
                        autoDownloadLocation = existingRecord.displayLocation,
                        autoDownloadSavedUri = Uri.parse(existingRecord.uriString),
                        autoDownloadExtension = existingRecord.extension,
                        autoDownloadError = null,
                        savedArtifacts = it.savedArtifacts + (variant to existingRecord)
                    )
                }
            } else {
                autoDownloadPrimaryArtifact(
                    project = project,
                    versionName = currentBuild?.versionName ?: project.lastVersionName,
                    artifactId = artifact.id,
                    artifactSize = artifact.sizeInBytes,
                    variantLabel = variant,
                    extension = ext
                )
            }
        }
    }

    private fun autoDownloadPrimaryArtifact(
        project: ProjectEntity,
        versionName: String,
        artifactId: Long,
        artifactSize: Long,
        variantLabel: String,
        extension: String
    ) {
        val fileName = AutoDownloadHelper.buildArtifactFileName(
            projectName = project.name,
            versionName = versionName,
            variantLabel = variantLabel,
            extension = extension
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAutoDownloading = true,
                    autoDownloadFileName = fileName,
                    autoDownloadLocation = null,
                    autoDownloadSavedUri = null,
                    autoDownloadExtension = extension,
                    autoDownloadError = null,
                    downloadInProgressKey = "auto",
                    downloadBytesDone = 0L,
                    downloadBytesTotal = artifactSize
                )
            }

            val dest = runCatching {
                AutoDownloadHelper.createCacheDestination(container.appContext, artifactId, fileName)
            }.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        isAutoDownloading = false,
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        autoDownloadError = err.message ?: "Could not prepare app cache."
                    )
                }
                return@launch
            }

            val result = container.gitHubClient.downloadArtifactToUri(
                context = container.appContext,
                owner = project.repoOwner,
                repo = project.repoName,
                artifactId = artifactId,
                targetUri = dest.uri,
                expectedExtension = extension,
                expectedTotalBytes = artifactSize,
                onProgress = { done, total ->
                    _uiState.update {
                        it.copy(
                            downloadBytesDone = done,
                            downloadBytesTotal = total.coerceAtLeast(if (total > 0L) done else 0L)
                        )
                    }
                }
            )

            result.onSuccess {
                val savedRecord = withContext(Dispatchers.IO) {
                    runCatching {
                        AutoDownloadHelper.pruneOldCacheFiles(
                            container.appContext,
                            keepArtifactId = artifactId
                        )
                    }
                    val actualSize = runCatching {
                        dest.backingFile?.length()?.takeIf { it > 0L }
                    }.getOrNull() ?: artifactSize
                    val record = SavedArtifactRecord(
                        artifactId = artifactId,
                        variantKey = variantLabel,
                        fileName = dest.fileName,
                        displayLocation = dest.displayLocation,
                        uriString = dest.uri.toString(),
                        extension = extension,
                        sizeBytes = actualSize
                    )
                    runCatching {
                        AutoDownloadHelper.saveArtifactRecord(container.appContext, record)
                    }
                    record
                }
                _uiState.update {
                    it.copy(
                        isAutoDownloading = false,
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        autoDownloadFileName = dest.fileName,
                        autoDownloadLocation = dest.displayLocation,
                        autoDownloadSavedUri = dest.uri,
                        autoDownloadExtension = extension,
                        autoDownloadError = null,
                        savedArtifacts = it.savedArtifacts + (variantLabel to savedRecord),
                        infoMessage = "Cached in app! Tap Install APK or Save to Phone."
                    )
                }
            }.onFailure { err ->
                AutoDownloadHelper.cleanupFailedDestination(container.appContext, dest)
                _uiState.update {
                    it.copy(
                        isAutoDownloading = false,
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        autoDownloadError = "Auto-download failed (${err.message ?: "Network error"}). Use the download button below."
                    )
                }
            }
        }
    }

    private fun refreshSavedArtifacts(build: BuildEntity, force: Boolean = false) {
        val signature = "${build.id}:${build.debugApkArtifactId}:${build.releaseApkArtifactId}:${build.releaseAabArtifactId}"
        if (!force && signature == lastCheckedArtifactsSignature) return
        lastCheckedArtifactsSignature = signature
        viewModelScope.launch {
            val records = withContext(Dispatchers.IO) {
                AutoDownloadHelper.findValidSavedRecords(
                    context = container.appContext,
                    artifactIdsByKey = mapOf(
                        "debug" to build.debugApkArtifactId,
                        "release" to build.releaseApkArtifactId,
                        "aab" to build.releaseAabArtifactId
                    )
                )
            }
            val primaryKey = when (BuildTarget.fromStored(build.buildTarget)) {
                BuildTarget.RELEASE_APK -> listOf("release", "debug", "aab")
                BuildTarget.RELEASE_AAB -> listOf("aab", "release", "debug")
                BuildTarget.DEBUG_APK -> listOf("debug", "release", "aab")
            }.firstOrNull { records.containsKey(it) }
            val primaryRecord = primaryKey?.let { records[it] }

            _uiState.update { current ->
                if (current.build?.id != build.id) return@update current
                val keepCurrentAuto = current.isAutoDownloading || current.autoDownloadSavedUri != null
                current.copy(
                    savedArtifacts = records,
                    autoDownloadFileName = if (keepCurrentAuto) current.autoDownloadFileName else primaryRecord?.fileName,
                    autoDownloadLocation = if (keepCurrentAuto) current.autoDownloadLocation else primaryRecord?.displayLocation,
                    autoDownloadSavedUri = if (keepCurrentAuto) current.autoDownloadSavedUri else primaryRecord?.let { Uri.parse(it.uriString) },
                    autoDownloadExtension = if (keepCurrentAuto) current.autoDownloadExtension else primaryRecord?.extension
                )
            }
        }
    }

    fun installAutoDownloadedApk() {
        val uri = _uiState.value.autoDownloadSavedUri ?: return
        val ctx = container.appContext
        if (!AppUpdateHelper.canRequestPackageInstalls(ctx)) {
            _uiState.update {
                it.copy(errorMessage = "Allow \"Install unknown apps\" permission first, then tap Install APK again.")
            }
            AppUpdateHelper.openInstallPermissionSettings(ctx)
            return
        }
        val launched = AutoDownloadHelper.launchApkInstaller(ctx, uri)
        if (!launched) {
            _uiState.update {
                it.copy(errorMessage = "Could not open installer. Tap Save to Phone to export the APK.")
            }
        }
    }

    fun saveAutoDownloadedToUri(targetUri: Uri) {
        val state = _uiState.value
        val sourceUri = state.autoDownloadSavedUri ?: return
        val fileName = state.autoDownloadFileName ?: "app.apk"
        val ctx = container.appContext
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadInProgressKey = "auto_export",
                    downloadBytesDone = 0L,
                    downloadBytesTotal = 0L,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            val copyRes = withContext(Dispatchers.IO) {
                AutoDownloadHelper.copyLocalArtifactToUri(
                    context = ctx,
                    sourceUri = sourceUri,
                    targetUri = targetUri,
                    onProgress = { done, total ->
                        _uiState.update {
                            it.copy(
                                downloadBytesDone = done,
                                downloadBytesTotal = total.coerceAtLeast(if (total > 0L) done else 0L)
                            )
                        }
                    }
                )
            }
            copyRes.onSuccess {
                _uiState.update {
                    it.copy(
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        infoMessage = "Saved $fileName from app cache (no re-download)."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        errorMessage = err.message ?: "Could not save cached file."
                    )
                }
            }
        }
    }

    fun installSavedArtifact(artifactKey: String) {
        val record = _uiState.value.savedArtifacts[artifactKey] ?: return
        val ctx = container.appContext
        viewModelScope.launch {
            val cachedFile = withContext(Dispatchers.IO) {
                AutoDownloadHelper.getCachedArtifactFile(ctx, record.artifactId)
            }
            val cachedUri = cachedFile?.let { file ->
                runCatching {
                    androidx.core.content.FileProvider.getUriForFile(
                        ctx,
                        "${ctx.packageName}.fileprovider",
                        file
                    )
                }.getOrNull()
            }
            val storedUri = runCatching { Uri.parse(record.uriString) }.getOrNull()
            val installUri = cachedUri ?: storedUri?.takeIf { candidate ->
                withContext(Dispatchers.IO) {
                    AutoDownloadHelper.doesSavedUriExist(ctx, candidate)
                }
            }
            if (installUri == null) {
                AutoDownloadHelper.removeArtifactRecord(ctx, record.artifactId)
                _uiState.update {
                    it.copy(
                        savedArtifacts = it.savedArtifacts - artifactKey,
                        errorMessage = "Cached file was cleared. Tap Download to fetch it again."
                    )
                }
                return@launch
            }
            if (!AppUpdateHelper.canRequestPackageInstalls(ctx)) {
                _uiState.update {
                    it.copy(errorMessage = "Allow \"Install unknown apps\" permission first, then tap Install APK again.")
                }
                AppUpdateHelper.openInstallPermissionSettings(ctx)
                return@launch
            }
            val launched = AutoDownloadHelper.launchApkInstaller(ctx, installUri)
            if (!launched) {
                _uiState.update {
                    it.copy(errorMessage = "Could not open installer. Open ${record.displayLocation} in your Files app.")
                }
            }
        }
    }

    fun retryBuild(
        targetOverride: BuildTarget? = null,
        fromAutoHeal: Boolean = false,
        autoHealAttemptNumber: Int = 0
    ) {
        if (isLaunchingRetry) return
        val project = _uiState.value.project ?: return
        val currentBuild = _uiState.value.build
        val target = targetOverride ?: BuildTarget.fromStored(currentBuild?.buildTarget)
        if (!fromAutoHeal) {
            autoHealCancelledInSession = false
            container.securePreferences.resetAutoHealCycle(projectId)
        }
        val attemptLabel = if (autoHealAttemptNumber > 0) {
            "Auto-Heal ($autoHealAttemptNumber/$MAX_AUTO_HEAL_ATTEMPTS)"
        } else {
            "Auto-Heal"
        }
        isLaunchingRetry = true
        monitorJob?.cancel()
        monitorJob = viewModelScope.launch {
            var createdBuildId: Long? = null
            _uiState.update {
                it.copy(
                    isPipelineRunning = true,
                    errorMessage = null,
                    infoMessage = if (fromAutoHeal) {
                        "$attemptLabel applied a fix. Starting retry build (${target.labelBn})…"
                    } else {
                        "Starting ${target.labelBn} build…"
                    },
                    geminiProposal = null
                )
            }
            try {
                if (_uiState.value.buildOptionsDirty) {
                    applyBuildOptionsToRepoInternal(project)
                }

                val now = System.currentTimeMillis()
                val newBuildId = container.projectRepository.saveBuild(
                    BuildEntity(
                        projectId = project.id,
                        commitSha = currentBuild?.commitSha ?: project.lastCommitSha,
                        status = BuildStatus.BUILDING.name,
                        buildTarget = target.name,
                        versionName = currentBuild?.versionName ?: project.lastVersionName,
                        versionCode = currentBuild?.versionCode ?: project.lastVersionCode,
                        stepIndex = 4,
                        stepMessage = if (fromAutoHeal) {
                            "$attemptLabel retry (${target.labelBn})…"
                        } else {
                            "Starting ${target.labelBn} build…"
                        },
                        startedAt = now
                    )
                )
                createdBuildId = newBuildId
                if (fromAutoHeal) {
                    container.securePreferences.markBuildAsAutoHealRetry(newBuildId)
                }
                activeBuildId = newBuildId
                pipelineStartedForId = newBuildId
                container.projectRepository.updateProject(
                    project.copy(
                        lastStatus = BuildStatus.BUILDING.name,
                        lastBuildId = newBuildId,
                        updatedAt = now
                    )
                )

                val prevIds = container.gitHubClient
                    .listWorkflowRuns(project.repoOwner, project.repoName)
                    .getOrDefault(emptyList())
                    .map { it.id }
                    .toSet()

                container.gitHubClient.dispatchBuildWorkflow(
                    owner = project.repoOwner,
                    repo = project.repoName,
                    branch = project.defaultBranch,
                    target = target
                ).getOrThrow()

                val runId = waitForNewRunId(project, prevIds)
                if (runId == null) {
                    failBuild(newBuildId, "Could not find the new workflow run.")
                    return@launch
                }
                updateBuildRecord(newBuildId) { it.copy(runId = runId) }
                container.projectRepository.getProject(projectId)?.let { latest ->
                    container.projectRepository.updateProject(
                        latest.copy(lastRunId = runId, updatedAt = System.currentTimeMillis())
                    )
                }
                isLaunchingRetry = false
                pollRunUntilDone(project, newBuildId, runId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val errMsg = e.message ?: "Failed to restart build."
                if (createdBuildId != null) {
                    failBuild(createdBuildId, errMsg)
                } else {
                    BuildMonitorService.finish(
                        context = container.appContext,
                        projectName = project.name,
                        success = false,
                        message = errMsg
                    )
                }
                _uiState.update {
                    it.copy(
                        isPipelineRunning = false,
                        errorMessage = errMsg
                    )
                }
            } finally {
                isLaunchingRetry = false
            }
        }
    }

    fun cancelActiveBuild() {
        val state = _uiState.value
        val build = state.build ?: return
        if (state.isCancelling) return

        val project = state.project
        val runId = build.runId ?: project?.lastRunId
        val buildId = build.id

        autoHealCancelledInSession = true
        container.securePreferences.setAutoHealAttemptsForProject(projectId, MAX_AUTO_HEAL_ATTEMPTS)
        if (runId != null && runId > 0L) {
            container.securePreferences.markRunAutoHealed(runId)
        }
        _uiState.update {
            it.copy(
                isCancelling = true,
                isAutoHealing = false,
                errorMessage = null,
                infoMessage = "Cancelling workflow…"
            )
        }
        monitorJob?.cancel()
        monitorJob = null

        viewModelScope.launch {
            val remoteNote = if (project != null && runId != null) {
                val res = container.gitHubClient.cancelWorkflow(project.repoOwner, project.repoName, runId)
                if (res.isSuccess) {
                    "Workflow #$runId cancelled."
                } else {
                    "Stopped monitoring workflow #$runId."
                }
            } else {
                "Workflow cancelled by user."
            }
            markBuildCancelled(buildId = buildId, message = remoteNote)
            _uiState.update {
                it.copy(
                    isCancelling = false,
                    isPipelineRunning = false,
                    infoMessage = remoteNote
                )
            }
        }
    }

    fun refreshStatus() {
        val project = _uiState.value.project ?: return
        val build = _uiState.value.build ?: return
        val runId = build.runId ?: project.lastRunId ?: return
        if (_uiState.value.isPipelineRunning) return
        viewModelScope.launch {
            syncStaleRunningBuilds(_uiState.value.buildHistory)
        }
        if (build.status == BuildStatus.BUILDING.name) {
            monitorJob?.cancel()
            monitorJob = viewModelScope.launch {
                if (container.securePreferences.hasAutoHealedRun(runId)) {
                    syncSingleBuildFromGitHub(project, build)
                } else {
                    pollRunUntilDone(project, build.id, runId)
                }
            }
        }
    }

    fun analyzeWithGemini() {
        val project = _uiState.value.project ?: return
        val logs = _uiState.value.build?.logText.orEmpty()
        if (logs.isBlank()) {
            _uiState.update { it.copy(errorMessage = "No build log found for analysis.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingWithGemini = true,
                    errorMessage = null,
                    geminiProposal = null
                )
            }
            val result = container.geminiFixService.analyzeAndProposeFix(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                buildLog = logs,
                onProgress = { statusMsg ->
                    _uiState.update { it.copy(infoMessage = statusMsg) }
                }
            )
            result.onSuccess { proposal ->
                _uiState.update {
                    it.copy(
                        isAnalyzingWithGemini = false,
                        infoMessage = null,
                        geminiProposal = proposal
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isAnalyzingWithGemini = false,
                        errorMessage = err.message ?: "AI analysis failed."
                    )
                }
            }
        }
    }

    fun dismissGeminiProposal() {
        _uiState.update { it.copy(geminiProposal = null) }
    }

    fun approveAndApplyGeminiFix() {
        val project = _uiState.value.project ?: return
        val proposal = _uiState.value.geminiProposal ?: return
        val fixes = proposal.allFixes
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingGeminiFix = true, errorMessage = null) }
            val filesToCommit = fixes.associate { it.filePath to it.fixedContent.toByteArray(Charsets.UTF_8) }
            val commitMsg = if (fixes.size == 1) {
                "${proposal.engineLabel} fix: ${proposal.filePath}"
            } else {
                "${proposal.engineLabel} fix (${fixes.size} files): ${fixes.joinToString(", ") { it.filePath.substringAfterLast('/') }}"
            }
            val commitRes = if (fixes.size == 1) {
                container.gitHubClient.commitSingleFile(
                    owner = project.repoOwner,
                    repo = project.repoName,
                    branch = project.defaultBranch,
                    path = proposal.filePath,
                    contentBytes = proposal.fixedContent.toByteArray(Charsets.UTF_8),
                    commitMessage = commitMsg
                )
            } else {
                container.gitHubClient.commitMultipleFiles(
                    owner = project.repoOwner,
                    repo = project.repoName,
                    branch = project.defaultBranch,
                    files = filesToCommit,
                    commitMessage = commitMsg
                )
            }
            commitRes.onSuccess { newSha ->
                _uiState.update {
                    it.copy(
                        isApplyingGeminiFix = false,
                        geminiProposal = null,
                        infoMessage = if (fixes.size == 1) {
                            "${proposal.filePath} committed! Restarting build…"
                        } else {
                            "${fixes.size} fixed files committed together! Restarting build…"
                        }
                    )
                }
                container.projectRepository.getProject(projectId)?.let { latest ->
                    container.projectRepository.updateProject(
                        latest.copy(lastCommitSha = newSha, updatedAt = System.currentTimeMillis())
                    )
                }
                retryBuild()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isApplyingGeminiFix = false,
                        errorMessage = err.message ?: "Could not commit file(s)."
                    )
                }
            }
        }
    }

    fun downloadArtifact(
        artifactKey: String,
        artifactId: Long,
        targetUri: Uri,
        expectedExtension: String
    ) {
        val project = _uiState.value.project ?: return
        val build = _uiState.value.build
        val expectedSize = when (artifactKey) {
            "debug" -> build?.debugApkSize ?: 0L
            "release" -> build?.releaseApkSize ?: 0L
            "aab" -> build?.releaseAabSize ?: 0L
            else -> 0L
        }
        val ctx = container.appContext
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadInProgressKey = artifactKey,
                    downloadBytesDone = 0L,
                    downloadBytesTotal = expectedSize,
                    errorMessage = null,
                    infoMessage = null
                )
            }

            // 1. Always export directly from app cache File first (instant, offline, zero re-download!)
            val cachedFile = withContext(Dispatchers.IO) {
                AutoDownloadHelper.getCachedArtifactFile(ctx, artifactId)
            }
            if (cachedFile != null) {
                val copyRes = withContext(Dispatchers.IO) {
                    AutoDownloadHelper.copyFileToUri(
                        context = ctx,
                        sourceFile = cachedFile,
                        targetUri = targetUri,
                        onProgress = { done, total ->
                            _uiState.update {
                                it.copy(
                                    downloadBytesDone = done,
                                    downloadBytesTotal = total.coerceAtLeast(if (total > 0L) done else 0L)
                                )
                            }
                        }
                    )
                }
                if (copyRes.isSuccess) {
                    _uiState.update {
                        it.copy(
                            downloadInProgressKey = null,
                            downloadBytesDone = 0L,
                            downloadBytesTotal = 0L,
                            infoMessage = "Saved from app cache (no re-download)."
                        )
                    }
                    return@launch
                }
            }

            // 2. Fallback to any legacy persisted external URI record
            val existingRecord = _uiState.value.savedArtifacts[artifactKey]?.takeIf { it.artifactId == artifactId }
                ?: withContext(Dispatchers.IO) { AutoDownloadHelper.getArtifactRecord(ctx, artifactId) }
            val existingUri = existingRecord?.let { runCatching { Uri.parse(it.uriString) }.getOrNull() }
            if (existingRecord != null && existingUri != null) {
                val exists = withContext(Dispatchers.IO) { AutoDownloadHelper.doesSavedUriExist(ctx, existingUri) }
                if (exists) {
                    if (existingUri == targetUri) {
                        _uiState.update {
                            it.copy(
                                downloadInProgressKey = null,
                                downloadBytesDone = 0L,
                                downloadBytesTotal = 0L,
                                infoMessage = "Already saved in ${existingRecord.displayLocation}."
                            )
                        }
                        return@launch
                    }
                    val copyRes = withContext(Dispatchers.IO) {
                        AutoDownloadHelper.copyLocalArtifactToUri(
                            context = ctx,
                            sourceUri = existingUri,
                            targetUri = targetUri,
                            expectedTotalBytes = expectedSize.takeIf { it > 0L } ?: existingRecord.sizeBytes,
                            onProgress = { done, total ->
                                _uiState.update {
                                    it.copy(
                                        downloadBytesDone = done,
                                        downloadBytesTotal = total.coerceAtLeast(if (total > 0L) done else 0L)
                                    )
                                }
                            }
                        )
                    }
                    if (copyRes.isSuccess) {
                        _uiState.update {
                            it.copy(
                                downloadInProgressKey = null,
                                downloadBytesDone = 0L,
                                downloadBytesTotal = 0L,
                                savedArtifacts = it.savedArtifacts + (artifactKey to existingRecord),
                                infoMessage = "Saved from local storage (no re-download)."
                            )
                        }
                        return@launch
                    }
                } else {
                    AutoDownloadHelper.removeArtifactRecord(ctx, artifactId)
                    _uiState.update { it.copy(savedArtifacts = it.savedArtifacts - artifactKey) }
                }
            }

            // 3. Not cached yet: download into app cache FIRST so future exports/installs never re-download!
            val cacheFileName = AutoDownloadHelper.buildArtifactFileName(
                projectName = project.name,
                versionName = build?.versionName ?: project.lastVersionName,
                variantLabel = artifactKey,
                extension = expectedExtension
            )
            val cacheDest = runCatching {
                AutoDownloadHelper.createCacheDestination(ctx, artifactId, cacheFileName)
            }.getOrNull()

            if (cacheDest != null && cacheDest.backingFile != null) {
                val downloadRes = container.gitHubClient.downloadArtifactToUri(
                    context = ctx,
                    owner = project.repoOwner,
                    repo = project.repoName,
                    artifactId = artifactId,
                    targetUri = cacheDest.uri,
                    expectedExtension = expectedExtension,
                    expectedTotalBytes = expectedSize,
                    onProgress = { done, total ->
                        _uiState.update {
                            it.copy(
                                downloadBytesDone = done,
                                downloadBytesTotal = total.coerceAtLeast(if (total > 0L) done else 0L)
                            )
                        }
                    }
                )
                downloadRes.onSuccess {
                    AutoDownloadHelper.pruneOldCacheFiles(ctx, keepArtifactId = artifactId)
                    val newRecord = SavedArtifactRecord(
                        artifactId = artifactId,
                        variantKey = artifactKey,
                        fileName = cacheDest.fileName,
                        displayLocation = cacheDest.displayLocation,
                        uriString = cacheDest.uri.toString(),
                        extension = expectedExtension.removePrefix("."),
                        sizeBytes = cacheDest.backingFile.length().takeIf { it > 0L } ?: expectedSize
                    )
                    AutoDownloadHelper.saveArtifactRecord(ctx, newRecord)
                    val exportRes = withContext(Dispatchers.IO) {
                        AutoDownloadHelper.copyFileToUri(ctx, cacheDest.backingFile, targetUri)
                    }
                    exportRes.onSuccess {
                        _uiState.update {
                            it.copy(
                                downloadInProgressKey = null,
                                downloadBytesDone = 0L,
                                downloadBytesTotal = 0L,
                                savedArtifacts = it.savedArtifacts + (artifactKey to newRecord),
                                infoMessage = "Cached in app & saved to your device!"
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                downloadInProgressKey = null,
                                downloadBytesDone = 0L,
                                downloadBytesTotal = 0L,
                                savedArtifacts = it.savedArtifacts + (artifactKey to newRecord),
                                errorMessage = err.message ?: "Downloaded to cache, but could not save copy."
                            )
                        }
                    }
                }.onFailure { err ->
                    AutoDownloadHelper.cleanupFailedDestination(ctx, cacheDest)
                    _uiState.update {
                        it.copy(
                            downloadInProgressKey = null,
                            downloadBytesDone = 0L,
                            downloadBytesTotal = 0L,
                            errorMessage = err.message ?: "Download failed."
                        )
                    }
                }
                return@launch
            }

            // Last-resort direct stream if cache directory cannot be created
            val result = container.gitHubClient.downloadArtifactToUri(
                context = ctx,
                owner = project.repoOwner,
                repo = project.repoName,
                artifactId = artifactId,
                targetUri = targetUri,
                expectedExtension = expectedExtension,
                expectedTotalBytes = expectedSize,
                onProgress = { done, total ->
                    _uiState.update {
                        it.copy(
                            downloadBytesDone = done,
                            downloadBytesTotal = total.coerceAtLeast(if (total > 0L) done else 0L)
                        )
                    }
                }
            )
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        infoMessage = "Saved successfully!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        downloadInProgressKey = null,
                        downloadBytesDone = 0L,
                        downloadBytesTotal = 0L,
                        errorMessage = err.message ?: "Download failed."
                    )
                }
            }
        }
    }

    fun saveKeystoreToUri(targetUri: Uri) {
        val ks = _uiState.value.keystoreInfo
        if (ks == null) {
            _uiState.update { it.copy(errorMessage = "Keystore not found.") }
            return
        }
        viewModelScope.launch {
            runCatching {
                container.appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
                    out.write(ks.keystoreBytes)
                } ?: throw IllegalStateException("Could not write file")
            }.onSuccess {
                _uiState.update { it.copy(infoMessage = "keystore.jks saved successfully!") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Failed to save keystore.") }
            }
        }
    }

    fun selectHistoryBuild(buildId: Long) {
        activeBuildId = buildId
        val found = _uiState.value.buildHistory.firstOrNull { it.id == buildId }
        if (found != null) {
            _uiState.update { it.copy(build = found, geminiProposal = null) }
            refreshSavedArtifacts(found)
        }
    }

    fun updateAutoHealEnabled(enabled: Boolean) {
        updateBuildOptions(markDirtyForRepo = false) { it.copy(autoHealEnabled = enabled) }
    }

    fun updateR8MinifyEnabled(enabled: Boolean) {
        updateBuildOptions(markDirtyForRepo = true) {
            it.copy(
                r8MinifyEnabled = enabled,
                r8ShrinkResources = if (enabled) it.r8ShrinkResources else false
            )
        }
    }

    fun updateR8SafeCompatMode(enabled: Boolean) {
        updateBuildOptions(markDirtyForRepo = true) { it.copy(r8SafeCompatMode = enabled) }
    }

    fun updateR8ShrinkResources(enabled: Boolean) {
        updateBuildOptions(markDirtyForRepo = true) {
            it.copy(r8ShrinkResources = it.r8MinifyEnabled && enabled)
        }
    }

    private fun updateBuildOptions(
        markDirtyForRepo: Boolean,
        transform: (BuildOptimizationConfig) -> BuildOptimizationConfig
    ) {
        _uiState.update { current ->
            val updated = transform(current.buildOptions)
            container.securePreferences.saveProjectBuildOptions(projectId, updated)
            container.securePreferences.saveDefaultBuildOptions(updated)
            current.copy(
                buildOptions = updated,
                buildOptionsDirty = current.buildOptionsDirty || markDirtyForRepo
            )
        }
    }

    fun applyBuildOptionsToRepo() {
        val project = _uiState.value.project ?: return
        if (_uiState.value.isApplyingBuildOptions) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isApplyingBuildOptions = true, errorMessage = null, infoMessage = null)
            }
            runCatching {
                applyBuildOptionsToRepoInternal(project)
            }.onSuccess { updatedCount ->
                _uiState.update {
                    it.copy(
                        isApplyingBuildOptions = false,
                        buildOptionsDirty = false,
                        infoMessage = if (updatedCount > 0) {
                            "Updated R8 & build safety settings in repository ($updatedCount file(s))."
                        } else {
                            "Repository already matches these R8 settings."
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isApplyingBuildOptions = false,
                        errorMessage = err.message ?: "Could not update R8 settings in repository."
                    )
                }
            }
        }
    }

    private suspend fun applyBuildOptionsToRepoInternal(project: ProjectEntity): Int {
        val config = _uiState.value.buildOptions
        val owner = project.repoOwner
        val repo = project.repoName
        val branch = project.defaultBranch
        val changes = linkedMapOf<String, ByteArray>()

        // 1. Fetch app/build.gradle.kts or app/build.gradle
        val ktsPath = "app/build.gradle.kts"
        val groovyPath = "app/build.gradle"
        val ktsRes = container.gitHubClient.getFileContent(owner, repo, ktsPath, branch)
        val gradlePath: String
        val originalGradle: String
        val isKotlinDsl: Boolean
        if (ktsRes.isSuccess) {
            gradlePath = ktsPath
            originalGradle = ktsRes.getOrThrow().first
            isKotlinDsl = true
        } else {
            val groovyRes = container.gitHubClient.getFileContent(owner, repo, groovyPath, branch)
            if (groovyRes.isFailure) {
                throw IllegalStateException("Could not read app/build.gradle(.kts) from repository.")
            }
            gradlePath = groovyPath
            originalGradle = groovyRes.getOrThrow().first
            isKotlinDsl = false
        }

        val detectedPkg = BuildOptimizationPatcher.detectBasePackage(originalGradle)
        val patchedGradle = BuildOptimizationPatcher.patchBuildGradleForR8(
            content = originalGradle,
            isKotlinDsl = isKotlinDsl,
            minifyEnabled = config.r8MinifyEnabled,
            shrinkResources = config.effectiveShrinkResources
        )
        if (patchedGradle != originalGradle) {
            changes[gradlePath] = patchedGradle.toByteArray(Charsets.UTF_8)
        }

        // 2. Inject safe ProGuard keep rules when R8 is enabled
        if (config.r8MinifyEnabled) {
            val pgPath = "app/proguard-rules.pro"
            val existingRules = container.gitHubClient
                .getFileContent(owner, repo, pgPath, branch)
                .getOrNull()?.first.orEmpty()
            val updatedRules = BuildOptimizationPatcher.mergeSafeProguardRules(existingRules, detectedPkg)
            if (updatedRules != existingRules) {
                changes[pgPath] = updatedRules.toByteArray(Charsets.UTF_8)
            }
        }

        // 3. Patch gradle.properties for heap memory & safe R8 compat mode
        val propsPath = "gradle.properties"
        val existingProps = container.gitHubClient
            .getFileContent(owner, repo, propsPath, branch)
            .getOrNull()?.first.orEmpty()
        val updatedProps = BuildOptimizationPatcher.patchGradleProperties(
            content = existingProps,
            ensureAutoHealDefaults = config.autoHealEnabled,
            r8MinifyEnabled = config.r8MinifyEnabled,
            r8SafeCompatMode = config.effectiveSafeCompatMode
        )
        if (updatedProps != existingProps && updatedProps.isNotBlank()) {
            changes[propsPath] = updatedProps.toByteArray(Charsets.UTF_8)
        }

        if (changes.isEmpty()) {
            _uiState.update { it.copy(buildOptionsDirty = false) }
            return 0
        }

        val commitMsg = if (config.r8MinifyEnabled) {
            "Configure safe R8 shrink & minify via Mohasin Builder"
        } else {
            "Disable R8 shrink & minify via Mohasin Builder"
        }
        val newSha = container.gitHubClient.commitMultipleFiles(
            owner = owner,
            repo = repo,
            branch = branch,
            files = changes,
            commitMessage = commitMsg
        ).getOrThrow()

        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(lastCommitSha = newSha, updatedAt = System.currentTimeMillis())
            )
        }
        _uiState.update { it.copy(buildOptionsDirty = false) }
        return changes.size
    }

    private suspend fun attemptAutoHealCommit(
        project: ProjectEntity,
        failedBuildId: Long,
        logs: String,
        htmlUrl: String,
        attemptNumber: Int,
        maxAttempts: Int
    ): Pair<Boolean, String?> {
        val preferredEngineLabel = if (
            container.securePreferences.getAiFixerEngine() == com.example.data.local.SecurePreferences.AI_ENGINE_GROQ &&
            container.securePreferences.getGroqApiKey().isNotBlank()
        ) {
            "Groq"
        } else if (container.securePreferences.getGeminiApiKey().isNotBlank()) {
            "Gemini"
        } else {
            "AI"
        }

        val tag = "Auto-Heal ($attemptNumber/$maxAttempts)"
        _uiState.update {
            it.copy(
                isAutoHealing = true,
                infoMessage = "$tag detected a build error. Diagnosing fix with $preferredEngineLabel…"
            )
        }
        updateBuildRecord(failedBuildId) {
            it.copy(
                stepMessage = "$tag diagnosing build error with $preferredEngineLabel…",
                logText = logs,
                htmlUrl = htmlUrl.ifBlank { it.htmlUrl }
            )
        }
        BuildMonitorService.updateProgress(
            context = container.appContext,
            projectName = project.name,
            message = "$tag diagnosing build error with $preferredEngineLabel…"
        )

        val proposal = container.geminiFixService.analyzeAndProposeFix(
            owner = project.repoOwner,
            repo = project.repoName,
            branch = project.defaultBranch,
            buildLog = logs,
            previousAttempts = container.securePreferences.getAutoHealHistory(projectId),
            onProgress = { statusMsg ->
                _uiState.update { it.copy(infoMessage = "$tag: $statusMsg") }
                BuildMonitorService.updateProgress(
                    context = container.appContext,
                    projectName = project.name,
                    message = "$tag: $statusMsg"
                )
            }
        ).getOrElse { err ->
            val reason = err.message?.takeIf { it.isNotBlank() } ?: "Could not diagnose error."
            val note = "$tag skipped: $reason"
            _uiState.update {
                it.copy(
                    isAutoHealing = false,
                    infoMessage = note
                )
            }
            return false to note
        }

        val fixes = proposal.allFixes
        // Prevent looping on the exact same AI patch set across consecutive attempts
        val fixSig = computeBatchFixSignature(fixes.map { it.filePath to it.fixedContent })
        if (container.securePreferences.hasAutoHealFixSignature(projectId, fixSig)) {
            val note = "$tag stopped: AI proposed the same fix again (${fixes.joinToString(", ") { it.filePath.substringAfterLast('/') }})."
            _uiState.update {
                it.copy(
                    isAutoHealing = false,
                    infoMessage = note
                )
            }
            return false to note
        }

        val commitMsg = if (fixes.size == 1) {
            "$tag (${proposal.engineLabel}): ${proposal.filePath}"
        } else {
            "$tag (${proposal.engineLabel}): fixed ${fixes.size} files"
        }
        val commitRes = if (fixes.size == 1) {
            container.gitHubClient.commitSingleFile(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                path = proposal.filePath,
                contentBytes = proposal.fixedContent.toByteArray(Charsets.UTF_8),
                commitMessage = commitMsg
            )
        } else {
            container.gitHubClient.commitMultipleFiles(
                owner = project.repoOwner,
                repo = project.repoName,
                branch = project.defaultBranch,
                files = fixes.associate { it.filePath to it.fixedContent.toByteArray(Charsets.UTF_8) },
                commitMessage = commitMsg
            )
        }
        return commitRes.fold(
            onSuccess = { newSha ->
                container.securePreferences.recordAutoHealFixSignature(projectId, fixSig)
                val touchedFiles = fixes.joinToString(", ") { it.filePath }
                container.securePreferences.recordAutoHealAttemptNote(
                    projectId,
                    "Attempt $attemptNumber edited [$touchedFiles]: ${proposal.summaryBn.take(140)}"
                )
                container.projectRepository.getProject(projectId)?.let { latest ->
                    container.projectRepository.updateProject(
                        latest.copy(lastCommitSha = newSha, updatedAt = System.currentTimeMillis())
                    )
                }
                val fileSummary = if (fixes.size == 1) {
                    proposal.filePath
                } else {
                    "${fixes.size} files (${fixes.joinToString(", ") { it.filePath.substringAfterLast('/') }})"
                }
                _uiState.update {
                    it.copy(
                        isAutoHealing = false,
                        infoMessage = "$tag (${proposal.engineLabel}) checked project & fixed $fileSummary. Starting build…"
                    )
                }
                true to null
            },
            onFailure = { err ->
                val reason = err.message?.takeIf { it.isNotBlank() } ?: "Commit failed."
                val note = "$tag could not commit fix: $reason"
                _uiState.update {
                    it.copy(
                        isAutoHealing = false,
                        infoMessage = note
                    )
                }
                false to note
            }
        )
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private suspend fun updateStatus(
        buildId: Long,
        status: BuildStatus,
        stepIndex: Int,
        message: String
    ) {
        updateBuildRecord(buildId) {
            it.copy(
                status = status.name,
                stepIndex = stepIndex,
                stepMessage = message
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = status.name,
                    lastBuildId = buildId,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun syncStaleRunningBuilds(builds: List<BuildEntity>) {
        val project = container.projectRepository.getProject(projectId) ?: return
        val stale = builds.filter {
            it.status == BuildStatus.BUILDING.name &&
                it.runId != null &&
                it.id != activeBuildId
        }
        for (item in stale) {
            syncSingleBuildFromGitHub(project, item)
        }
    }

    private suspend fun syncSingleBuildFromGitHub(project: ProjectEntity, build: BuildEntity) {
        val runId = build.runId ?: return
        val run = container.gitHubClient
            .getWorkflowRun(project.repoOwner, project.repoName, runId)
            .getOrNull() ?: return
        if (run.status != "completed") return
        val now = System.currentTimeMillis()
        when (run.conclusion) {
            "success" -> {
                updateBuildRecord(build.id) {
                    it.copy(
                        status = BuildStatus.SUCCESS.name,
                        stepIndex = 6,
                        stepMessage = "Build succeeded.",
                        finishedAt = it.finishedAt?.takeIf { ts -> ts > 0L } ?: now,
                        htmlUrl = run.htmlUrl.ifBlank { it.htmlUrl }
                    )
                }
            }
            "cancelled" -> {
                updateBuildRecord(build.id) {
                    it.copy(
                        status = BuildStatus.CANCELLED.name,
                        stepMessage = "Workflow was cancelled.",
                        finishedAt = it.finishedAt?.takeIf { ts -> ts > 0L } ?: now,
                        htmlUrl = run.htmlUrl.ifBlank { it.htmlUrl }
                    )
                }
            }
            else -> {
                updateBuildRecord(build.id) {
                    it.copy(
                        status = BuildStatus.FAILED.name,
                        stepMessage = "Build failed (${run.conclusion ?: "failure"}).",
                        finishedAt = it.finishedAt?.takeIf { ts -> ts > 0L } ?: now,
                        htmlUrl = run.htmlUrl.ifBlank { it.htmlUrl }
                    )
                }
            }
        }
    }

    private suspend fun failBuild(
        buildId: Long,
        message: String,
        logText: String? = null,
        htmlUrl: String = "",
        postNotification: Boolean = true
    ) {
        val now = System.currentTimeMillis()
        updateBuildRecord(buildId) {
            it.copy(
                status = BuildStatus.FAILED.name,
                stepMessage = message,
                finishedAt = now,
                logText = logText ?: it.logText.ifBlank { message },
                htmlUrl = htmlUrl.ifBlank { it.htmlUrl }
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = BuildStatus.FAILED.name,
                    lastBuildId = buildId,
                    updatedAt = now
                )
            )
        }
        if (postNotification) {
            BuildMonitorService.finish(
                context = container.appContext,
                projectName = _uiState.value.project?.name.orEmpty().ifBlank { "Android App" },
                success = false,
                message = message
            )
            _uiState.update { it.copy(errorMessage = message) }
        }
    }

    private suspend fun markBuildCancelled(
        buildId: Long,
        message: String,
        htmlUrl: String = ""
    ) {
        val now = System.currentTimeMillis()
        updateBuildRecord(buildId) {
            it.copy(
                status = BuildStatus.CANCELLED.name,
                stepMessage = message,
                finishedAt = now,
                htmlUrl = htmlUrl.ifBlank { it.htmlUrl }
            )
        }
        container.projectRepository.getProject(projectId)?.let { latest ->
            container.projectRepository.updateProject(
                latest.copy(
                    lastStatus = BuildStatus.CANCELLED.name,
                    lastBuildId = buildId,
                    updatedAt = now
                )
            )
        }
        BuildMonitorService.finish(
            context = container.appContext,
            projectName = _uiState.value.project?.name.orEmpty().ifBlank { "Android App" },
            success = false,
            message = message,
            postResultNotification = false
        )
    }

    private suspend fun updateBuildRecord(
        buildId: Long,
        transform: (BuildEntity) -> BuildEntity
    ) {
        val current = container.projectRepository.getBuild(buildId) ?: return
        val updated = transform(current)
        container.projectRepository.updateBuild(updated)
    }

    override fun onCleared() {
        val wasRunning = _uiState.value.isPipelineRunning
        monitorJob?.cancel()
        if (wasRunning) {
            BuildMonitorService.finish(
                context = container.appContext,
                projectName = _uiState.value.project?.name.orEmpty(),
                success = false,
                message = "Build monitoring stopped.",
                postResultNotification = false
            )
        }
        super.onCleared()
    }

    companion object {
        const val MAX_AUTO_HEAL_ATTEMPTS = 5

        internal fun shouldRunAutoHeal(
            autoHealEnabled: Boolean,
            aiConfigured: Boolean,
            cancelledInSession: Boolean,
            alreadyHealedThisRun: Boolean,
            attemptsUsed: Int,
            maxAttempts: Int = MAX_AUTO_HEAL_ATTEMPTS,
            logs: String
        ): Boolean {
            return autoHealEnabled &&
                aiConfigured &&
                !cancelledInSession &&
                !alreadyHealedThisRun &&
                attemptsUsed < maxAttempts &&
                logs.isNotBlank() &&
                logs != "Could not load build logs."
        }

        internal fun computeFixSignature(filePath: String, fixedContent: String): String {
            return computeBatchFixSignature(listOf(filePath to fixedContent))
        }

        internal fun computeBatchFixSignature(fixes: List<Pair<String, String>>): String {
            val normalized = fixes
                .map { (path, content) ->
                    "${path.trim().replace('\\', '/').lowercase()}\n${content.replace("\r\n", "\n").trim()}"
                }
                .sorted()
                .joinToString("\n---FILE---\n")
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }.take(24)
        }
    }
}

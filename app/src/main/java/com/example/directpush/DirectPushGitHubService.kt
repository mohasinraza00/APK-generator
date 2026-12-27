package com.example.directpush

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Completely standalone GitHub REST + Git Data API client dedicated to Direct GitHub Push.
 * Uses parallel blob uploads and a single atomic tree/commit for fast pushes.
 * Shares ZERO code or state with the app's existing GitHubClient.
 */
class DirectPushGitHubService {

    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun verifyToken(token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = token.trim()
            if (cleaned.isBlank()) throw IOException("Enter your GitHub Personal Access Token.")
            val body = executeJson(
                token = cleaned,
                method = "GET",
                path = "/user"
            )
            val login = JSONObject(body).optString("login").trim()
            if (login.isBlank()) throw IOException("Could not read GitHub account login.")
            login
        }
    }

    suspend fun listRepositories(token: String): Result<List<DirectPushRepo>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = token.trim()
            if (cleaned.isBlank()) throw IOException("Verify your GitHub token first.")
            val repos = mutableListOf<DirectPushRepo>()
            for (page in 1..2) {
                val body = executeJson(
                    token = cleaned,
                    method = "GET",
                    path = "/user/repos?per_page=100&sort=updated&affiliation=owner,collaborator,organization_member&page=$page"
                )
                val arr = JSONArray(body)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fullName = obj.optString("full_name").trim()
                    val name = obj.optString("name").trim()
                    val owner = obj.optJSONObject("owner")?.optString("login").orEmpty().trim()
                    if (fullName.isBlank() || name.isBlank() || owner.isBlank()) continue
                    repos.add(
                        DirectPushRepo(
                            name = name,
                            fullName = fullName,
                            owner = owner,
                            defaultBranch = obj.optString("default_branch").ifBlank { "main" },
                            isPrivate = obj.optBoolean("private", false),
                            htmlUrl = obj.optString("html_url").ifBlank { "https://github.com/$fullName" }
                        )
                    )
                }
                if (arr.length() < 100) break
            }
            repos
        }
    }

    suspend fun createRepository(
        token: String,
        repoName: String,
        isPrivate: Boolean,
        description: String
    ): Result<DirectPushRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanedToken = token.trim()
            val error = DirectPushHelpers.validateRepoName(repoName)
            if (error != null) throw IOException(error)

            val payload = JSONObject().apply {
                put("name", repoName.trim())
                put("private", isPrivate)
                put("auto_init", true)
                if (description.isNotBlank()) put("description", description.trim())
            }
            val body = executeJson(
                token = cleanedToken,
                method = "POST",
                path = "/user/repos",
                payload = payload.toString()
            )
            val obj = JSONObject(body)
            val fullName = obj.optString("full_name")
            val owner = obj.optJSONObject("owner")?.optString("login").orEmpty()
            DirectPushRepo(
                name = obj.optString("name", repoName.trim()),
                fullName = fullName,
                owner = owner,
                defaultBranch = obj.optString("default_branch").ifBlank { "main" },
                isPrivate = obj.optBoolean("private", isPrivate),
                htmlUrl = obj.optString("html_url").ifBlank { "https://github.com/$fullName" }
            )
        }
    }

    suspend fun pushFilesFast(
        token: String,
        repo: DirectPushRepo,
        branch: String,
        commitMessage: String,
        files: List<DirectPushFile>,
        includeManualWorkflow: Boolean,
        onProgress: (phase: DirectPushPhase, doneFiles: Int, totalFiles: Int, doneBytes: Long, totalBytes: Long, speedBytesPerSec: Double) -> Unit
    ): Result<DirectPushResult> = withContext(Dispatchers.IO) {
        runCatching {
            val startMs = System.currentTimeMillis()
            val cleanedToken = token.trim()
            if (cleanedToken.isBlank()) throw IOException("GitHub token is missing.")
            if (files.isEmpty()) throw IOException("No files selected to push.")

            val targetBranch = branch.trim().ifBlank { repo.defaultBranch.ifBlank { "main" } }
            val encodedBranch = encodeSegment(targetBranch)
            val finalMessage = commitMessage.trim().ifBlank { "Direct upload of project files" }

            val allFiles = files.toMutableList()
            if (includeManualWorkflow &&
                allFiles.none { it.path.equals(DirectPushHelpers.MANUAL_WORKFLOW_PATH, ignoreCase = true) }
            ) {
                allFiles.add(
                    DirectPushFile(
                        path = DirectPushHelpers.MANUAL_WORKFLOW_PATH,
                        bytes = DirectPushHelpers.manualBuildWorkflowYaml().toByteArray(Charsets.UTF_8)
                    )
                )
            }

            val totalFiles = allFiles.size
            val totalBytes = allFiles.sumOf { it.bytes.size.toLong() }

            onProgress(DirectPushPhase.FINALIZING_COMMIT, 0, totalFiles, 0L, totalBytes, 0.0)

            // 1. Resolve branch head commit (or initialize an empty repository cleanly)
            var headCommitSha = tryGetBranchHeadSha(cleanedToken, repo.owner, repo.name, encodedBranch)
            if (headCommitSha == null) {
                val defaultBranchHead = tryGetBranchHeadSha(
                    cleanedToken,
                    repo.owner,
                    repo.name,
                    encodeSegment(repo.defaultBranch.ifBlank { "main" })
                )
                if (defaultBranchHead != null) {
                    // Create requested branch from existing default branch
                    createBranchRef(cleanedToken, repo.owner, repo.name, targetBranch, defaultBranchHead)
                    headCommitSha = defaultBranchHead
                } else {
                    // Repository is completely empty: seed initial README so Git Data API works
                    seedEmptyRepo(cleanedToken, repo.owner, repo.name, targetBranch)
                    headCommitSha = tryGetBranchHeadSha(cleanedToken, repo.owner, repo.name, encodedBranch)
                        ?: throw IOException("Could not initialize branch \"$targetBranch\".")
                }
            }

            val baseTreeSha = JSONObject(
                executeJson(
                    token = cleanedToken,
                    method = "GET",
                    path = "/repos/${repo.owner}/${repo.name}/git/commits/$headCommitSha"
                )
            ).getJSONObject("tree").getString("sha")

            // 2. Upload all blobs in parallel (up to 6 concurrent streams for fast reliable push)
            val semaphore = Semaphore(MAX_CONCURRENT_UPLOADS)
            val doneFiles = AtomicInteger(0)
            val doneBytes = AtomicLong(0L)
            val uploadStartMs = System.currentTimeMillis()

            val treeEntries = coroutineScope {
                allFiles.map { file ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val blobSha = uploadBlobWithRetry(
                                token = cleanedToken,
                                owner = repo.owner,
                                repo = repo.name,
                                bytes = file.bytes
                            )
                            val countNow = doneFiles.incrementAndGet()
                            val bytesNow = doneBytes.addAndGet(file.bytes.size.toLong())
                            val elapsedSec = ((System.currentTimeMillis() - uploadStartMs).coerceAtLeast(100L)) / 1000.0
                            onProgress(
                                DirectPushPhase.PUSHING_BLOBS,
                                countNow,
                                totalFiles,
                                bytesNow,
                                totalBytes,
                                bytesNow / elapsedSec
                            )
                            val mode = if (DirectPushHelpers.isExecutableScript(file.path)) "100755" else "100644"
                            JSONObject().apply {
                                put("path", file.path)
                                put("mode", mode)
                                put("type", "blob")
                                put("sha", blobSha)
                            }
                        }
                    }
                }.awaitAll()
            }

            // 3. Create single tree, commit, and fast-forward branch reference
            val elapsedUploadSec = ((System.currentTimeMillis() - uploadStartMs).coerceAtLeast(100L)) / 1000.0
            onProgress(
                DirectPushPhase.FINALIZING_COMMIT,
                totalFiles,
                totalFiles,
                totalBytes,
                totalBytes,
                totalBytes / elapsedUploadSec
            )

            val treeArray = JSONArray().apply {
                treeEntries.forEach { put(it) }
            }
            val treeBody = JSONObject().apply {
                put("base_tree", baseTreeSha)
                put("tree", treeArray)
            }
            val newTreeSha = JSONObject(
                executeJson(
                    token = cleanedToken,
                    method = "POST",
                    path = "/repos/${repo.owner}/${repo.name}/git/trees",
                    payload = treeBody.toString()
                )
            ).getString("sha")

            val commitBody = JSONObject().apply {
                put("message", finalMessage)
                put("tree", newTreeSha)
                put("parents", JSONArray().put(headCommitSha))
            }
            val newCommitSha = JSONObject(
                executeJson(
                    token = cleanedToken,
                    method = "POST",
                    path = "/repos/${repo.owner}/${repo.name}/git/commits",
                    payload = commitBody.toString()
                )
            ).getString("sha")

            val refPatchBody = JSONObject().apply {
                put("sha", newCommitSha)
                put("force", false)
            }
            executeJson(
                token = cleanedToken,
                method = "PATCH",
                path = "/repos/${repo.owner}/${repo.name}/git/refs/heads/$encodedBranch",
                payload = refPatchBody.toString()
            )

            val durationMs = System.currentTimeMillis() - startMs
            val workflowIncluded = includeManualWorkflow ||
                allFiles.any { it.path.equals(DirectPushHelpers.MANUAL_WORKFLOW_PATH, ignoreCase = true) }

            DirectPushResult(
                repoFullName = repo.fullName,
                branch = targetBranch,
                htmlUrl = "${repo.htmlUrl}/tree/$encodedBranch",
                actionsUrl = "${repo.htmlUrl}/actions",
                commitSha = newCommitSha,
                filesUploaded = totalFiles,
                totalBytes = totalBytes,
                durationMs = durationMs,
                workflowIncluded = workflowIncluded
            )
        }
    }

    private fun tryGetBranchHeadSha(
        token: String,
        owner: String,
        repo: String,
        encodedBranch: String
    ): String? {
        val req = Request.Builder()
            .url("$API_BASE/repos/$owner/$repo/git/ref/heads/$encodedBranch")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            return when {
                resp.isSuccessful -> JSONObject(body).optJSONObject("object")?.optString("sha")?.takeIf { it.isNotBlank() }
                resp.code == 404 || resp.code == 409 -> null
                else -> throw IOException(formatHttpError(resp.code, body))
            }
        }
    }

    private fun createBranchRef(
        token: String,
        owner: String,
        repo: String,
        branch: String,
        sha: String
    ) {
        val payload = JSONObject().apply {
            put("ref", "refs/heads/$branch")
            put("sha", sha)
        }
        executeJson(
            token = token,
            method = "POST",
            path = "/repos/$owner/$repo/git/refs",
            payload = payload.toString()
        )
    }

    private fun seedEmptyRepo(
        token: String,
        owner: String,
        repo: String,
        branch: String
    ) {
        val readmeB64 = Base64.encodeToString(
            "# $repo\n\nPushed via Direct GitHub Push for manual builds.\n".toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )
        val payload = JSONObject().apply {
            put("message", "Initialize repository")
            put("content", readmeB64)
            put("branch", branch)
        }
        executeJson(
            token = token,
            method = "PUT",
            path = "/repos/$owner/$repo/contents/README.md",
            payload = payload.toString()
        )
    }

    private suspend fun uploadBlobWithRetry(
        token: String,
        owner: String,
        repo: String,
        bytes: ByteArray
    ): String {
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val payload = JSONObject().apply {
            put("content", encoded)
            put("encoding", "base64")
        }.toString()

        var lastError: Exception? = null
        for (attempt in 1..3) {
            try {
                val resBody = executeJson(
                    token = token,
                    method = "POST",
                    path = "/repos/$owner/$repo/git/blobs",
                    payload = payload
                )
                return JSONObject(resBody).getString("sha")
            } catch (e: IOException) {
                lastError = e
                val msg = e.message.orEmpty()
                val retryable = msg.contains("429") ||
                    msg.contains("500") ||
                    msg.contains("502") ||
                    msg.contains("503") ||
                    msg.contains("504") ||
                    msg.contains("timeout", ignoreCase = true) ||
                    msg.contains("rate limit", ignoreCase = true)
                if (!retryable || attempt == 3) throw e
                delay(attempt * 1_100L)
            }
        }
        throw lastError ?: IOException("Failed to upload file blob.")
    }

    private fun executeJson(
        token: String,
        method: String,
        path: String,
        payload: String? = null
    ): String {
        val builder = Request.Builder()
            .url("$API_BASE$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")

        val body = payload?.toRequestBody(jsonMedia)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: "".toRequestBody(jsonMedia))
            "PUT" -> builder.put(body ?: "".toRequestBody(jsonMedia))
            "PATCH" -> builder.patch(body ?: "".toRequestBody(jsonMedia))
            else -> error("Unsupported HTTP method: $method")
        }

        client.newCall(builder.build()).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException(formatHttpError(resp.code, respBody))
            }
            return respBody
        }
    }

    private fun formatHttpError(code: Int, body: String): String {
        val msg = runCatching { JSONObject(body).optString("message") }.getOrDefault("").trim()
        return when (code) {
            401 -> "Invalid or expired GitHub token."
            403 -> if (msg.isNotBlank()) "Access denied: $msg" else "Token lacks repo/workflow permission."
            404 -> if (msg.isNotBlank()) "Not found: $msg" else "Repository or branch not found."
            409 -> if (msg.isNotBlank()) "Conflict: $msg" else "Repository state conflict. Retry push."
            422 -> if (msg.isNotBlank()) "Rejected: $msg" else "GitHub rejected this request."
            else -> if (msg.isNotBlank()) "GitHub error ($code): $msg" else "GitHub error (HTTP $code)."
        }
    }

    private fun encodeSegment(value: String): String =
        value.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    companion object {
        private const val API_BASE = "https://api.github.com"
        private const val MAX_CONCURRENT_UPLOADS = 6
    }
}

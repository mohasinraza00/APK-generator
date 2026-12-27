package com.example.data.remote

import com.example.data.local.SecurePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException

data class GeminiFileFix(
    val filePath: String,
    val summary: String,
    val fixedContent: String
)

data class GeminiFixProposal(
    val filePath: String,
    val summaryBn: String,
    val errorCauseBn: String,
    val fixedContent: String,
    val engineLabel: String = "AI",
    val additionalFixes: List<GeminiFileFix> = emptyList()
) {
    val allFixes: List<GeminiFileFix>
        get() = listOf(GeminiFileFix(filePath, summaryBn, fixedContent)) + additionalFixes
}

private data class AiEngineCandidate(
    val id: String,
    val label: String,
    val apiKey: String,
    val preferredModel: String
)

class GeminiFixService(
    private val securePrefs: SecurePreferences,
    private val gitHubClient: GitHubClient
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun analyzeAndProposeFix(
        owner: String,
        repo: String,
        branch: String,
        buildLog: String,
        previousAttempts: List<String> = emptyList(),
        onProgress: (String) -> Unit = {}
    ): Result<GeminiFixProposal> = withContext(Dispatchers.IO) {
        runCatching {
            val candidates = buildEngineCandidates()
            if (candidates.isEmpty()) {
                throw IOException("AI API key is missing. Add a Gemini or Groq key in API Settings.")
            }

            // 1. Extract targeted error lines + tail so free-tier token limits aren't exceeded
            val focusedLog = extractRelevantBuildErrorLog(buildLog, maxChars = 10_000)
            val compactLogForGroq = extractRelevantBuildErrorLog(buildLog, maxChars = 6_500)

            // 2. Grab repository file paths, drop binaries, and boost files referenced in the error log
            val allRepoPaths = gitHubClient.listRepoFiles(owner, repo, branch)
                .getOrDefault(emptyList())
                .map { it.path }
            val prioritizedPaths = prioritizeRepoPaths(
                paths = allRepoPaths,
                maxCount = 300,
                buildLog = focusedLog
            )

            // Cache fetched file contents across engine retries to avoid duplicate GitHub calls
            val fileContentCache = mutableMapOf<String, String>()
            val engineErrors = mutableListOf<String>()

            for (engine in candidates) {
                val logForEngine = if (engine.id == SecurePreferences.AI_ENGINE_GROQ) {
                    compactLogForGroq
                } else {
                    focusedLog
                }

                val attempt = runCatching {
                    runSingleEngineFix(
                        engine = engine,
                        owner = owner,
                        repo = repo,
                        branch = branch,
                        allRepoPaths = allRepoPaths,
                        prioritizedPaths = prioritizedPaths,
                        buildLog = logForEngine,
                        previousAttempts = previousAttempts,
                        fileContentCache = fileContentCache,
                        onProgress = onProgress
                    )
                }

                val proposal = attempt.getOrNull()
                if (proposal != null) {
                    return@runCatching proposal
                }

                val reason = attempt.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: "Unknown error"
                engineErrors.add("${engine.label}: $reason")
            }

            throw IOException(engineErrors.joinToString(" | "))
        }
    }

    private fun buildEngineCandidates(): List<AiEngineCandidate> {
        val preferredEngine = securePrefs.getAiFixerEngine()
        val geminiKey = securePrefs.getGeminiApiKey()
        val groqKey = securePrefs.getGroqApiKey()

        val gemini = geminiKey.takeIf { it.isNotBlank() }?.let {
            AiEngineCandidate(
                id = SecurePreferences.AI_ENGINE_GEMINI,
                label = "Gemini",
                apiKey = it,
                preferredModel = securePrefs.getGeminiModel()
            )
        }
        val groq = groqKey.takeIf { it.isNotBlank() }?.let {
            AiEngineCandidate(
                id = SecurePreferences.AI_ENGINE_GROQ,
                label = "Groq",
                apiKey = it,
                preferredModel = securePrefs.getGroqModel()
            )
        }

        return if (preferredEngine == SecurePreferences.AI_ENGINE_GROQ) {
            listOfNotNull(groq, gemini)
        } else {
            listOfNotNull(gemini, groq)
        }
    }

    private suspend fun runSingleEngineFix(
        engine: AiEngineCandidate,
        owner: String,
        repo: String,
        branch: String,
        allRepoPaths: List<String>,
        prioritizedPaths: List<String>,
        buildLog: String,
        previousAttempts: List<String>,
        fileContentCache: MutableMap<String, String>,
        onProgress: (String) -> Unit
    ): GeminiFixProposal {
        val fileListText = if (prioritizedPaths.isNotEmpty()) {
            prioritizedPaths.joinToString("\n")
        } else {
            "(Repository file list unavailable; infer standard Android Gradle path from the error log.)"
        }
        val gradleRuntimeHint = detectGradleRuntimeHint(buildLog)
        val envSection = if (gradleRuntimeHint.isNotBlank()) "\nEnvironment note:\n$gradleRuntimeHint\n" else ""
        val priorAttemptsSection = formatPreviousAttempts(previousAttempts)

        // Step A: Full-project scan to identify ALL files (up to 5) that need fixes together
        onProgress("Scanning full project (${allRepoPaths.size} files) with ${engine.label}…")
        val diagnosePrompt = """
You are an expert Android Gradle, XML & Kotlin build engineer.
Perform a full-project diagnosis of this GitHub Actions Gradle build failure log and repository files list.
Identify ALL files (up to $MAX_FILES_PER_SCAN files) that need to be modified to fix every error shown in the log and any closely related issue.
$envSection$priorAttemptsSection
Repository files:
$fileListText

Build failure log:
```
$buildLog
```

Respond ONLY with a valid JSON object (no markdown fences, no commentary) with these exact keys:
{
  "filePaths": ["exact/relative/path1", "exact/relative/path2"],
  "errorCause": "short English summary of all detected errors (1-3 sentences)"
}
""".trimIndent()

        val diagJsonText = callEngine(engine, diagnosePrompt, jsonMode = true)
        val diagObj = parseJsonObject(diagJsonText, "${engine.label} returned invalid diagnosis JSON.")
        val errorCause = diagObj.optString("errorCause")
            .ifBlank { diagObj.optString("errorCauseBn") }
            .ifBlank { "Build error detected in log output." }

        val aiPaths = buildList {
            val arr = diagObj.optJSONArray("filePaths")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i).trim()
                    if (p.isNotBlank()) add(resolveTargetPath(p, allRepoPaths))
                }
            }
            val single = diagObj.optString("filePath").trim()
            if (single.isNotBlank()) add(resolveTargetPath(single, allRepoPaths))
        }
        val logMentionedPaths = extractMentionedRepoPaths(allRepoPaths, buildLog, maxCount = MAX_FILES_PER_SCAN)
        val baseTargetPaths = (aiPaths + logMentionedPaths)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_FILES_PER_SCAN)
        val targetPaths = expandWithGradleContextPaths(baseTargetPaths, allRepoPaths, buildLog)

        if (targetPaths.isEmpty()) {
            throw IOException("Could not identify any file causing the error.")
        }

        // Step B: Fetch exact current content of ALL candidate files (cached across fallbacks)
        onProgress("Inspecting ${targetPaths.size} project file(s) with ${engine.label}…")
        val totalBudget = if (engine.id == SecurePreferences.AI_ENGINE_GROQ) {
            MAX_GROQ_TOTAL_FILE_CHARS
        } else {
            MAX_GEMINI_TOTAL_FILE_CHARS
        }
        val loadedFiles = linkedMapOf<String, String>()
        val fetchErrors = mutableListOf<String>()
        var usedChars = 0

        for (path in targetPaths) {
            val content = fileContentCache[path] ?: run {
                val res = gitHubClient.getFileContent(owner, repo, path, branch)
                if (res.isSuccess) {
                    val text = res.getOrThrow().first
                    fileContentCache[path] = text
                    text
                } else {
                    fetchErrors.add("$path: ${res.exceptionOrNull()?.message}")
                    null
                }
            } ?: continue

            if (content.length > MAX_SINGLE_FILE_CHARS) continue
            if (loadedFiles.isNotEmpty() && usedChars + content.length > totalBudget) continue
            loadedFiles[path] = content
            usedChars += content.length
        }

        if (loadedFiles.isEmpty()) {
            throw IOException(
                "Failed to read candidate file(s): ${fetchErrors.joinToString("; ").ifBlank { targetPaths.joinToString(", ") }}"
            )
        }

        // Step C: Attempt holistic multi-file fix across ALL inspected project files in one pass
        val validFixes = linkedMapOf<String, GeminiFileFix>()
        var batchOverallSummary = ""

        if (loadedFiles.size > 1) {
            onProgress("Fixing ${loadedFiles.size} file(s) together with ${engine.label}…")
            val bundleText = loadedFiles.entries.joinToString("\n\n") { (path, content) ->
                "=== FILE: $path ===\n```\n$content\n```"
            }
            val batchGradleGuidance = buildGradleGuidance(loadedFiles.keys, buildLog)
            val batchFixPrompt = """
You are an expert Android Gradle, XML & Kotlin build engineer.
Inspect ALL files below together and fix ALL build errors (plus any directly related cross-file issues) in one coordinated update.

Error cause: $errorCause
$envSection$priorAttemptsSection
Inspected project files:
$bundleText

Build failure log:
```
$buildLog
```

CRITICAL RULES:
- Return ONLY the files that need changes, each with COMPLETE corrected file content ready to replace the file verbatim.
- Do NOT wrap fixedContent in markdown fences (no ```xml or ```).
- Do NOT omit unchanged lines or use placeholders like "// ... rest of file ...".
- For XML files: return strictly well-formed Android XML with no BOM/text before <?xml, escape '&' as '&amp;', apostrophes in strings.xml as "\'", and close every tag.
$batchGradleGuidance- Make the smallest surgical changes needed across these files to make the build pass.

Respond ONLY with a valid JSON object (no markdown fences, no commentary) with these exact keys:
{
  "summary": "short English summary of all fixes applied (1-3 sentences)",
  "fixes": [
    {
      "filePath": "exact relative path from the files above",
      "summary": "short explanation for this file",
      "fixedContent": "the COMPLETE corrected file content"
    }
  ]
}
""".trimIndent()

            val batchAttempt = runCatching {
                val jsonText = callEngine(engine, batchFixPrompt, jsonMode = true)
                val obj = parseJsonObject(jsonText, "${engine.label} returned invalid batch fix JSON.")
                batchOverallSummary = obj.optString("summary").ifBlank { obj.optString("summaryBn") }
                val arr = obj.optJSONArray("fixes")
                    ?: throw IOException("${engine.label} batch response missing 'fixes' array.")
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val rawP = item.optString("filePath").trim()
                    if (rawP.isBlank()) continue
                    val resolved = resolveTargetPath(rawP, loadedFiles.keys.toList())
                    val original = loadedFiles[resolved] ?: continue
                    val cleaned = cleanFixedFileContent(item.optString("fixedContent"), resolved)
                    val validationErr = validateFixedContent(original, cleaned, resolved, buildLog)
                    if (validationErr == null) {
                        val fileSummary = item.optString("summary")
                            .ifBlank { "Updated $resolved to resolve build error." }
                        validFixes[resolved] = GeminiFileFix(resolved, fileSummary, cleaned)
                    }
                }
            }
            if (batchAttempt.isFailure) {
                batchOverallSummary = ""
            }
        }

        // Step D: If single-file scan OR batch fix produced nothing valid, fix candidates individually with 1 repair retry
        val lastValidationErrors = mutableListOf<String>()
        if (validFixes.isEmpty()) {
            val primaryCandidates = loadedFiles.entries
                .sortedByDescending { (path, _) -> baseTargetPaths.contains(path) }
            for ((targetPath, originalContent) in primaryCandidates) {
                onProgress("Fixing $targetPath with ${engine.label}…")
                val singleRes = runCatching {
                    fixSingleFileWithRetry(
                        engine = engine,
                        targetPath = targetPath,
                        originalContent = originalContent,
                        errorCause = errorCause,
                        buildLog = buildLog,
                        envSection = envSection,
                        priorAttemptsSection = priorAttemptsSection
                    )
                }
                val fix = singleRes.getOrNull()
                if (fix != null) {
                    validFixes[targetPath] = fix
                    if (loadedFiles.size == 1) break
                } else {
                    singleRes.exceptionOrNull()?.message?.let { lastValidationErrors.add("$targetPath: $it") }
                }
            }
        }

        val fixesList = validFixes.values.toList()
        if (fixesList.isEmpty()) {
            throw IOException(
                lastValidationErrors.joinToString(" | ").ifBlank {
                    "AI could not produce a valid fix for any inspected file."
                }
            )
        }

        val primary = fixesList.first()
        val combinedSummary = when {
            fixesList.size == 1 -> primary.summary
            batchOverallSummary.isNotBlank() -> batchOverallSummary
            else -> "Fixed ${fixesList.size} files: ${fixesList.joinToString(", ") { it.filePath }}"
        }

        return GeminiFixProposal(
            filePath = primary.filePath,
            summaryBn = combinedSummary,
            errorCauseBn = errorCause,
            fixedContent = primary.fixedContent,
            engineLabel = engine.label,
            additionalFixes = fixesList.drop(1)
        )
    }

    private fun fixSingleFileWithRetry(
        engine: AiEngineCandidate,
        targetPath: String,
        originalContent: String,
        errorCause: String,
        buildLog: String,
        envSection: String = "",
        priorAttemptsSection: String = ""
    ): GeminiFileFix {
        val xmlGuidance = if (targetPath.endsWith(".xml", ignoreCase = true)) {
            """
- XML RULES: Return strictly well-formed Android XML with NO markdown fences and NO text/BOM before <?xml.
- Escape literal '&' as '&amp;', unescaped apostrophes in strings.xml as "\'", and ensure every tag is properly closed.
- Preserve existing xmlns:* namespaces and resource IDs unless the error explicitly names them.
""".trimIndent() + "\n"
        } else {
            ""
        }
        val gradleGuidance = buildGradleGuidance(listOf(targetPath), buildLog)

        var lastValidationError: String? = null
        var lastCandidateContent = ""
        var lastSummary = ""

        for (attempt in 0..1) {
            val retryNote = if (attempt == 1 && !lastValidationError.isNullOrBlank()) {
                """

PREVIOUS ATTEMPT REJECTED:
$lastValidationError
Please fix that issue and return the COMPLETE, valid file content for $targetPath.
""".trimEnd()
            } else {
                ""
            }

            val fixPrompt = """
You are an expert Android Gradle, XML & Kotlin build engineer.
Fix the build error in the file below based on the GitHub Actions failure log.

Error cause: $errorCause
File path: $targetPath
$envSection$priorAttemptsSection
Current file content:
```
$originalContent
```

Build failure log:
```
$buildLog
```
$retryNote

CRITICAL RULES:
- Return the COMPLETE corrected file content ready to replace the file verbatim.
- Do NOT wrap fixedContent in markdown fences (no ```xml or ```).
- Do NOT omit unchanged lines or use placeholders like "// ... rest of file ...".
- Make the smallest surgical change required to fix the build failure.
$xmlGuidance$gradleGuidance
Respond ONLY with a valid JSON object (no markdown fences, no commentary) with these exact keys:
{
  "summary": "short English summary of the exact fix applied (1-2 sentences)",
  "fixedContent": "the COMPLETE corrected file content"
}
""".trimIndent()

            val fixJsonText = callEngine(engine, fixPrompt, jsonMode = true)
            val fixObj = parseJsonObject(fixJsonText, "${engine.label} returned invalid fix JSON.")
            val rawFixed = fixObj.optString("fixedContent")
            val cleanedFixed = cleanFixedFileContent(rawFixed, targetPath)
            val summary = fixObj.optString("summary")
                .ifBlank { fixObj.optString("summaryBn") }
                .ifBlank { "Updated $targetPath to resolve the build failure." }

            val validationError = validateFixedContent(originalContent, cleanedFixed, targetPath, buildLog)
            if (validationError == null) {
                return GeminiFileFix(
                    filePath = targetPath,
                    summary = summary,
                    fixedContent = cleanedFixed
                )
            }
            lastValidationError = validationError
            lastCandidateContent = cleanedFixed
            lastSummary = summary
        }

        throw IOException(
            lastValidationError
                ?: "AI returned invalid content for $targetPath ($lastSummary, ${lastCandidateContent.length} chars)."
        )
    }

    private fun callEngine(
        engine: AiEngineCandidate,
        prompt: String,
        jsonMode: Boolean
    ): String {
        return if (engine.id == SecurePreferences.AI_ENGINE_GROQ) {
            callGroqWithFallback(engine.apiKey, engine.preferredModel, prompt, jsonMode)
        } else {
            callGeminiWithFallback(engine.apiKey, engine.preferredModel, prompt, jsonMode)
        }
    }

    private fun callGeminiWithFallback(
        apiKey: String,
        preferredModel: String,
        prompt: String,
        jsonMode: Boolean
    ): String {
        val models = (listOf(preferredModel) + GEMINI_FALLBACK_MODELS)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        var lastError: IOException? = null
        for (model in models) {
            try {
                return callGemini(
                    apiKey = apiKey,
                    model = model,
                    prompt = prompt,
                    jsonMode = jsonMode,
                    includeTemperature = !model.startsWith("gemini-3")
                )
            } catch (e: ModelRetryableException) {
                lastError = e
                continue
            } catch (e: IOException) {
                // Retry once without temperature or responseMimeType if a model rejects them
                val msg = e.message.orEmpty().lowercase()
                if (e is BadRequestException &&
                    (msg.contains("temperature") || msg.contains("responsemimetype") || msg.contains("json"))
                ) {
                    return callGemini(
                        apiKey = apiKey,
                        model = model,
                        prompt = prompt,
                        jsonMode = !msg.contains("responsemimetype") && jsonMode,
                        includeTemperature = false
                    )
                }
                throw e
            }
        }
        throw lastError ?: IOException("No active Gemini model available.")
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        prompt: String,
        jsonMode: Boolean,
        includeTemperature: Boolean
    ): String {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            if (jsonMode || includeTemperature) {
                put(
                    "generationConfig",
                    JSONObject().apply {
                        if (jsonMode) put("responseMimeType", "application/json")
                        if (includeTemperature) put("temperature", 0.2)
                    }
                )
            }
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = parseApiErrorDetail(body)
                val lower = detail.lowercase()
                if (resp.code == 404 ||
                    lower.contains("not found") ||
                    lower.contains("deprecated") ||
                    lower.contains("no longer available") ||
                    lower.contains("not supported for generatecontent")
                ) {
                    throw ModelRetryableException(
                        "Gemini model '$model' unavailable (${detail.ifBlank { "HTTP ${resp.code}" }})"
                    )
                }
                if (resp.code == 400) {
                    val base = if (lower.contains("api key")) {
                        "Invalid Gemini API key"
                    } else {
                        "Gemini request error (HTTP 400)"
                    }
                    throw BadRequestException(withDetail(base, detail))
                }
                val hint = when (resp.code) {
                    401, 403 -> withDetail("Invalid Gemini API key or missing permission", detail)
                    413 -> withDetail("Build log is too large for Gemini", detail)
                    429 -> withDetail("Gemini quota/rate limit reached", detail)
                    else -> withDetail("Gemini API error (HTTP ${resp.code})", detail)
                }
                throw IOException(hint)
            }
            val root = JSONObject(body)
            val candidates = root.optJSONArray("candidates")
                ?: throw IOException("No response received from Gemini.")
            val first = candidates.optJSONObject(0)
                ?: throw IOException("Empty response from Gemini.")
            val parts = first.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IOException("Could not parse Gemini response.")
            return buildString {
                for (i in 0 until parts.length()) {
                    val partObj = parts.optJSONObject(i) ?: continue
                    if (partObj.optBoolean("thought", false)) continue
                    append(partObj.optString("text"))
                }
            }.ifBlank {
                parts.optJSONObject(0)?.optString("text").orEmpty()
            }
        }
    }

    private fun callGroqWithFallback(
        apiKey: String,
        preferredModel: String,
        prompt: String,
        jsonMode: Boolean
    ): String {
        val models = (listOf(preferredModel) + GROQ_FALLBACK_MODELS)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        var lastError: IOException? = null
        for (model in models) {
            try {
                return callGroq(apiKey, model, prompt, jsonMode)
            } catch (e: ModelRetryableException) {
                lastError = e
                continue
            } catch (e: BadRequestException) {
                val lower = e.message.orEmpty().lowercase()
                if (jsonMode && (lower.contains("response_format") || lower.contains("json_object") || lower.contains("json"))) {
                    try {
                        return callGroq(apiKey, model, prompt, jsonMode = false)
                    } catch (retryErr: ModelRetryableException) {
                        lastError = retryErr
                        continue
                    }
                }
                throw e
            }
        }
        throw lastError ?: IOException("No active Groq model available.")
    }

    private fun callGroq(
        apiKey: String,
        model: String,
        prompt: String,
        jsonMode: Boolean
    ): String {
        val endpoint = "https://api.groq.com/openai/v1/chat/completions"
        val payload = JSONObject().apply {
            put("model", model)
            put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", prompt)
                )
            )
            put("temperature", 0.2)
            if (jsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = parseApiErrorDetail(body)
                val lower = detail.lowercase()
                if (resp.code == 404 ||
                    lower.contains("model_not_found") ||
                    lower.contains("does not exist") ||
                    lower.contains("decommissioned") ||
                    lower.contains("deprecated")
                ) {
                    throw ModelRetryableException(
                        "Groq model '$model' unavailable (${detail.ifBlank { "HTTP ${resp.code}" }})"
                    )
                }
                if (resp.code == 400) {
                    throw BadRequestException(withDetail("Groq request error (HTTP 400)", detail))
                }
                val hint = when (resp.code) {
                    401, 403 -> withDetail("Invalid Groq API key or missing permission", detail)
                    413 -> withDetail("Build log is too large for Groq free tier", detail)
                    429 -> withDetail("Groq quota/rate limit reached", detail)
                    else -> withDetail("Groq API error (HTTP ${resp.code})", detail)
                }
                throw IOException(hint)
            }
            val root = JSONObject(body)
            val choices = root.optJSONArray("choices")
                ?: throw IOException("No response received from Groq.")
            val first = choices.optJSONObject(0)
                ?: throw IOException("Empty response from Groq.")
            return first.optJSONObject("message")?.optString("content").orEmpty()
        }
    }

    private fun parseJsonObject(raw: String, fallbackError: String): JSONObject {
        val extracted = extractJsonObject(raw)
        return try {
            JSONObject(extracted)
        } catch (e: Exception) {
            throw IOException(fallbackError, e)
        }
    }

    private class ModelRetryableException(message: String) : IOException(message)
    private class BadRequestException(message: String) : IOException(message)

    companion object {
        const val MAX_FILES_PER_SCAN = 5
        private const val MAX_SINGLE_FILE_CHARS = 60_000
        private const val MAX_GEMINI_TOTAL_FILE_CHARS = 120_000
        private const val MAX_GROQ_TOTAL_FILE_CHARS = 30_000

        val GEMINI_FALLBACK_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-2.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-2.5-flash"
        )

        val GROQ_FALLBACK_MODELS = listOf(
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b",
            "qwen/qwen3.8-27b"
        )

        private val BINARY_EXTENSIONS = setOf(
            "png", "jpg", "jpeg", "webp", "gif", "ico", "bmp", "svgz",
            "jar", "so", "jks", "keystore", "p12", "pfx",
            "ttf", "otf", "woff", "woff2",
            "mp3", "mp4", "wav", "ogg", "m4a", "webm",
            "zip", "aab", "apk", "pdf", "class", "dex", "bin"
        )

        private val ERROR_KEYWORDS = listOf(
            "failure:",
            "what went wrong",
            "script compilation error",
            "execution failed for task",
            "error:",
            "fatal error",
            "e: ",
            "caused by:",
            "exception",
            "saxparseexception",
            "xmlpullparser",
            "not well-formed",
            "malformed",
            "must be terminated",
            "content is not allowed in prolog",
            "duplicate attribute",
            "resource compilation failed",
            "failed linking file resources",
            "unresolved reference",
            "compileroptions",
            "jvmtarget",
            ".gradle.kts:",
            ".gradle:",
            "gradlew not found",
            "generating wrapper",
            "could not resolve",
            "could not find",
            "duplicate class",
            "manifest merger failed",
            "aapt",
            ".xml:",
            "res/layout/",
            "res/values/",
            "res/xml/",
            "res/drawable/",
            "compilation error",
            "syntax error",
            "java.lang.",
            "incompatible",
            "no matching variant",
            "compilesdk",
            "minsdk",
            "process completed with exit code",
            "gradle build daemon disappeared"
        )

        private val STACKTRACE_NOISE_PREFIXES = listOf(
            "at org.gradle.",
            "at java.",
            "at javax.",
            "at sun.",
            "at jdk.",
            "at kotlin."
        )

        private val GRADLE_CONTEXT_CANDIDATES = listOf(
            "gradle/libs.versions.toml",
            "build.gradle.kts",
            "build.gradle",
            "settings.gradle.kts",
            "settings.gradle",
            "gradle/wrapper/gradle-wrapper.properties",
            "gradle.properties"
        )

        internal fun detectGradleRuntimeHint(buildLog: String): String {
            val lower = buildLog.lowercase()
            val hints = mutableListOf<String>()
            if (lower.contains("gradlew not found") || lower.contains("generating wrapper")) {
                hints.add("Repository has no gradlew wrapper, so GitHub Actions generated a new Gradle wrapper (likely Gradle 9.x).")
            }
            val versionMatch = Regex("""docs\.gradle\.org/(\d+\.\d+(?:\.\d+)?)""").find(lower)
            if (versionMatch != null) {
                hints.add("Detected Gradle version in error output: ${versionMatch.groupValues[1]}.")
            }
            val javaMatch = Regex("""java-version:\s*['"]?(\d+)""").find(lower)
            if (javaMatch != null) {
                hints.add("Detected JDK version: ${javaMatch.groupValues[1]}.")
            }
            return hints.joinToString(" ")
        }

        internal fun formatPreviousAttempts(previousAttempts: List<String>): String {
            val cleaned = previousAttempts.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(5)
            if (cleaned.isEmpty()) return ""
            val lines = cleaned.joinToString("\n") { "- $it" }
            return "\nPrevious failed Auto-Heal attempts (DO NOT repeat the same mistake — try a genuinely different fix):\n$lines\n"
        }

        internal fun expandWithGradleContextPaths(
            targetPaths: List<String>,
            allRepoPaths: List<String>,
            buildLog: String
        ): List<String> {
            if (allRepoPaths.isEmpty()) return targetPaths
            val lowerLog = buildLog.lowercase()
            val touchesGradle = targetPaths.any { path ->
                val l = path.lowercase()
                l.endsWith(".gradle.kts") || l.endsWith(".gradle") || l.endsWith(".toml") || l.endsWith("gradle.properties")
            } || lowerLog.contains("script compilation error") ||
                lowerLog.contains("compileroptions") ||
                lowerLog.contains("jvmtarget") ||
                lowerLog.contains("no matching variant")

            if (!touchesGradle) return targetPaths

            val result = LinkedHashSet(targetPaths)
            var added = 0
            for (candidate in GRADLE_CONTEXT_CANDIDATES) {
                if (added >= 2) break
                val match = allRepoPaths.firstOrNull { it.equals(candidate, ignoreCase = true) }
                if (match != null && result.add(match)) {
                    added++
                }
            }
            return result.toList()
        }

        private fun buildGradleGuidance(targetPaths: Iterable<String>, buildLog: String): String {
            val hasGradleFile = targetPaths.any { path ->
                val l = path.lowercase()
                l.endsWith(".gradle.kts") || l.endsWith(".gradle") || l.endsWith(".toml")
            }
            if (!hasGradleFile) return ""
            val lowerLog = buildLog.lowercase()
            val isGradle9 = lowerLog.contains("docs.gradle.org/9.") || lowerLog.contains("gradlew not found")
            val gradle9Line = if (isGradle9) {
                "- The runner is using Gradle 9.x (no gradlew wrapper). Ensure Kotlin DSL syntax is strictly valid for Gradle 9.\n"
            } else {
                ""
            }
            return """
- GRADLE / KOTLIN DSL RULES:
  - In `app/build.gradle.kts`, `compilerOptions { jvmTarget.set(...) }` does NOT exist directly inside `android { }` or `defaultConfig { }`. Move it to a top-level `kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }` block (matching `compileOptions`), OR remove the redundant block if the AGP version configures Kotlin JVM target automatically.
  - Do NOT replace `compilerOptions` with deprecated `android { kotlinOptions { ... } }` on AGP 9 / Gradle 9.
  - Keep `sourceCompatibility`, `targetCompatibility`, and `jvmTarget` aligned (e.g. both JVM 17 or both JVM 11).
  - Preserve `namespace`, `applicationId`, `signingConfigs`, and `buildTypes` signingConfig assignments.
  - Keep all curly braces `{}` strictly balanced.
$gradle9Line""".trimIndent() + "\n"
        }

        private val TRUNCATION_MARKERS = listOf(
            "... rest of",
            "... existing",
            "... unchanged",
            "... omit",
            "rest of the file",
            "existing code remains"
        )

        internal fun prioritizeRepoPaths(
            paths: List<String>,
            maxCount: Int = 250,
            buildLog: String = ""
        ): List<String> {
            val logLower = buildLog.lowercase()
            return paths
                .asSequence()
                .map { it.trim().replace('\\', '/') }
                .filter { it.isNotBlank() }
                .filterNot { path ->
                    val ext = path.substringAfterLast('.', "").lowercase()
                    ext.isNotBlank() && ext in BINARY_EXTENSIONS && !path.endsWith(".gradle.kts")
                }
                .distinct()
                .sortedWith(
                    compareBy<String> { path ->
                        if (logLower.isNotBlank() && isPathMentionedInLog(path, logLower)) {
                            -1
                        } else {
                            pathPriority(path)
                        }
                    }.thenBy { it.lowercase() }
                )
                .take(maxCount)
                .toList()
        }

        internal fun extractMentionedRepoPaths(
            repoPaths: List<String>,
            buildLog: String,
            maxCount: Int = MAX_FILES_PER_SCAN
        ): List<String> {
            val logLower = buildLog.lowercase()
            if (logLower.isBlank() || repoPaths.isEmpty()) return emptyList()
            return repoPaths
                .asSequence()
                .map { it.trim().replace('\\', '/') }
                .filter { it.isNotBlank() && isPathMentionedInLog(it, logLower) }
                .distinct()
                .sortedWith(
                    compareByDescending<String> { logLower.contains(it.lowercase()) }
                        .thenBy { pathPriority(it) }
                        .thenBy { it.lowercase() }
                )
                .take(maxCount)
                .toList()
        }

        private fun isPathMentionedInLog(path: String, logLower: String): Boolean {
            val lower = path.lowercase()
            if (logLower.contains(lower)) return true
            val fileName = lower.substringAfterLast('/')
            if (fileName.length >= 6 &&
                (fileName.endsWith(".xml") || fileName.endsWith(".kt") ||
                    fileName.endsWith(".java") || fileName.endsWith(".gradle") ||
                    fileName.endsWith(".gradle.kts") || fileName.endsWith(".toml")) &&
                logLower.contains(fileName)
            ) {
                return true
            }
            return false
        }

        private fun pathPriority(path: String): Int {
            val lower = path.lowercase()
            val fileName = lower.substringAfterLast('/')
            return when {
                fileName in setOf(
                    "build.gradle.kts", "build.gradle",
                    "settings.gradle.kts", "settings.gradle",
                    "gradle.properties", "libs.versions.toml",
                    "gradle-wrapper.properties", "androidmanifest.xml",
                    "proguard-rules.pro"
                ) -> 0
                lower.endsWith(".gradle.kts") || lower.endsWith(".gradle") || lower.endsWith(".toml") -> 1
                lower.endsWith(".yml") || lower.endsWith(".yaml") -> 2
                lower.endsWith(".kt") || lower.endsWith(".java") -> 3
                lower.contains("/res/values/") && lower.endsWith(".xml") -> 3
                lower.contains("/res/layout/") && lower.endsWith(".xml") -> 3
                lower.endsWith(".xml") -> 4
                lower.endsWith(".properties") || lower.endsWith(".pro") || fileName == "gradlew" -> 5
                else -> 6
            }
        }

        internal fun resolveTargetPath(rawPath: String, repoPaths: List<String>): String {
            val normalized = rawPath
                .trim()
                .trim('"', '\'', '`')
                .replace('\\', '/')
                .removePrefix("file:///")
                .removePrefix("file://")
                .removePrefix("./")
                .trimStart('/')
            if (normalized.isBlank() || repoPaths.isEmpty()) return normalized

            repoPaths.firstOrNull { it == normalized }?.let { return it }
            repoPaths.firstOrNull { it.equals(normalized, ignoreCase = true) }?.let { return it }

            // Handle absolute GitHub Actions runner paths like /home/runner/work/repo/repo/app/src/main/res/values/strings.xml
            val containedMatches = repoPaths
                .filter { repoPath -> normalized.endsWith("/$repoPath", ignoreCase = true) }
                .sortedByDescending { it.length }
            if (containedMatches.isNotEmpty()) return containedMatches.first()

            val suffixMatches = repoPaths.filter {
                it.endsWith("/$normalized", ignoreCase = true)
            }
            if (suffixMatches.size == 1) return suffixMatches.first()

            return normalized
        }

        internal fun extractRelevantBuildErrorLog(buildLog: String, maxChars: Int = 8_000): String {
            val trimmed = buildLog.trim()
            if (trimmed.length <= maxChars) return trimmed

            val lines = trimmed.lines()
            val includedIndices = sortedSetOf<Int>()

            fun isStackFrameNoise(line: String): Boolean {
                val stripped = line.lowercase()
                    .replace(Regex("""^\d{4}-\d{2}-\d{2}t[\d:.]+z\s*"""), "")
                    .trimStart()
                return STACKTRACE_NOISE_PREFIXES.any { stripped.startsWith(it) }
            }

            // Always reserve tail lines (skipping stack-frame noise) so BUILD FAILED stays intact
            val tailBudget = (maxChars / 3).coerceAtMost(1_500)
            var tailChars = 0
            val tailIndices = ArrayDeque<Int>()
            for (i in lines.lastIndex downTo 0) {
                val line = lines[i]
                if (isStackFrameNoise(line)) continue
                val lineLen = line.length + 1
                if (tailChars + lineLen > tailBudget && tailIndices.isNotEmpty()) break
                tailIndices.addFirst(i)
                tailChars += lineLen
            }
            val tailSet = tailIndices.toSet()

            // Collect error markers with +/- 3 non-noise context lines
            for (i in lines.indices) {
                if (i in tailSet || isStackFrameNoise(lines[i])) continue
                val lower = lines[i].lowercase()
                if (ERROR_KEYWORDS.any { lower.contains(it) }) {
                    val start = (i - 3).coerceAtLeast(0)
                    val end = (i + 3).coerceAtMost(lines.lastIndex)
                    for (idx in start..end) {
                        if (idx !in tailSet && !isStackFrameNoise(lines[idx])) {
                            includedIndices.add(idx)
                        }
                    }
                }
            }

            if (includedIndices.isEmpty() && tailIndices.isEmpty()) {
                return trimmed.takeLast(maxChars)
            }

            val tailBuilder = StringBuilder()
            var prevTailIdx = -1
            for (idx in tailIndices) {
                val sep = if (prevTailIdx != -1 && idx > prevTailIdx + 1) "\n...\n" else if (prevTailIdx != -1) "\n" else ""
                val line = lines[idx]
                if (tailBuilder.length + sep.length + line.length > tailBudget && tailBuilder.isNotEmpty()) break
                tailBuilder.append(sep).append(line)
                prevTailIdx = idx
            }
            val tailText = tailBuilder.toString().trim()
            val headBudget = if (tailText.isNotEmpty()) {
                (maxChars - tailText.length - 5).coerceAtLeast(0)
            } else {
                maxChars
            }

            val headBuilder = StringBuilder()
            var prevHeadIdx = -1
            for (idx in includedIndices) {
                val sep = if (prevHeadIdx != -1 && idx > prevHeadIdx + 1) "\n...\n" else if (prevHeadIdx != -1) "\n" else ""
                val line = lines[idx]
                if (headBuilder.length + sep.length + line.length > headBudget) break
                headBuilder.append(sep).append(line)
                prevHeadIdx = idx
            }
            val headText = headBuilder.toString().trim()

            val result = when {
                headText.isNotEmpty() && tailText.isNotEmpty() -> "$headText\n...\n$tailText"
                headText.isNotEmpty() -> headText
                tailText.isNotEmpty() -> tailText
                else -> trimmed.takeLast(maxChars)
            }
            return result.ifBlank { trimmed.takeLast(maxChars) }
        }

        internal fun extractJsonObject(raw: String): String {
            var text = raw.trim()
            // Strip leading/trailing markdown code fences if present
            if (text.startsWith("```")) {
                val firstNewline = text.indexOf('\n')
                if (firstNewline != -1) {
                    text = text.substring(firstNewline + 1)
                } else {
                    text = text.removePrefix("```json").removePrefix("```")
                }
            }
            if (text.trimEnd().endsWith("```")) {
                text = text.trimEnd().removeSuffix("```").trim()
            }

            val start = text.indexOf('{')
            if (start == -1) return text

            var depth = 0
            var inString = false
            var escaped = false
            for (i in start until text.length) {
                val ch = text[i]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        ch == '\\' -> escaped = true
                        ch == '"' -> inString = false
                    }
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                return text.substring(start, i + 1)
                            }
                        }
                    }
                }
            }

            val end = text.lastIndexOf('}')
            return if (end > start) text.substring(start, end + 1) else text.substring(start)
        }

        internal fun cleanFixedFileContent(raw: String, filePath: String = ""): String {
            var text = raw
            val trimmed = text.trim()
            // Strip wrapping markdown code fence if the AI accidentally included one inside JSON fixedContent
            if (trimmed.startsWith("```") && trimmed.endsWith("```") && trimmed.length > 6) {
                val firstNewline = trimmed.indexOf('\n')
                val lastFence = trimmed.lastIndexOf("```")
                if (firstNewline != -1 && lastFence > firstNewline) {
                    text = trimmed.substring(firstNewline + 1, lastFence).trimEnd('\r', '\n')
                }
            }
            if (filePath.endsWith(".xml", ignoreCase = true)) {
                text = text.removePrefix("\uFEFF")
                // Unescape double-escaped whole-file XML only when there are no real newlines
                // and escaped \n precedes an XML tag (preserves valid \n inside <string> values).
                if (!text.contains('\n') &&
                    (text.trimStart().startsWith("<?xml") || text.trimStart().startsWith("<")) &&
                    text.contains("\\n<")
                ) {
                    text = text
                        .replace("\\r\\n", "\n")
                        .replace("\\n", "\n")
                        .replace("\\t", "\t")
                }
                if (text.trimStart().startsWith("<?xml") && !text.startsWith("<?xml")) {
                    text = text.trimStart()
                }
            }
            return text
        }

        internal fun validateXmlWellFormedness(xmlContent: String): String? {
            return try {
                val factory = DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = true
                    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                    runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
                }
                val builder = factory.newDocumentBuilder().apply {
                    setErrorHandler(object : ErrorHandler {
                        override fun warning(exception: SAXParseException) {}
                        override fun error(exception: SAXParseException) {
                            throw exception
                        }
                        override fun fatalError(exception: SAXParseException) {
                            throw exception
                        }
                    })
                }
                builder.parse(InputSource(StringReader(xmlContent)))
                null
            } catch (e: SAXParseException) {
                "Invalid XML at line ${e.lineNumber}, col ${e.columnNumber}: ${e.message}"
            } catch (e: Exception) {
                "Invalid XML: ${e.message ?: "parse error"}"
            }
        }

        internal fun validateGradleKtsContent(
            fixed: String,
            buildLog: String = ""
        ): String? {
            var depth = 0
            var inLineComment = false
            var inBlockComment = false
            var inString = false
            var escaped = false
            var i = 0
            while (i < fixed.length) {
                val ch = fixed[i]
                val next = fixed.getOrNull(i + 1)
                when {
                    inLineComment -> if (ch == '\n') inLineComment = false
                    inBlockComment -> if (ch == '*' && next == '/') {
                        inBlockComment = false
                        i++
                    }
                    inString -> {
                        if (escaped) {
                            escaped = false
                        } else if (ch == '\\') {
                            escaped = true
                        } else if (ch == '"') {
                            inString = false
                        }
                    }
                    ch == '/' && next == '/' -> {
                        inLineComment = true
                        i++
                    }
                    ch == '/' && next == '*' -> {
                        inBlockComment = true
                        i++
                    }
                    ch == '"' -> inString = true
                    ch == '{' -> depth++
                    ch == '}' -> {
                        depth--
                        if (depth < 0) {
                            return "Invalid Kotlin DSL syntax: unexpected closing brace '}'."
                        }
                    }
                }
                i++
            }
            if (depth != 0) {
                return "Invalid Kotlin DSL syntax: unbalanced curly braces (delta=$depth)."
            }

            // Catch compilerOptions left nested inside android { } when the log reported it unresolved
            if (buildLog.lowercase().contains("unresolved reference 'compileroptions'")) {
                var blockDepth = 0
                var androidBlockDepth: Int? = null
                val lines = fixed.lines()
                for (rawLine in lines) {
                    val code = rawLine.substringBefore("//").trim()
                    if (code.matches(Regex("""^android\s*\{.*""")) && androidBlockDepth == null) {
                        androidBlockDepth = blockDepth
                    }
                    if (androidBlockDepth != null &&
                        blockDepth > androidBlockDepth &&
                        code.contains(Regex("""\bcompilerOptions\s*\{"""))
                    ) {
                        return "compilerOptions {} is still nested inside android { }. Move it to a top-level kotlin { compilerOptions { ... } } block or remove it."
                    }
                    blockDepth += code.count { it == '{' } - code.count { it == '}' }
                    if (androidBlockDepth != null && blockDepth <= androidBlockDepth) {
                        androidBlockDepth = null
                    }
                }
            }
            return null
        }

        internal fun validateFixedContent(
            original: String,
            fixed: String,
            filePath: String = "",
            buildLog: String = ""
        ): String? {
            if (fixed.isBlank()) {
                return "AI returned empty file content."
            }
            val origNormalized = original.replace("\r\n", "\n").trim()
            val fixedNormalized = fixed.replace("\r\n", "\n").trim()
            if (origNormalized == fixedNormalized) {
                return "AI returned no actual change to the file."
            }
            val origLen = origNormalized.length
            val fixedLen = fixedNormalized.length
            val fixedLower = fixed.lowercase()
            if (origLen > 300 && fixedLen < origLen * 0.75 &&
                TRUNCATION_MARKERS.any { fixedLower.contains(it) }
            ) {
                return "AI omitted part of the file with a placeholder comment."
            }
            val origLines = original.lines().size
            if (origLines > 40 && origLen > 1_200 && fixedLen < origLen * 0.40) {
                return "AI output was unexpectedly truncated."
            }
            if (filePath.endsWith(".xml", ignoreCase = true)) {
                val xmlError = validateXmlWellFormedness(fixed)
                if (xmlError != null) return xmlError
            }
            if (filePath.endsWith(".gradle.kts", ignoreCase = true)) {
                val gradleError = validateGradleKtsContent(fixed, buildLog)
                if (gradleError != null) return gradleError
            }
            return null
        }

        internal fun parseApiErrorDetail(rawBody: String): String {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) return ""
            // Match JSON "message": "..." without requiring Android org.json stubs in unit tests
            val msgRegex = Regex(""""message"\s*:\s*"((?:\\.|[^"\\])*)"""")
            val match = msgRegex.find(trimmed)
            val extracted = match?.groupValues?.getOrNull(1)
                ?.replace("\\\"", "\"")
                ?.replace("\\n", " ")
                ?.replace("\\\\", "\\")
                ?.trim()
            val candidate = if (!extracted.isNullOrBlank()) extracted else trimmed.replace(Regex("""\s+"""), " ")
            return candidate.take(180)
        }

        private fun withDetail(base: String, detail: String): String =
            if (detail.isBlank()) "$base." else "$base: $detail"
    }
}

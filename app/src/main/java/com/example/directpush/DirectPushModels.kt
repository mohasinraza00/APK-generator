package com.example.directpush

data class DirectPushRepo(
    val name: String,
    val fullName: String,
    val owner: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val htmlUrl: String
)

data class DirectPushFile(
    val path: String,
    val bytes: ByteArray
)

enum class DirectPushSourceMode(val label: String) {
    ZIP("Project ZIP"),
    FOLDER("Project Folder"),
    FILES("Pick Files")
}

enum class DirectPushPhase {
    IDLE,
    VERIFYING_TOKEN,
    LOADING_REPOS,
    CREATING_REPO,
    READING_FILES,
    PUSHING_BLOBS,
    FINALIZING_COMMIT,
    DONE,
    ERROR
}

data class DirectPushResult(
    val repoFullName: String,
    val branch: String,
    val htmlUrl: String,
    val actionsUrl: String,
    val commitSha: String,
    val filesUploaded: Int,
    val totalBytes: Long,
    val durationMs: Long,
    val workflowIncluded: Boolean
)

object DirectPushHelpers {

    const val MANUAL_WORKFLOW_PATH = ".github/workflows/manual-build.yml"
    const val MAX_SINGLE_FILE_BYTES = 50L * 1024L * 1024L
    const val MAX_TOTAL_BYTES = 250L * 1024L * 1024L
    const val MAX_FILE_COUNT = 4_000

    private val REPO_NAME_REGEX = Regex("""^[A-Za-z0-9._-]{1,100}$""")

    private val SKIP_PREFIXES = listOf(
        ".git/",
        "__MACOSX/",
        ".gradle/",
        ".idea/",
        "build/",
        "app/build/"
    )

    private val SKIP_SEGMENTS = setOf(
        ".git",
        ".gradle",
        ".idea",
        "__MACOSX"
    )

    private val SKIP_EXACT_NAMES = setOf(
        ".DS_Store",
        "Thumbs.db",
        "local.properties"
    )

    fun normalizePath(raw: String): String {
        val cleaned = raw
            .replace('\\', '/')
            .trim()
            .removePrefix("./")
            .trimStart('/')
        if (cleaned.isBlank()) return ""
        val parts = cleaned.split('/').filter { it.isNotBlank() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return ""
        return parts.joinToString("/")
    }

    fun shouldSkipBuildJunk(path: String): Boolean {
        val normalized = normalizePath(path)
        if (normalized.isBlank()) return true
        val fileName = normalized.substringAfterLast('/')
        if (fileName in SKIP_EXACT_NAMES) return true
        if (fileName.endsWith(".iml", ignoreCase = true)) return true
        if (SKIP_PREFIXES.any { normalized.startsWith(it, ignoreCase = true) }) return true
        val segments = normalized.split('/')
        if (segments.dropLast(1).any { it in SKIP_SEGMENTS }) return true
        if (segments.size >= 2 && segments.dropLast(1).any { it == "build" }) {
            // Skip Gradle build output directories without skipping source files named build.gradle.kts
            return true
        }
        return false
    }

    fun stripCommonRootFolder(files: List<DirectPushFile>): List<DirectPushFile> {
        if (files.isEmpty()) return emptyList()
        val splitPaths = files.map { it.path.split('/') }
        // Only strip when every file sits inside the exact same top-level folder
        if (splitPaths.any { it.size < 2 }) return files
        val firstRoot = splitPaths.first().first()
        if (firstRoot.isBlank() || firstRoot.startsWith(".")) return files
        val allShareRoot = splitPaths.all { it.first() == firstRoot }
        if (!allShareRoot) return files
        return files.mapNotNull { file ->
            val stripped = file.path.removePrefix("$firstRoot/")
            if (stripped.isBlank()) null else DirectPushFile(stripped, file.bytes)
        }
    }

    fun sanitizeRepoName(raw: String): String {
        return raw.trim()
            .replace(Regex("""\s+"""), "-")
            .replace(Regex("""[^A-Za-z0-9._-]"""), "")
            .trim('.', '-', '_')
            .take(100)
    }

    fun validateRepoName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return "Enter a repository name."
        if (!trimmed.matches(REPO_NAME_REGEX)) {
            return "Use only letters, numbers, dots, hyphens, or underscores."
        }
        if (trimmed == "." || trimmed == "..") return "Choose a different repository name."
        return null
    }

    fun isExecutableScript(path: String): Boolean {
        val normalized = normalizePath(path)
        return normalized == "gradlew" ||
            normalized.endsWith("/gradlew") ||
            normalized.endsWith(".sh", ignoreCase = true)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format("%.2f MB", mb)
        return String.format("%.2f GB", mb / 1024.0)
    }

    fun formatSpeed(bytesPerSec: Double): String {
        if (bytesPerSec <= 0.0) return "0 KB/s"
        return "${formatBytes(bytesPerSec.toLong())}/s"
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return if (mins > 0L) "${mins}m ${secs}s" else "${secs}s"
    }

    /**
     * Standard manual-only GitHub Actions workflow (`workflow_dispatch`).
     * Never triggers automatically; run it manually from GitHub -> Actions.
     */
    fun manualBuildWorkflowYaml(): String = """
name: Manual Android Build

on:
  workflow_dispatch:
    inputs:
      build_type:
        description: "Select build output"
        required: true
        default: "debug-apk"
        type: choice
        options:
          - debug-apk
          - release-apk
          - release-aab
          - all

jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 45

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"

      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Grant execute permission for gradlew
        if: hashFiles('gradlew') != ''
        run: chmod +x gradlew

      - name: Build Debug APK
        if: inputs.build_type == 'debug-apk' || inputs.build_type == 'all'
        run: |
          if [ -f gradlew ]; then ./gradlew assembleDebug --no-daemon; else gradle assembleDebug --no-daemon; fi

      - name: Build Release APK
        if: inputs.build_type == 'release-apk' || inputs.build_type == 'all'
        run: |
          if [ -f gradlew ]; then ./gradlew assembleRelease --no-daemon; else gradle assembleRelease --no-daemon; fi

      - name: Build Release AAB
        if: inputs.build_type == 'release-aab' || inputs.build_type == 'all'
        run: |
          if [ -f gradlew ]; then ./gradlew bundleRelease --no-daemon; else gradle bundleRelease --no-daemon; fi

      - name: Upload APK artifacts
        if: inputs.build_type == 'debug-apk' || inputs.build_type == 'release-apk' || inputs.build_type == 'all'
        uses: actions/upload-artifact@v4
        with:
          name: android-apks
          path: "**/build/outputs/apk/**/*.apk"
          if-no-files-found: warn

      - name: Upload AAB artifacts
        if: inputs.build_type == 'release-aab' || inputs.build_type == 'all'
        uses: actions/upload-artifact@v4
        with:
          name: android-aab
          path: "**/build/outputs/bundle/**/*.aab"
          if-no-files-found: warn
""".trimIndent() + "\n"
}

package com.example.core

import java.io.File

data class BuildOptimizationConfig(
    val autoHealEnabled: Boolean = true,
    val r8MinifyEnabled: Boolean = false,
    val r8ShrinkResources: Boolean = false,
    val r8SafeCompatMode: Boolean = true
) {
    /** Gradle fails if shrinkResources is true while minifyEnabled is false. */
    val effectiveShrinkResources: Boolean
        get() = r8MinifyEnabled && r8ShrinkResources

    val effectiveSafeCompatMode: Boolean
        get() = r8MinifyEnabled && r8SafeCompatMode
}

data class BuildOptimizationReport(
    val notes: List<String> = emptyList(),
    val gradlePatched: Boolean = false,
    val proguardUpdated: Boolean = false,
    val gradlePropertiesUpdated: Boolean = false,
    val autoHealedItems: List<String> = emptyList()
)

/**
 * Safely applies R8 code shrinking/minification settings, comprehensive anti-crash
 * ProGuard keep rules, and deterministic pre-build Auto-Heal fixes inside an Android
 * Gradle project directory (supports both Kotlin DSL and Groovy DSL).
 */
object BuildOptimizationPatcher {

    const val RULES_START_MARKER = "# --- BEGIN MOHASIN SAFE R8 RULES ---"
    const val RULES_END_MARKER = "# --- END MOHASIN SAFE R8 RULES ---"

    private const val JVM_HEAP_MIN_MB = 3072

    private val APP_ID_REGEX = Regex("""\b(?:applicationId|namespace)\s*=?\s*["']([a-zA-Z0-9_.]+)["']""")
    private val JVM_ARGS_LINE_REGEX = Regex("""(?m)^(\s*org\.gradle\.jvmargs\s*=\s*)(.*)$""")
    private val XMX_REGEX = Regex("""-Xmx(\d+)([mMgG])""")
    private val R8_FULL_MODE_REGEX = Regex("""(?m)^\s*android\.enableR8\.fullMode\s*=\s*.*(?:\r?\n)?""")
    private val ANDROIDX_LINE_REGEX = Regex("""(?m)^\s*android\.useAndroidX\s*=\s*.*$""")

    private val RELEASE_MINIFY_KTS_REGEX = Regex("""(?m)^(\s*isMinifyEnabled\s*=\s*)(true|false)\b""")
    private val RELEASE_SHRINK_KTS_REGEX = Regex("""(?m)^(\s*isShrinkResources\s*=\s*)(true|false)\b""")
    private val RELEASE_MINIFY_GROOVY_REGEX = Regex("""(?m)^(\s*minifyEnabled\s+)(true|false)\b""")
    private val RELEASE_SHRINK_GROOVY_REGEX = Regex("""(?m)^(\s*shrinkResources\s+)(true|false)\b""")
    private val PROGUARD_FILES_REGEX = Regex("""\bproguardFiles\s*[(\s]""")

    private val BUILD_TYPES_REGEX = Regex("""\bbuildTypes\s*\{""")
    private val RELEASE_BLOCK_REGEX = Regex(
        """\b(?:release|getByName\(\s*["']release["']\s*\)|maybeCreate\(\s*["']release["']\s*\)|named\(\s*["']release["']\s*\))\s*\{"""
    )

    fun applyToProject(
        projectRoot: File,
        config: BuildOptimizationConfig
    ): BuildOptimizationReport {
        val notes = mutableListOf<String>()
        val autoHealed = mutableListOf<String>()
        var gradlePatched = false
        var proguardUpdated = false
        var propsUpdated = false

        // 1. Pre-build deterministic Auto-Heal
        if (config.autoHealEnabled) {
            val localProps = File(projectRoot, "local.properties")
            if (localProps.exists() && localProps.delete()) {
                autoHealed.add("Removed local.properties")
            }

            listOf("gradlew").forEach { name ->
                val script = File(projectRoot, name)
                if (script.exists() && script.isFile && normalizeLfLineEndings(script)) {
                    autoHealed.add("Converted $name to LF line endings")
                }
            }
            projectRoot.walkTopDown()
                .maxDepth(3)
                .filter { it.isFile && it.extension.equals("sh", ignoreCase = true) }
                .forEach { script ->
                    if (normalizeLfLineEndings(script)) {
                        autoHealed.add("Converted ${script.name} to LF line endings")
                    }
                }
        }

        // 2. Patch app/build.gradle(.kts) release block for R8 safely
        val gradleFile = AppBrandingPatcher.findAppBuildGradle(projectRoot)
        var detectedPackage: String? = null
        if (gradleFile != null && gradleFile.exists()) {
            val isKotlinDsl = gradleFile.name.endsWith(".kts")
            val originalGradle = gradleFile.readText(Charsets.UTF_8)
            detectedPackage = detectBasePackage(originalGradle)
            val patchedGradle = patchBuildGradleForR8(
                content = originalGradle,
                isKotlinDsl = isKotlinDsl,
                minifyEnabled = config.r8MinifyEnabled,
                shrinkResources = config.effectiveShrinkResources
            )
            if (patchedGradle != originalGradle) {
                gradleFile.writeText(patchedGradle, Charsets.UTF_8)
                gradlePatched = true
                notes.add(
                    if (config.r8MinifyEnabled) {
                        "Enabled R8 minify in release build (${gradleFile.name})"
                    } else {
                        "Disabled R8 minify in release build (${gradleFile.name})"
                    }
                )
            }
        }

        // 3. Inject safe idempotent ProGuard/R8 keep rules when R8 is enabled
        if (config.r8MinifyEnabled) {
            val appDir = File(projectRoot, "app")
            if (appDir.exists() && appDir.isDirectory) {
                val proguardFile = File(appDir, "proguard-rules.pro")
                val existingRules = if (proguardFile.exists()) {
                    proguardFile.readText(Charsets.UTF_8)
                } else {
                    ""
                }
                val updatedRules = mergeSafeProguardRules(existingRules, detectedPackage)
                if (updatedRules != existingRules) {
                    proguardFile.writeText(updatedRules, Charsets.UTF_8)
                    proguardUpdated = true
                    notes.add("Injected safe R8 keep rules into app/proguard-rules.pro")
                }
            }
        }

        // 4. Patch gradle.properties for safe JVM heap, AndroidX, and R8 fullMode safety
        val propsFile = File(projectRoot, "gradle.properties")
        val existingProps = if (propsFile.exists()) propsFile.readText(Charsets.UTF_8) else ""
        val updatedProps = patchGradleProperties(
            content = existingProps,
            ensureAutoHealDefaults = config.autoHealEnabled,
            r8MinifyEnabled = config.r8MinifyEnabled,
            r8SafeCompatMode = config.effectiveSafeCompatMode
        )
        if (updatedProps != existingProps && (propsFile.exists() || updatedProps.isNotBlank())) {
            propsFile.writeText(updatedProps, Charsets.UTF_8)
            propsUpdated = true
            if (config.effectiveSafeCompatMode) {
                notes.add("Enabled R8 safe compatibility mode (android.enableR8.fullMode=false)")
            }
            if (config.autoHealEnabled || config.r8MinifyEnabled) {
                autoHealed.add("Verified safe Gradle heap & properties")
            }
        }

        return BuildOptimizationReport(
            notes = notes,
            gradlePatched = gradlePatched,
            proguardUpdated = proguardUpdated,
            gradlePropertiesUpdated = propsUpdated,
            autoHealedItems = autoHealed
        )
    }

    /**
     * Patches the `release` block inside `buildTypes` using a comment- and string-aware
     * brace depth scanner so `debug` and unrelated Gradle blocks are never modified.
     */
    fun patchBuildGradleForR8(
        content: String,
        isKotlinDsl: Boolean,
        minifyEnabled: Boolean,
        shrinkResources: Boolean
    ): String {
        val safeShrink = minifyEnabled && shrinkResources
        val buildTypesMatch = findBlockIgnoringCommentsAndStrings(content, BUILD_TYPES_REGEX)
            ?: return content

        val btBodyStart = buildTypesMatch.openBraceIndex + 1
        val btBodyEnd = buildTypesMatch.closeBraceIndex
        val btBody = content.substring(btBodyStart, btBodyEnd)

        val releaseMatch = findBlockIgnoringCommentsAndStrings(btBody, RELEASE_BLOCK_REGEX)
        if (releaseMatch == null) {
            // Only insert a release block when enabling R8 (avoid adding noise when OFF)
            if (!minifyEnabled) return content
            val blockIndent = inferIndent(content, buildTypesMatch.matchStart) + "    "
            val propIndent = "$blockIndent    "
            val releaseBlock = buildString {
                append('\n')
                append(blockIndent)
                append(if (isKotlinDsl) "getByName(\"release\") {\n" else "release {\n")
                append(propIndent)
                append(formatMinifyLine(isKotlinDsl, true)).append('\n')
                append(propIndent)
                append(formatShrinkLine(isKotlinDsl, safeShrink)).append('\n')
                append(propIndent)
                append(formatProguardLine(isKotlinDsl)).append('\n')
                append(blockIndent)
                append("}\n")
            }
            val insertAt = btBodyEnd
            return content.substring(0, insertAt) + releaseBlock + content.substring(insertAt)
        }

        val relAbsStart = btBodyStart + releaseMatch.openBraceIndex + 1
        val relAbsEnd = btBodyStart + releaseMatch.closeBraceIndex
        val relBody = content.substring(relAbsStart, relAbsEnd)

        val propIndent = inferPropertyIndent(relBody, inferIndent(content, btBodyStart + releaseMatch.matchStart) + "    ")
        var updatedRel = relBody

        // Patch or insert minifyEnabled
        val minifyRegex = if (isKotlinDsl) RELEASE_MINIFY_KTS_REGEX else RELEASE_MINIFY_GROOVY_REGEX
        updatedRel = if (minifyRegex.containsMatchIn(updatedRel)) {
            replaceOutsideNestedBlocks(updatedRel, minifyRegex) { m ->
                "${m.groupValues[1]}$minifyEnabled"
            }
        } else if (minifyEnabled) {
            "\n$propIndent${formatMinifyLine(isKotlinDsl, true)}$updatedRel"
        } else {
            updatedRel
        }

        // Patch or insert shrinkResources (always false when minify is disabled)
        val shrinkRegex = if (isKotlinDsl) RELEASE_SHRINK_KTS_REGEX else RELEASE_SHRINK_GROOVY_REGEX
        updatedRel = if (shrinkRegex.containsMatchIn(updatedRel)) {
            replaceOutsideNestedBlocks(updatedRel, shrinkRegex) { m ->
                "${m.groupValues[1]}$safeShrink"
            }
        } else if (minifyEnabled && safeShrink) {
            "\n$propIndent${formatShrinkLine(isKotlinDsl, true)}$updatedRel"
        } else {
            updatedRel
        }

        // Ensure proguardFiles references optimize + proguard-rules.pro when R8 is enabled
        if (minifyEnabled && !PROGUARD_FILES_REGEX.containsMatchIn(updatedRel)) {
            val suffix = if (updatedRel.endsWith("\n")) "" else "\n"
            updatedRel = "$updatedRel$suffix$propIndent${formatProguardLine(isKotlinDsl)}\n"
        }

        if (updatedRel == relBody) return content
        return content.substring(0, relAbsStart) + updatedRel + content.substring(relAbsEnd)
    }

    /**
     * Merges a comprehensive, idempotent safe R8 keep-rules block into existing proguard-rules.pro,
     * preserving any user-written rules outside the Mohasin markers.
     */
    fun mergeSafeProguardRules(
        existingRules: String,
        basePackage: String? = null
    ): String {
        val cleanedExisting = stripManagedRulesBlock(existingRules).trimEnd()
        val managedBlock = generateSafeProguardRules(basePackage).trimEnd()
        return if (cleanedExisting.isBlank()) {
            "$managedBlock\n"
        } else {
            "$cleanedExisting\n\n$managedBlock\n"
        }
    }

    fun generateSafeProguardRules(basePackage: String? = null): String {
        val pkgRules = basePackage
            ?.trim()
            ?.takeIf { it.matches(Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+""")) }
            ?.let { pkg ->
                """
                # Keep common app data/model/API DTO packages for reflection serialization
                -keep class $pkg.**.model.** { *; }
                -keep class $pkg.**.models.** { *; }
                -keep class $pkg.**.dto.** { *; }
                -keep class $pkg.**.entity.** { *; }
                -keep class $pkg.**.entities.** { *; }
                -keep class $pkg.**.response.** { *; }
                -keep class $pkg.**.request.** { *; }
                -keep class $pkg.**.data.remote.** { *; }
                """.trimIndent()
            }
            .orEmpty()

        return buildString {
            appendLine(RULES_START_MARKER)
            appendLine("# Safe R8 / ProGuard keep rules managed by Mohasin Builder")
            appendLine("# Prevents common release crashes with reflection, JSON, networking, WebView, and Room.")
            appendLine()
            appendLine("# Preserve generic signatures, annotations, and readable crash stack traces")
            appendLine("-keepattributes Signature,*Annotation*,EnclosingMethod,InnerClasses,Exceptions,MethodParameters")
            appendLine("-keepattributes SourceFile,LineNumberTable")
            appendLine("-renamesourcefileattribute SourceFile")
            appendLine()
            appendLine("# Kotlin metadata & coroutines")
            appendLine("-keep class kotlin.Metadata { *; }")
            appendLine("-keepclassmembers class kotlin.Metadata { *; }")
            appendLine("-dontwarn kotlin.**")
            appendLine("-dontwarn kotlinx.coroutines.**")
            appendLine()
            appendLine("# kotlinx.serialization")
            appendLine("-keepattributes *Annotation*, InnerClasses")
            appendLine("-dontnote kotlinx.serialization.AnnotationsKt")
            appendLine("-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }")
            appendLine("-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }")
            appendLine("-keep,includedescriptorclasses class **${'$'}${'$'}serializer { *; }")
            appendLine("-keepclassmembers class ** { @kotlinx.serialization.Serializable <fields>; }")
            appendLine("-keepclasseswithmembers class * { kotlinx.serialization.KSerializer serializer(...); }")
            appendLine()
            appendLine("# Android components, Parcelable, Serializable, Enums, Native & WebView")
            appendLine("-keepclassmembers class * implements android.os.Parcelable { public static final ** CREATOR; }")
            appendLine("-keepclassmembers class * implements java.io.Serializable {")
            appendLine("    static final long serialVersionUID;")
            appendLine("    private static final java.io.ObjectStreamField[] serialPersistentFields;")
            appendLine("    !static !transient <fields>;")
            appendLine("    private void writeObject(java.io.ObjectOutputStream);")
            appendLine("    private void readObject(java.io.ObjectInputStream);")
            appendLine("    java.lang.Object writeReplace();")
            appendLine("    java.lang.Object readResolve();")
            appendLine("}")
            appendLine("-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }")
            appendLine("-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }")
            appendLine("-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }")
            appendLine("-keepclassmembers public class * extends android.view.View {")
            appendLine("    void set*(***);")
            appendLine("    *** get*();")
            appendLine("}")
            appendLine()
            appendLine("# Gson")
            appendLine("-keep class com.google.gson.reflect.TypeToken { *; }")
            appendLine("-keep class * extends com.google.gson.reflect.TypeToken")
            appendLine("-keepclassmembers class * { @com.google.gson.annotations.SerializedName <fields>; }")
            appendLine("-dontwarn com.google.gson.**")
            appendLine()
            appendLine("# Moshi")
            appendLine("-keepclasseswithmembers class * { @com.squareup.moshi.* <methods>; }")
            appendLine("-keep @com.squareup.moshi.JsonClass class * { *; }")
            appendLine("-keepclassmembers @com.squareup.moshi.JsonClass class * { *; }")
            appendLine("-dontwarn com.squareup.moshi.**")
            appendLine()
            appendLine("# Retrofit, OkHttp & Okio")
            appendLine("-keepclasseswithmembers class * { @retrofit2.http.* <methods>; }")
            appendLine("-dontwarn okhttp3.**")
            appendLine("-dontwarn okio.**")
            appendLine("-dontwarn retrofit2.**")
            appendLine("-dontwarn javax.annotation.**")
            appendLine("-dontwarn org.conscrypt.**")
            appendLine("-dontwarn org.bouncycastle.**")
            appendLine("-dontwarn org.openjsse.**")
            appendLine("-dontwarn com.google.errorprone.**")
            appendLine("-dontwarn com.google.j2objc.**")
            appendLine()
            appendLine("# Room & AndroidX")
            appendLine("-keep class * extends androidx.room.RoomDatabase { *; }")
            appendLine("-keep @androidx.room.Entity class * { *; }")
            appendLine("-keep @androidx.room.Dao interface * { *; }")
            appendLine("-keepclassmembers class * extends androidx.lifecycle.ViewModel { <init>(...); }")
            appendLine("-dontwarn androidx.room.**")
            appendLine()
            appendLine("# Firebase & Play Services optional annotations")
            appendLine("-dontwarn com.google.firebase.**")
            appendLine("-dontwarn com.google.android.gms.**")
            if (pkgRules.isNotBlank()) {
                appendLine()
                appendLine(pkgRules)
            }
            appendLine(RULES_END_MARKER)
        }
    }

    /**
     * Safely updates `gradle.properties` for heap memory, AndroidX, and R8 compatibility mode.
     */
    fun patchGradleProperties(
        content: String,
        ensureAutoHealDefaults: Boolean,
        r8MinifyEnabled: Boolean,
        r8SafeCompatMode: Boolean
    ): String {
        var updated = content.replace("\r\n", "\n")

        if (ensureAutoHealDefaults || r8MinifyEnabled) {
            // Bump JVM heap only if missing or smaller than 3072 MB so R8/release never OOMs
            val jvmMatch = JVM_ARGS_LINE_REGEX.find(updated)
            if (jvmMatch == null) {
                updated = appendPropertyLine(updated, "org.gradle.jvmargs=-Xmx${JVM_HEAP_MIN_MB}m -Dfile.encoding=UTF-8")
            } else {
                val currentArgs = jvmMatch.groupValues[2]
                val xmxMatch = XMX_REGEX.find(currentArgs)
                val currentMb = xmxMatch?.let { m ->
                    val amount = m.groupValues[1].toIntOrNull() ?: 0
                    if (m.groupValues[2].equals("g", ignoreCase = true)) amount * 1024 else amount
                } ?: 0
                if (currentMb in 1 until JVM_HEAP_MIN_MB) {
                    val newArgs = currentArgs.replaceRange(xmxMatch!!.range, "-Xmx${JVM_HEAP_MIN_MB}m")
                    updated = updated.replaceRange(jvmMatch.range, "${jvmMatch.groupValues[1]}$newArgs")
                } else if (xmxMatch == null) {
                    val newArgs = "$currentArgs -Xmx${JVM_HEAP_MIN_MB}m".trim()
                    updated = updated.replaceRange(jvmMatch.range, "${jvmMatch.groupValues[1]}$newArgs")
                }
            }
        }

        if (ensureAutoHealDefaults && !ANDROIDX_LINE_REGEX.containsMatchIn(updated)) {
            updated = appendPropertyLine(updated, "android.useAndroidX=true")
        }

        // Control R8 fullMode cleanly (false = safe compatibility mode to prevent reflection crashes)
        if (r8MinifyEnabled) {
            val targetValue = if (r8SafeCompatMode) "false" else "true"
            updated = R8_FULL_MODE_REGEX.replace(updated, "")
            updated = appendPropertyLine(updated, "android.enableR8.fullMode=$targetValue")
        }

        return updated.trimEnd() + if (updated.isNotBlank()) "\n" else ""
    }

    fun detectBasePackage(gradleContent: String): String? {
        return APP_ID_REGEX.find(gradleContent)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun stripManagedRulesBlock(rules: String): String {
        val start = rules.indexOf(RULES_START_MARKER)
        val end = rules.indexOf(RULES_END_MARKER)
        if (start < 0 || end < start) return rules
        val afterEnd = end + RULES_END_MARKER.length
        return (rules.substring(0, start).trimEnd() + "\n" + rules.substring(afterEnd).trimStart()).trim()
    }

    private fun appendPropertyLine(content: String, line: String): String {
        val trimmed = content.trimEnd()
        return if (trimmed.isEmpty()) "$line\n" else "$trimmed\n$line\n"
    }

    private fun normalizeLfLineEndings(file: File): Boolean {
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        var hasCr = false
        for (b in bytes) {
            if (b == '\r'.code.toByte()) {
                hasCr = true
                break
            }
        }
        if (!hasCr) return false
        val text = String(bytes, Charsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n')
        file.writeText(text, Charsets.UTF_8)
        return true
    }

    private fun formatMinifyLine(isKotlinDsl: Boolean, enabled: Boolean): String =
        if (isKotlinDsl) "isMinifyEnabled = $enabled" else "minifyEnabled $enabled"

    private fun formatShrinkLine(isKotlinDsl: Boolean, enabled: Boolean): String =
        if (isKotlinDsl) "isShrinkResources = $enabled" else "shrinkResources $enabled"

    private fun formatProguardLine(isKotlinDsl: Boolean): String =
        if (isKotlinDsl) {
            """proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")"""
        } else {
            "proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'"
        }

    private fun inferIndent(content: String, index: Int): String {
        val lineStart = content.lastIndexOf('\n', (index - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        return content.substring(lineStart, index).takeWhile { it == ' ' || it == '\t' }
    }

    private fun inferPropertyIndent(blockBody: String, fallback: String): String {
        val line = blockBody.lineSequence().firstOrNull { it.trim().isNotEmpty() } ?: return fallback
        val ws = line.takeWhile { it == ' ' || it == '\t' }
        return ws.ifEmpty { fallback }
    }

    private data class BraceBlockMatch(
        val matchStart: Int,
        val openBraceIndex: Int,
        val closeBraceIndex: Int
    )

    private fun findBlockIgnoringCommentsAndStrings(content: String, headerRegex: Regex): BraceBlockMatch? {
        for (match in headerRegex.findAll(content)) {
            if (isInsideCommentOrString(content, match.range.first)) continue
            val openIdx = content.indexOf('{', match.range.first)
            if (openIdx < 0) continue
            val closeIdx = findMatchingCloseBrace(content, openIdx) ?: continue
            return BraceBlockMatch(match.range.first, openIdx, closeIdx)
        }
        return null
    }

    private fun replaceOutsideNestedBlocks(
        blockBody: String,
        regex: Regex,
        transform: (MatchResult) -> String
    ): String {
        val depthMap = computeBraceDepths(blockBody)
        val sb = StringBuilder(blockBody.length)
        var cursor = 0
        for (match in regex.findAll(blockBody)) {
            val pos = match.range.first
            if (pos < depthMap.size && depthMap[pos] == 0 && !isInsideCommentOrString(blockBody, pos)) {
                sb.append(blockBody, cursor, match.range.first)
                sb.append(transform(match))
                cursor = match.range.last + 1
            }
        }
        sb.append(blockBody, cursor, blockBody.length)
        return sb.toString()
    }

    private fun findMatchingCloseBrace(content: String, openBraceIndex: Int): Int? {
        var depth = 0
        var i = openBraceIndex
        var inLineComment = false
        var inBlockComment = false
        var inDouble = false
        var inSingle = false
        while (i < content.length) {
            val c = content[i]
            val next = if (i + 1 < content.length) content[i + 1] else '\u0000'
            when {
                inLineComment -> if (c == '\n') inLineComment = false
                inBlockComment -> if (c == '*' && next == '/') {
                    inBlockComment = false
                    i++
                }
                inDouble -> {
                    if (c == '\\') i++ else if (c == '"') inDouble = false
                }
                inSingle -> {
                    if (c == '\\') i++ else if (c == '\'') inSingle = false
                }
                c == '/' && next == '/' -> {
                    inLineComment = true
                    i++
                }
                c == '/' && next == '*' -> {
                    inBlockComment = true
                    i++
                }
                c == '"' -> inDouble = true
                c == '\'' -> inSingle = true
                c == '{' -> depth++
                c == '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return null
    }

    private fun computeBraceDepths(content: String): IntArray {
        val depths = IntArray(content.length)
        var depth = 0
        var i = 0
        var inLineComment = false
        var inBlockComment = false
        var inDouble = false
        var inSingle = false
        while (i < content.length) {
            depths[i] = depth
            val c = content[i]
            val next = if (i + 1 < content.length) content[i + 1] else '\u0000'
            when {
                inLineComment -> if (c == '\n') inLineComment = false
                inBlockComment -> if (c == '*' && next == '/') {
                    inBlockComment = false
                    if (i + 1 < depths.size) depths[i + 1] = depth
                    i++
                }
                inDouble -> {
                    if (c == '\\') {
                        if (i + 1 < depths.size) depths[i + 1] = depth
                        i++
                    } else if (c == '"') inDouble = false
                }
                inSingle -> {
                    if (c == '\\') {
                        if (i + 1 < depths.size) depths[i + 1] = depth
                        i++
                    } else if (c == '\'') inSingle = false
                }
                c == '/' && next == '/' -> {
                    inLineComment = true
                    if (i + 1 < depths.size) depths[i + 1] = depth
                    i++
                }
                c == '/' && next == '*' -> {
                    inBlockComment = true
                    if (i + 1 < depths.size) depths[i + 1] = depth
                    i++
                }
                c == '"' -> inDouble = true
                c == '\'' -> inSingle = true
                c == '{' -> depth++
                c == '}' -> depth = (depth - 1).coerceAtLeast(0)
            }
            i++
        }
        return depths
    }

    private fun isInsideCommentOrString(content: String, targetIndex: Int): Boolean {
        var i = 0
        var inLineComment = false
        var inBlockComment = false
        var inDouble = false
        var inSingle = false
        while (i < targetIndex && i < content.length) {
            val c = content[i]
            val next = if (i + 1 < content.length) content[i + 1] else '\u0000'
            when {
                inLineComment -> if (c == '\n') inLineComment = false
                inBlockComment -> if (c == '*' && next == '/') {
                    inBlockComment = false
                    i++
                }
                inDouble -> {
                    if (c == '\\') i++ else if (c == '"') inDouble = false
                }
                inSingle -> {
                    if (c == '\\') i++ else if (c == '\'') inSingle = false
                }
                c == '/' && next == '/' -> {
                    inLineComment = true
                    i++
                }
                c == '/' && next == '*' -> {
                    inBlockComment = true
                    i++
                }
                c == '"' -> inDouble = true
                c == '\'' -> inSingle = true
            }
            i++
        }
        return inLineComment || inBlockComment || inDouble || inSingle
    }
}

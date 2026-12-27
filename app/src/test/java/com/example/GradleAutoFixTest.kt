package com.example

import com.example.data.remote.GeminiFixService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradleAutoFixTest {

    private val sampleGradle9Log = buildString {
        appendLine("2026-12-25T10:30:25Z   java-version: 17")
        appendLine("2026-12-25T10:30:47Z gradlew not found, generating wrapper")
        appendLine("2026-12-25T10:31:35Z e: file:///home/runner/work/android/android/app/build.gradle.kts:24:5: Unresolved reference 'compilerOptions'.")
        appendLine("2026-12-25T10:31:35Z e: file:///home/runner/work/android/android/app/build.gradle.kts:25:9: Unresolved reference 'jvmTarget'.")
        appendLine("2026-12-25T10:31:35Z For more on this, please refer to https://docs.gradle.org/9.9.4/userguide/command_line_interface.html")
        appendLine("2026-12-25T10:31:35Z Script compilation errors:")
        appendLine("2026-12-25T10:31:35Z   Line 24:     compilerOptions {")
        appendLine("2026-12-25T10:31:35Z                ^ Unresolved reference 'compilerOptions'.")
        appendLine("2026-12-25T10:31:35Z   Line 25:         jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)")
        repeat(150) { idx ->
            appendLine("2026-12-25T10:31:35Z \tat org.gradle.internal.operations.DefaultBuildOperationRunner$idx.execute(DefaultBuildOperationRunner.java:100)")
        }
        appendLine("2026-12-25T10:31:36Z BUILD FAILED in 15s")
    }

    @Test
    fun detectGradleRuntimeHintFindsWrapperVersionAndJdk() {
        val hint = GeminiFixService.detectGradleRuntimeHint(sampleGradle9Log)
        assertTrue(hint.contains("no gradlew wrapper"))
        assertTrue(hint.contains("9.9.4"))
        assertTrue(hint.contains("17"))
    }

    @Test
    fun extractRelevantBuildErrorLogKeepsCompilerErrorsAndFiltersStackNoise() {
        val extracted = GeminiFixService.extractRelevantBuildErrorLog(sampleGradle9Log, maxChars = 1_600)
        assertTrue(extracted.contains("Unresolved reference 'compilerOptions'"))
        assertTrue(extracted.contains("gradlew not found"))
        assertTrue(extracted.contains("Script compilation errors"))
        assertTrue(extracted.contains("BUILD FAILED"))
    }

    @Test
    fun expandWithGradleContextPathsAddsVersionCatalogAndRootGradle() {
        val repoPaths = listOf(
            "app/build.gradle.kts",
            "build.gradle.kts",
            "gradle/libs.versions.toml",
            "settings.gradle.kts",
            "app/src/main/java/com/example/MainActivity.kt"
        )
        val expanded = GeminiFixService.expandWithGradleContextPaths(
            targetPaths = listOf("app/build.gradle.kts"),
            allRepoPaths = repoPaths,
            buildLog = sampleGradle9Log
        )
        assertTrue(expanded.contains("app/build.gradle.kts"))
        assertTrue(expanded.contains("gradle/libs.versions.toml"))
        assertTrue(expanded.contains("build.gradle.kts"))
    }

    @Test
    fun validateGradleKtsContentRejectsUnbalancedBracesAndMisplacedCompilerOptions() {
        val brokenBraces = """
            android {
                defaultConfig {
                    versionCode = 1
            }
        """.trimIndent()
        assertNotNull(GeminiFixService.validateGradleKtsContent(brokenBraces, sampleGradle9Log))

        val stillNested = """
            android {
                compileSdk = 35
                compilerOptions {
                    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
                }
            }
        """.trimIndent()
        val nestedErr = GeminiFixService.validateGradleKtsContent(stillNested, sampleGradle9Log)
        assertNotNull(nestedErr)
        assertTrue(nestedErr!!.contains("android"))

        val fixedTopLevel = """
            android {
                compileSdk = 35
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
            }

            kotlin {
                compilerOptions {
                    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
                }
            }
        """.trimIndent()
        assertNull(GeminiFixService.validateGradleKtsContent(fixedTopLevel, sampleGradle9Log))
    }

    @Test
    fun formatPreviousAttemptsIncludesHistoryAndSkipsWhenEmpty() {
        assertFalse(GeminiFixService.formatPreviousAttempts(emptyList()).isNotBlank())
        val formatted = GeminiFixService.formatPreviousAttempts(
            listOf("Attempt 1 edited [app/build.gradle.kts]: Tried kotlinOptions")
        )
        assertTrue(formatted.contains("Attempt 1"))
        assertTrue(formatted.contains("DO NOT repeat"))
    }
}

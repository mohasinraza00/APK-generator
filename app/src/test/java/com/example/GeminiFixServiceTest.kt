package com.example

import com.example.data.local.SecurePreferences
import com.example.data.remote.GeminiFixService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiFixServiceTest {

    @Test
    fun defaultModelsAvoidRetiredIds() {
        assertFalse(SecurePreferences.DEFAULT_GROQ_MODEL in SecurePreferences.LEGACY_GROQ_MODELS)
        assertFalse(SecurePreferences.DEFAULT_GEMINI_MODEL in SecurePreferences.LEGACY_GEMINI_MODELS)
        assertTrue("llama-3.3-70b-versatile" in SecurePreferences.LEGACY_GROQ_MODELS)
        assertTrue("gemini-2.5-flash" in SecurePreferences.LEGACY_GEMINI_MODELS)
    }

    @Test
    fun prioritizeRepoPathsDropsBinariesAndRanksGradleAndKotlinFirst() {
        val raw = buildList {
            for (i in 1..200) {
                add("app/src/main/res/drawable/icon_$i.png")
            }
            add("app/src/main/res/raw/sound.mp3")
            add("app/release/app-release.apk")
            add("app/keystore.jks")
            add("app/src/main/java/com/demo/MainActivity.kt")
            add("app/build.gradle.kts")
            add("gradle/libs.versions.toml")
            add(".github/workflows/build.yml")
        }

        val prioritized = GeminiFixService.prioritizeRepoPaths(raw, maxCount = 20)
        assertFalse(prioritized.any { it.endsWith(".png") })
        assertFalse(prioritized.any { it.endsWith(".mp3") })
        assertFalse(prioritized.any { it.endsWith(".apk") })
        assertFalse(prioritized.any { it.endsWith(".jks") })
        assertTrue(prioritized.contains("app/build.gradle.kts"))
        assertTrue(prioritized.contains("gradle/libs.versions.toml"))
        assertTrue(prioritized.contains(".github/workflows/build.yml"))
        assertTrue(prioritized.contains("app/src/main/java/com/demo/MainActivity.kt"))
        assertTrue(prioritized.indexOf("app/build.gradle.kts") < prioritized.indexOf("app/src/main/java/com/demo/MainActivity.kt"))
    }

    @Test
    fun resolveTargetPathHandlesPrefixesCasingAndUniqueSuffix() {
        val repoPaths = listOf(
            "app/build.gradle.kts",
            "app/src/main/java/com/demo/MainActivity.kt",
            "app/src/main/AndroidManifest.xml"
        )

        assertEquals(
            "app/build.gradle.kts",
            GeminiFixService.resolveTargetPath("./app/build.gradle.kts", repoPaths)
        )
        assertEquals(
            "app/src/main/AndroidManifest.xml",
            GeminiFixService.resolveTargetPath("/app/src/main/androidmanifest.xml", repoPaths)
        )
        assertEquals(
            "app/src/main/java/com/demo/MainActivity.kt",
            GeminiFixService.resolveTargetPath("`MainActivity.kt`", repoPaths)
        )
    }

    @Test
    fun extractRelevantBuildErrorLogPreservesMiddleFailureAndRespectsMaxChars() {
        val headerNoise = (1..200).joinToString("\n") { "Download https://repo.maven.apache.org/pkg-$it.jar" }
        val middleError = """
            > Task :app:compileDebugKotlin FAILED
            e: file:///repo/app/src/main/java/MainActivity.kt:42:17 Unresolved reference: fooBar
            FAILURE: Build failed with an exception.
        """.trimIndent()
        val trailingNoise = (1..250).joinToString("\n") { "Cleaning temp cache entry $it" }
        val fullLog = "$headerNoise\n$middleError\n$trailingNoise\nBUILD FAILED in 1m 12s"

        val focused = GeminiFixService.extractRelevantBuildErrorLog(fullLog, maxChars = 2_000)
        assertTrue(focused.length <= 2_000)
        assertTrue(focused.contains("Unresolved reference: fooBar"))
        assertTrue(focused.contains("BUILD FAILED in 1m 12s"))
    }

    @Test
    fun extractJsonObjectHandlesCommentaryMarkdownAndBracesInsideStrings() {
        val raw = """
            Here is the proposed fix:
            ```json
            {
              "summary": "Added closing brace } to function",
              "fixedContent": "fun main() {\n    println(\"{ok}\")\n}"
            }
            ```
            Hope that helps!
        """.trimIndent()

        val extracted = GeminiFixService.extractJsonObject(raw)
        assertTrue(extracted.startsWith("{"))
        assertTrue(extracted.endsWith("}"))
        assertTrue(extracted.contains("Added closing brace } to function"))
        assertTrue(extracted.contains("println(\\\"{ok}\\\")"))
    }

    @Test
    fun validateFixedContentRejectsEmptyIdenticalAndTruncatedOutput() {
        val original = (1..60).joinToString("\n") { "val item$it = \"some moderately long string value number $it\"" }
        assertNotNull(GeminiFixService.validateFixedContent(original, "   "))
        assertNotNull(GeminiFixService.validateFixedContent(original, original))
        assertNotNull(
            GeminiFixService.validateFixedContent(
                original,
                "val item1 = \"fixed\"\n// ... rest of file unchanged ..."
            )
        )
        assertNotNull(
            GeminiFixService.validateFixedContent(
                original,
                "val item1 = \"short\""
            )
        )
        val validFix = original.replace("val item1 = \"some", "val item1 = \"fixed")
        assertNull(GeminiFixService.validateFixedContent(original, validFix))
    }

    @Test
    fun parseApiErrorDetailExtractsJsonMessageAndHandlesPlainText() {
        val jsonBody = """{"error":{"message":"The model `llama-3.3-70b-versatile` does not exist or you do not have access to it.","type":"invalid_request_error","code":"model_not_found"}}"""
        val parsed = GeminiFixService.parseApiErrorDetail(jsonBody)
        assertTrue(parsed.contains("llama-3.3-70b-versatile"))
        assertTrue(parsed.contains("does not exist"))

        val plain = GeminiFixService.parseApiErrorDetail("  Service   temporarily unavailable  ")
        assertEquals("Service temporarily unavailable", plain)
    }
}

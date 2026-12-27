package com.example

import com.example.data.remote.GeminiFixService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reproduces real-world Android XML auto-fix scenarios by intentionally injecting
 * single XML bugs (unclosed tags, unescaped ampersands, markdown fences, BOMs,
 * runner-prefixed paths, and large repos where XML files risk truncation).
 */
class XmlAutoFixTest {

    @Test
    fun prioritizeRepoPathsKeepsBuggyXmlFromBuildLogEvenInLargeProject() {
        val repoPaths = buildList {
            for (i in 1..280) {
                add("app/src/main/java/com/demo/Screen$i.kt")
            }
            add("app/src/main/res/layout/activity_main.xml")
            add("app/src/main/res/values/strings.xml")
        }
        val buildLog = """
            > Task :app:mergeDebugResources FAILED
            ERROR: /home/runner/work/demo/demo/app/src/main/res/values/strings.xml:4:12: Resource compilation failed: The element type "string" must be terminated by the matching end-tag "</string>".
        """.trimIndent()

        val prioritized = GeminiFixService.prioritizeRepoPaths(
            paths = repoPaths,
            maxCount = 250,
            buildLog = buildLog
        )
        assertTrue(
            "Expected buggy XML referenced in build log to stay in prioritized list",
            prioritized.contains("app/src/main/res/values/strings.xml")
        )
        assertEquals(
            "app/src/main/res/values/strings.xml",
            prioritized.first()
        )
    }

    @Test
    fun resolveTargetPathStripsGitHubRunnerPrefix() {
        val repoPaths = listOf(
            "app/build.gradle.kts",
            "app/src/main/res/values/strings.xml",
            "app/src/main/res/layout/activity_main.xml"
        )
        val runnerPath = "/home/runner/work/mohasin-demo/mohasin-demo/app/src/main/res/values/strings.xml"
        assertEquals(
            "app/src/main/res/values/strings.xml",
            GeminiFixService.resolveTargetPath(runnerPath, repoPaths)
        )

        val fileUriPath = "file:///home/runner/work/mohasin-demo/mohasin-demo/app/src/main/res/layout/activity_main.xml"
        assertEquals(
            "app/src/main/res/layout/activity_main.xml",
            GeminiFixService.resolveTargetPath(fileUriPath, repoPaths)
        )
    }

    @Test
    fun cleanFixedFileContentStripsMarkdownFencesAndXmlBom() {
        val fencedXml = """
            ```xml
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">Demo App</string>
            </resources>
            ```
        """.trimIndent()

        val cleaned = GeminiFixService.cleanFixedFileContent(fencedXml, "app/src/main/res/values/strings.xml")
        assertTrue("Expected XML declaration at start, got: $cleaned", cleaned.startsWith("<?xml"))
        assertFalse("Expected markdown fence removed", cleaned.contains("```"))

        val bomXml = "\uFEFF<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources><string name=\"a\">OK</string></resources>"
        val cleanedBom = GeminiFixService.cleanFixedFileContent(bomXml, "app/src/main/res/values/strings.xml")
        assertFalse("Expected UTF-8 BOM stripped for XML", cleanedBom.startsWith("\uFEFF"))
    }

    @Test
    fun cleanFixedFileContentUnescapesDoubleEscapedXmlNewlinesWithoutBreakingStringResources() {
        val doubleEscaped = """<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <string name="app_name">Demo</string>\n</resources>"""
        val cleaned = GeminiFixService.cleanFixedFileContent(doubleEscaped, "app/src/main/res/values/strings.xml")
        assertTrue(cleaned.contains("\n<resources>"))
        assertFalse(cleaned.contains("\\n<resources>"))

        val normalXmlWithEscapedNewlineInText = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="msg">Line 1\nLine 2</string>
            </resources>
        """.trimIndent()
        val preserved = GeminiFixService.cleanFixedFileContent(
            normalXmlWithEscapedNewlineInText,
            "app/src/main/res/values/strings.xml"
        )
        assertTrue(preserved.contains("Line 1\\nLine 2"))
    }

    @Test
    fun validateFixedContentCatchesBrokenXmlAndAcceptsValidXmlFix() {
        val buggyOriginal = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">Demo & App
            </resources>
        """.trimIndent()

        // Still broken (missing closing tag)
        val stillBrokenTag = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">Demo &amp; App
            </resources>
        """.trimIndent()
        assertNotNull(
            "Expected unclosed <string> tag to fail XML validation",
            GeminiFixService.validateFixedContent(
                buggyOriginal,
                stillBrokenTag,
                "app/src/main/res/values/strings.xml"
            )
        )

        // Still broken (unescaped ampersand)
        val unescapedAmp = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">Demo & App</string>
            </resources>
        """.trimIndent()
        assertNotNull(
            "Expected unescaped & to fail XML validation",
            GeminiFixService.validateFixedContent(
                buggyOriginal,
                unescapedAmp,
                "app/src/main/res/values/strings.xml"
            )
        )

        // Valid fix
        val validFix = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">Demo &amp; App</string>
            </resources>
        """.trimIndent()
        assertNull(
            "Expected valid XML fix to pass validation",
            GeminiFixService.validateFixedContent(
                buggyOriginal,
                validFix,
                "app/src/main/res/values/strings.xml"
            )
        )
    }

    @Test
    fun extractRelevantBuildErrorLogPreservesXmlFatalErrorInMiddleOfLargeLog() {
        val prefix = (1..200).joinToString("\n") { "Compiling dependency artifact-$it..." }
        val xmlError = """
            > Task :app:mergeDebugResources FAILED
            [Fatal Error] strings.xml:4:15: The element type "string" must be terminated by the matching end-tag "</string>".
            Execution failed for task ':app:mergeDebugResources'.
            > A failure occurred while executing com.android.build.gradle.internal.res.ResourceCompilerRunnable
               > Resource compilation failed (Failed to compile values resource file /home/runner/work/demo/demo/app/src/main/res/values/strings.xml)
        """.trimIndent()
        val suffix = (1..250).joinToString("\n") { "Post-build step cleanup item $it" }
        val fullLog = "$prefix\n$xmlError\n$suffix\nBUILD FAILED in 42s"

        val focused = GeminiFixService.extractRelevantBuildErrorLog(fullLog, maxChars = 2_000)
        assertTrue(focused.contains("strings.xml"))
        assertTrue(focused.contains("Resource compilation failed"))
        assertTrue(focused.contains("must be terminated"))
    }

    @Test
    fun extractMentionedRepoPathsFindsMultipleBrokenFilesFromLog() {
        val repoPaths = listOf(
            "app/build.gradle.kts",
            "app/src/main/java/com/demo/MainActivity.kt",
            "app/src/main/res/layout/activity_main.xml",
            "app/src/main/res/values/strings.xml",
            "app/src/main/res/values/colors.xml"
        )
        val multiErrorLog = """
            e: file:///home/runner/work/demo/demo/app/src/main/java/com/demo/MainActivity.kt:12:5 Unresolved reference: binding
            ERROR: /home/runner/work/demo/demo/app/src/main/res/layout/activity_main.xml:8: AAPT: error: unknown attribute
            ERROR: /home/runner/work/demo/demo/app/src/main/res/values/strings.xml:3: Resource compilation failed
        """.trimIndent()

        val found = GeminiFixService.extractMentionedRepoPaths(repoPaths, multiErrorLog, maxCount = 5)
        assertEquals(3, found.size)
        assertTrue(found.contains("app/src/main/java/com/demo/MainActivity.kt"))
        assertTrue(found.contains("app/src/main/res/layout/activity_main.xml"))
        assertTrue(found.contains("app/src/main/res/values/strings.xml"))
    }

    @Test
    fun batchFixSignatureIgnoresOrdering() {
        val sig1 = com.example.ui.viewmodel.BuildStatusViewModel.computeBatchFixSignature(
            listOf(
                "app/src/main/res/values/strings.xml" to "<resources/>",
                "app/src/main/java/MainActivity.kt" to "class MainActivity"
            )
        )
        val sig2 = com.example.ui.viewmodel.BuildStatusViewModel.computeBatchFixSignature(
            listOf(
                "app/src/main/java/MainActivity.kt" to "class MainActivity",
                "app/src/main/res/values/strings.xml" to "<resources/>"
            )
        )
        assertEquals(sig1, sig2)
    }
}

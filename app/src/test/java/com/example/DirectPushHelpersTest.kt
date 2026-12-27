package com.example

import com.example.directpush.DirectPushFile
import com.example.directpush.DirectPushHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectPushHelpersTest {

    @Test
    fun normalizePathSanitizesSlashesAndRejectsTraversal() {
        assertEquals("app/src/Main.kt", DirectPushHelpers.normalizePath("./app\\src\\Main.kt"))
        assertEquals("build.gradle.kts", DirectPushHelpers.normalizePath("/build.gradle.kts"))
        assertEquals("", DirectPushHelpers.normalizePath("../secret.txt"))
        assertEquals("", DirectPushHelpers.normalizePath("app/../../etc/passwd"))
    }

    @Test
    fun shouldSkipBuildJunkExcludesCachesAndLocalPropertiesOnly() {
        assertTrue(DirectPushHelpers.shouldSkipBuildJunk("local.properties"))
        assertTrue(DirectPushHelpers.shouldSkipBuildJunk(".git/config"))
        assertTrue(DirectPushHelpers.shouldSkipBuildJunk(".gradle/8.9/file.bin"))
        assertTrue(DirectPushHelpers.shouldSkipBuildJunk("app/build/outputs/apk/debug/app.apk"))
        assertTrue(DirectPushHelpers.shouldSkipBuildJunk("build/intermediates/classes"))
        assertTrue(DirectPushHelpers.shouldSkipBuildJunk("app/app.iml"))

        assertFalse(DirectPushHelpers.shouldSkipBuildJunk("build.gradle.kts"))
        assertFalse(DirectPushHelpers.shouldSkipBuildJunk("app/build.gradle.kts"))
        assertFalse(DirectPushHelpers.shouldSkipBuildJunk("app/src/main/java/MainActivity.kt"))
        assertFalse(DirectPushHelpers.shouldSkipBuildJunk(".github/workflows/manual-build.yml"))
    }

    @Test
    fun stripCommonRootFolderUnwrapsSingleWrapperDirectory() {
        val wrapped = listOf(
            DirectPushFile("MyApp-main/settings.gradle.kts", byteArrayOf(1)),
            DirectPushFile("MyApp-main/app/build.gradle.kts", byteArrayOf(2))
        )
        val stripped = DirectPushHelpers.stripCommonRootFolder(wrapped)
        assertEquals(listOf("settings.gradle.kts", "app/build.gradle.kts"), stripped.map { it.path })

        val mixed = listOf(
            DirectPushFile("settings.gradle.kts", byteArrayOf(1)),
            DirectPushFile("app/build.gradle.kts", byteArrayOf(2))
        )
        assertEquals(mixed.map { it.path }, DirectPushHelpers.stripCommonRootFolder(mixed).map { it.path })
    }

    @Test
    fun sanitizeAndValidateRepoNames() {
        assertEquals("my-cool-app", DirectPushHelpers.sanitizeRepoName("  my cool app!  "))
        assertNull(DirectPushHelpers.validateRepoName("my-android_app.1"))
        assertNotNull(DirectPushHelpers.validateRepoName(""))
        assertNotNull(DirectPushHelpers.validateRepoName("bad/name"))
        assertNotNull(DirectPushHelpers.validateRepoName(".."))
    }

    @Test
    fun executableScriptDetectionAndManualWorkflowYaml() {
        assertTrue(DirectPushHelpers.isExecutableScript("gradlew"))
        assertTrue(DirectPushHelpers.isExecutableScript("scripts/build.sh"))
        assertFalse(DirectPushHelpers.isExecutableScript("app/build.gradle.kts"))

        val yaml = DirectPushHelpers.manualBuildWorkflowYaml()
        assertTrue(yaml.contains("workflow_dispatch:"))
        assertFalse(yaml.contains("\n  push:"))
        assertTrue(yaml.contains("assembleDebug"))
        assertTrue(yaml.contains("assembleRelease"))
        assertTrue(yaml.contains("bundleRelease"))
    }

    @Test
    fun formattingHelpersProduceReadableStrings() {
        assertEquals("512 B", DirectPushHelpers.formatBytes(512L))
        assertEquals("2.0 KB", DirectPushHelpers.formatBytes(2048L))
        assertEquals("1m 5s", DirectPushHelpers.formatDuration(65_000L))
        assertEquals("4s", DirectPushHelpers.formatDuration(4_200L))
        assertEquals("0 KB/s", DirectPushHelpers.formatSpeed(0.0))
    }
}

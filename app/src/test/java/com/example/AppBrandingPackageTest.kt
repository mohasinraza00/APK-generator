package com.example

import com.example.core.AppBrandingPatcher
import com.example.ui.components.formatElapsedDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBrandingPackageTest {

    @Test
    fun isValidPackageNameAcceptsStandardAndroidIdsOnly() {
        assertTrue(AppBrandingPatcher.isValidPackageName("com.example.myapp"))
        assertTrue(AppBrandingPatcher.isValidPackageName("com.mohasin.builder_v2"))
        assertTrue(AppBrandingPatcher.isValidPackageName("org.app"))
        assertFalse(AppBrandingPatcher.isValidPackageName(""))
        assertFalse(AppBrandingPatcher.isValidPackageName("singleword"))
        assertFalse(AppBrandingPatcher.isValidPackageName("com.123bad.app"))
        assertFalse(AppBrandingPatcher.isValidPackageName("com.bad space.app"))
        assertFalse(AppBrandingPatcher.isValidPackageName("com.bad-.app"))
    }

    @Test
    fun applyApplicationIdPatchUpdatesOnlyApplicationIdInKotlinDsl() {
        val gradle = """
            android {
                namespace = "com.original.ns"
                defaultConfig {
                    applicationId = "com.original.app"
                    versionCode = 1
                }
            }
        """.trimIndent()
        assertEquals("com.original.app", AppBrandingPatcher.parseApplicationIdFromGradle(gradle))

        val patched = AppBrandingPatcher.applyApplicationIdPatch(gradle, "com.custom.newapp")
        assertTrue(patched.contains("""applicationId = "com.custom.newapp""""))
        assertTrue(patched.contains("""namespace = "com.original.ns""""))
    }

    @Test
    fun applyApplicationIdPatchSupportsGroovyDsl() {
        val gradle = """
            android {
                namespace 'com.original.ns'
                defaultConfig {
                    applicationId 'com.original.groovy'
                }
            }
        """.trimIndent()
        assertEquals("com.original.groovy", AppBrandingPatcher.parseApplicationIdFromGradle(gradle))

        val patched = AppBrandingPatcher.applyApplicationIdPatch(gradle, "com.new.groovy")
        assertTrue(patched.contains("applicationId 'com.new.groovy'"))
        assertTrue(patched.contains("namespace 'com.original.ns'"))
    }

    @Test
    fun formatElapsedDurationFormatsMinutesAndHoursCleanly() {
        assertEquals("00:00", formatElapsedDuration(-500L))
        assertEquals("00:09", formatElapsedDuration(9_400L))
        assertEquals("02:15", formatElapsedDuration(135_000L))
        assertEquals("01:02:09", formatElapsedDuration(3_729_000L))
    }
}

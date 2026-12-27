package com.example

import com.example.core.BuildOptimizationConfig
import com.example.core.BuildOptimizationPatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class BuildOptimizationPatcherTest {

    @Test
    fun kotlinDslReleaseBlockIsPatchedWithoutTouchingDebugOrComments() {
        val gradle = """
            android {
                namespace = "com.demo.app"
                buildTypes {
                    // release { isMinifyEnabled = false }
                    debug {
                        isMinifyEnabled = false
                        isShrinkResources = false
                    }
                    release {
                        isMinifyEnabled = false
                        isShrinkResources = false
                        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
                    }
                }
            }
        """.trimIndent()

        val enabled = BuildOptimizationPatcher.patchBuildGradleForR8(
            content = gradle,
            isKotlinDsl = true,
            minifyEnabled = true,
            shrinkResources = false
        )
        assertTrue(enabled.contains("release {\n            isMinifyEnabled = true\n            isShrinkResources = false"))
        assertTrue(enabled.contains("debug {\n            isMinifyEnabled = false"))
        assertTrue(enabled.contains("// release { isMinifyEnabled = false }"))

        val disabled = BuildOptimizationPatcher.patchBuildGradleForR8(
            content = enabled,
            isKotlinDsl = true,
            minifyEnabled = false,
            shrinkResources = true // must be forced false when minify is off
        )
        assertTrue(disabled.contains("release {\n            isMinifyEnabled = false\n            isShrinkResources = false"))
    }

    @Test
    fun groovyDslInsertsMinifyAndProguardFilesWhenMissing() {
        val groovy = """
            android {
                buildTypes {
                    release {
                        signingConfig signingConfigs.release
                    }
                    debug {
                        minifyEnabled false
                    }
                }
            }
        """.trimIndent()

        val patched = BuildOptimizationPatcher.patchBuildGradleForR8(
            content = groovy,
            isKotlinDsl = false,
            minifyEnabled = true,
            shrinkResources = true
        )
        assertTrue(patched.contains("minifyEnabled true"))
        assertTrue(patched.contains("shrinkResources true"))
        assertTrue(patched.contains("proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'"))
        assertTrue(patched.contains("debug {\n            minifyEnabled false"))
    }

    @Test
    fun shrinkResourcesIsForcedOffWhenMinifyDisabled() {
        val cfg = BuildOptimizationConfig(
            autoHealEnabled = true,
            r8MinifyEnabled = false,
            r8ShrinkResources = true,
            r8SafeCompatMode = true
        )
        assertFalse(cfg.effectiveShrinkResources)
        assertFalse(cfg.effectiveSafeCompatMode)
    }

    @Test
    fun mergeSafeProguardRulesIsIdempotentAndPreservesUserRules() {
        val existing = """
            # Custom user rule
            -keep class com.custom.Secret { *; }
        """.trimIndent()

        val first = BuildOptimizationPatcher.mergeSafeProguardRules(existing, "com.demo.app")
        val second = BuildOptimizationPatcher.mergeSafeProguardRules(first, "com.demo.app")

        assertEquals(first, second)
        assertTrue(first.contains("-keep class com.custom.Secret { *; }"))
        assertTrue(first.contains("com.demo.app.**.model.**"))
        assertTrue(first.contains("-keep @androidx.room.Entity class * { *; }"))
        assertTrue(first.contains("@android.webkit.JavascriptInterface"))
        assertTrue(first.contains("com.google.gson.reflect.TypeToken"))
        assertTrue(first.contains("com.squareup.moshi.JsonClass"))
        assertTrue(first.contains("kotlinx.serialization"))
    }

    @Test
    fun gradlePropertiesBumpsLowHeapAndSetsR8SafeCompatMode() {
        val initial = """
            org.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8
            android.enableR8.fullMode=true
        """.trimIndent()

        val updated = BuildOptimizationPatcher.patchGradleProperties(
            content = initial,
            ensureAutoHealDefaults = true,
            r8MinifyEnabled = true,
            r8SafeCompatMode = true
        )
        assertTrue(updated.contains("-Xmx3072m"))
        assertTrue(updated.contains("android.useAndroidX=true"))
        assertTrue(updated.contains("android.enableR8.fullMode=false"))
        assertFalse(updated.contains("android.enableR8.fullMode=true"))

        // Larger heap stays untouched
        val largeHeap = "org.gradle.jvmargs=-Xmx4096m -Dfile.encoding=UTF-8\n"
        val kept = BuildOptimizationPatcher.patchGradleProperties(
            content = largeHeap,
            ensureAutoHealDefaults = true,
            r8MinifyEnabled = false,
            r8SafeCompatMode = true
        )
        assertTrue(kept.contains("-Xmx4096m"))
    }

    @Test
    fun applyToProjectPerformsAutoHealAndSafeR8Setup() {
        val dir = createTempDirectory("opt_test").toFile()
        try {
            val appDir = File(dir, "app").apply { mkdirs() }
            File(dir, "local.properties").writeText("sdk.dir=/old/mac/sdk\n")
            File(dir, "gradlew").writeText("#!/bin/sh\r\necho hi\r\n")
            File(appDir, "build.gradle.kts").writeText(
                """
                android {
                    namespace = "com.example.shop"
                    buildTypes {
                        release {
                            isMinifyEnabled = false
                        }
                    }
                }
                """.trimIndent()
            )

            val report = BuildOptimizationPatcher.applyToProject(
                projectRoot = dir,
                config = BuildOptimizationConfig(
                    autoHealEnabled = true,
                    r8MinifyEnabled = true,
                    r8ShrinkResources = false,
                    r8SafeCompatMode = true
                )
            )
            assertFalse(File(dir, "local.properties").exists())
            assertFalse(File(dir, "gradlew").readText().contains("\r"))
            assertTrue(report.gradlePatched)
            assertTrue(report.proguardUpdated)
            assertTrue(report.gradlePropertiesUpdated)
            assertTrue(File(appDir, "proguard-rules.pro").exists())
            assertTrue(File(dir, "gradle.properties").readText().contains("android.enableR8.fullMode=false"))
        } finally {
            dir.deleteRecursively()
        }
    }
}

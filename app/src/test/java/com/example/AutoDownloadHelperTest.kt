package com.example

import com.example.core.AutoDownloadHelper
import com.example.core.SavedArtifactRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoDownloadHelperTest {

    @Test
    fun buildArtifactFileNameSanitizesNameAndVersion() {
        assertEquals(
            "My-App-Pro-v1.2.0-release.apk",
            AutoDownloadHelper.buildArtifactFileName("My App / Pro!", "1.2.0", "release", "apk")
        )
        assertEquals(
            "app-v1.0.0-debug.apk",
            AutoDownloadHelper.buildArtifactFileName("   ", " ", "Debug", ".apk")
        )
        assertEquals(
            "Shop-v2.1-aab.aab",
            AutoDownloadHelper.buildArtifactFileName("Shop", "2.1", "aab", "aab")
        )
    }

    @Test
    fun mimeTypeMatchesArtifactExtension() {
        assertEquals("application/vnd.android.package-archive", AutoDownloadHelper.mimeTypeForExtension("apk"))
        assertEquals("application/octet-stream", AutoDownloadHelper.mimeTypeForExtension("aab"))
    }

    @Test
    fun savedArtifactRecordRoundTripsSafely() {
        val original = SavedArtifactRecord(
            artifactId = 987654321L,
            variantKey = "release",
            fileName = "My|App%20v1.1.11-release.apk",
            displayLocation = "Downloads/MohasinBuilder/My|App%20v1.1.11-release.apk",
            uriString = "content://media/external/downloads/42?name=a|b%c",
            extension = "apk",
            sizeBytes = 14_500_000L
        )
        val encoded = AutoDownloadHelper.encodeRecord(original)
        val decoded = AutoDownloadHelper.decodeRecord(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun decodeRecordRejectsInvalidInput() {
        assertNull(AutoDownloadHelper.decodeRecord(null))
        assertNull(AutoDownloadHelper.decodeRecord(""))
        assertNull(AutoDownloadHelper.decodeRecord("not|enough|parts"))
        assertNull(AutoDownloadHelper.decodeRecord("abc|release|f|loc|content://x|apk|10"))
    }

    @Test
    fun buildCacheFileNamePrefixesArtifactIdAndSanitizes() {
        assertEquals(
            "12345_My-App-v1.0-release.apk",
            AutoDownloadHelper.buildCacheFileName(12345L, "My App/v1.0-release.apk")
        )
    }
}

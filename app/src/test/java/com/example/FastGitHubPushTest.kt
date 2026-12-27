package com.example

import com.example.data.remote.GitHubClient
import com.example.data.remote.GitTreeEntryInput
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastGitHubPushTest {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    @Test
    fun computeGitBlobSha1MatchesStandardGitHashes() {
        assertEquals(
            "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391",
            GitHubClient.computeGitBlobSha1(ByteArray(0))
        )
        assertEquals(
            "ce013625030ba8dba906f756967f9e9ca394464a",
            GitHubClient.computeGitBlobSha1("hello\n".toByteArray(Charsets.UTF_8))
        )
        assertEquals(
            40,
            GitHubClient.computeGitBlobSha1(byteArrayOf(0x00, 0x01, 0x7F, 0xFF.toByte())).length
        )
    }

    @Test
    fun tryDecodeInlineUtf8TextAcceptsValidTextAndRejectsBinaryOrOversize() {
        assertEquals("", GitHubClient.tryDecodeInlineUtf8Text(ByteArray(0)))

        val kotlinSource = "package com.demo\r\nfun main() = println(\"OK\")\n"
        assertEquals(
            kotlinSource,
            GitHubClient.tryDecodeInlineUtf8Text(kotlinSource.toByteArray(Charsets.UTF_8))
        )

        val utf8Unicode = "val label = \"café ✓\""
        assertEquals(
            utf8Unicode,
            GitHubClient.tryDecodeInlineUtf8Text(utf8Unicode.toByteArray(Charsets.UTF_8))
        )

        // NUL byte indicates binary file
        assertNull(GitHubClient.tryDecodeInlineUtf8Text(byteArrayOf('a'.code.toByte(), 0x00, 'b'.code.toByte())))

        // Invalid UTF-8 byte sequence
        assertNull(GitHubClient.tryDecodeInlineUtf8Text(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0xFD.toByte())))

        // Exceeds max inline byte limit
        val oversized = ByteArray(GitHubClient.MAX_INLINE_FILE_BYTES + 1) { 'a'.code.toByte() }
        assertNull(GitHubClient.tryDecodeInlineUtf8Text(oversized))
    }

    @Test
    fun fileModeForPathAssignsExecutableBitCorrectly() {
        assertEquals("100755", GitHubClient.fileModeForPath("gradlew"))
        assertEquals("100755", GitHubClient.fileModeForPath("scripts/setup.sh"))
        assertEquals("100644", GitHubClient.fileModeForPath("app/build.gradle.kts"))
    }

    @Test
    fun gitTreeEntryInputOmitsNullShaOrContentInJson() {
        val adapter = moshi.adapter(GitTreeEntryInput::class.java)

        val shaEntry = GitTreeEntryInput(
            path = "app/res/drawable/logo.png",
            mode = "100644",
            type = "blob",
            sha = "0123456789abcdef0123456789abcdef01234567"
        )
        val shaJson = adapter.toJson(shaEntry)
        assertNotNull(shaJson)
        assertTrue(shaJson.contains("\"sha\":\"0123456789abcdef0123456789abcdef01234567\""))
        assertFalse(shaJson.contains("\"content\":"))

        val inlineEntry = GitTreeEntryInput(
            path = "settings.gradle.kts",
            mode = "100644",
            type = "blob",
            content = "rootProject.name = \"Demo\""
        )
        val inlineJson = adapter.toJson(inlineEntry)
        assertNotNull(inlineJson)
        assertTrue(inlineJson.contains("\"content\":\"rootProject.name = \\\"Demo\\\"\""))
        assertFalse(inlineJson.contains("\"sha\":"))
    }
}

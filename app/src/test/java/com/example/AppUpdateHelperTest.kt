package com.example

import com.example.core.AppUpdateHelper
import com.example.data.local.SecurePreferences
import com.example.data.remote.GitHubRelease
import com.example.data.remote.GitHubReleaseAsset
import java.io.File
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateHelperTest {

    @Test
    fun parseRepoSlugHandlesOwnerRepoAndUrls() {
        assertEquals("mohasinrazabd88-1" to "APK-builder", AppUpdateHelper.parseRepoSlug("mohasinrazabd88-1/APK-builder"))
        assertEquals(
            "mohasinrazabd88-1" to "APK-builder",
            AppUpdateHelper.parseRepoSlug("https://github.com/mohasinrazabd88-1/APK-builder.git")
        )
        assertEquals("user" to "repo", AppUpdateHelper.parseRepoSlug("github.com/user/repo/"))
        assertNull(AppUpdateHelper.parseRepoSlug("invalid"))
        assertNull(AppUpdateHelper.parseRepoSlug(""))
    }

    @Test
    fun isNewerVersionComparesSemanticTagsCorrectly() {
        assertTrue(AppUpdateHelper.isNewerVersion("v1.1", "1.0"))
        assertTrue(AppUpdateHelper.isNewerVersion("v1.0.1", "1.0"))
        assertTrue(AppUpdateHelper.isNewerVersion("release-2.0.0", "1.9.9"))
        assertFalse(AppUpdateHelper.isNewerVersion("v1.0", "1.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("v1.0.0", "1.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("v0.9.5", "1.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("v1.0.9", "1.1.0"))
    }

    @Test
    fun selectBestApkAssetPrefersReleaseApk() {
        val debugApk = GitHubReleaseAsset(id = 1, name = "app-debug.apk", size = 100)
        val releaseApk = GitHubReleaseAsset(id = 2, name = "mohasin-builder-release.apk", size = 200)
        val mapping = GitHubReleaseAsset(id = 3, name = "mapping.txt", size = 50)

        assertEquals(releaseApk, AppUpdateHelper.selectBestApkAsset(listOf(mapping, debugApk, releaseApk)))
        assertEquals(debugApk, AppUpdateHelper.selectBestApkAsset(listOf(mapping, debugApk)))
        assertNull(AppUpdateHelper.selectBestApkAsset(listOf(mapping)))
    }

    @Test
    fun moshiParsesGitHubReleaseJson() {
        val json = """
            {
              "id": 42,
              "tag_name": "v1.2.0",
              "name": "Mohasin Builder 1.2.0",
              "body": "Bug fixes and faster uploads",
              "html_url": "https://github.com/u/r/releases/tag/v1.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "id": 99,
                  "name": "app-release.apk",
                  "size": 123456,
                  "url": "https://api.github.com/repos/u/r/releases/assets/99",
                  "browser_download_url": "https://github.com/u/r/releases/download/v1.2.0/app-release.apk"
                }
              ]
            }
        """.trimIndent()
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val release = moshi.adapter(GitHubRelease::class.java).fromJson(json)
        assertNotNull(release)
        assertEquals("v1.2.0", release!!.tagName)
        assertEquals(1, release.assets.size)
        assertEquals("app-release.apk", release.assets[0].name)
    }

    @Test
    fun isValidHttpUrlAcceptsHttpAndHttpsOnly() {
        assertTrue(AppUpdateHelper.isValidHttpUrl("https://mohasin.free.nf/app-update.php"))
        assertTrue(AppUpdateHelper.isValidHttpUrl("http://example.com/update.json"))
        assertFalse(AppUpdateHelper.isValidHttpUrl(""))
        assertFalse(AppUpdateHelper.isValidHttpUrl("javascript:alert(1)"))
        assertFalse(AppUpdateHelper.isValidHttpUrl("ftp://example.com/app.apk"))
        assertFalse(AppUpdateHelper.isValidHttpUrl("https://"))
    }

    @Test
    fun parseCustomUpdateJsonParsesValidAndEscapedPayloads() {
        val validJson = """
            {
              "versionCode": 2,
              "versionName": "1.0.2",
              "notes": "Line 1\nImproved \"Fast\" mode",
              "apkUrl": "https:\/\/mohasin.free.nf\/downloads\/mohasin-v1.0.2.apk"
            }
        """.trimIndent()
        val parsed = AppUpdateHelper.parseCustomUpdateJson(validJson)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.versionCode)
        assertEquals("1.0.2", parsed.versionName)
        assertEquals("Line 1\nImproved \"Fast\" mode", parsed.notes)
        assertEquals("https://mohasin.free.nf/downloads/mohasin-v1.0.2.apk", parsed.apkUrl)

        val stringCodeJson = """{"versionCode":"5","versionName":"2.0","apkUrl":"https://mohasin.free.nf/app.apk"}"""
        val parsedStringCode = AppUpdateHelper.parseCustomUpdateJson(stringCodeJson)
        assertNotNull(parsedStringCode)
        assertEquals(5, parsedStringCode!!.versionCode)
        assertEquals("2.0", parsedStringCode.versionName)
        assertEquals("", parsedStringCode.notes)

        assertNull(AppUpdateHelper.parseCustomUpdateJson("<html>error</html>"))
        assertNull(AppUpdateHelper.parseCustomUpdateJson("""{"versionCode":0,"apkUrl":"https://mohasin.free.nf/app.apk"}"""))
        assertNull(AppUpdateHelper.parseCustomUpdateJson("""{"versionCode":2,"apkUrl":"javascript:bad()"}"""))
        assertNull(AppUpdateHelper.parseCustomUpdateJson("""{"versionName":"1.0.2"}"""))
    }

    @Test
    fun isNewerCustomUpdateComparesVersionCode() {
        val remoteV2 = AppUpdateHelper.parseCustomUpdateJson(
            """{"versionCode":2,"versionName":"1.0.2","apkUrl":"https://mohasin.free.nf/app.apk"}"""
        )!!
        assertTrue(AppUpdateHelper.isNewerCustomUpdate(remoteV2, 1))
        assertFalse(AppUpdateHelper.isNewerCustomUpdate(remoteV2, 2))
        assertFalse(AppUpdateHelper.isNewerCustomUpdate(remoteV2, 3))
    }

    @Test
    fun parseCustomUpdateJsonHandlesSizeBytesAndSha256FromProductionPayload() {
        val raw = """{"versionCode":2,"versionName":"1.1.3","notes":"","apkUrl":"https://mohasin.free.nf/app-download.php?app=apk-generator&v=2","sizeBytes":19640400,"sha256":"F62B831DAD7D71865C329EB7783E5AAD923AD56051EBE808019132BB848C69CB"}"""
        val info = AppUpdateHelper.parseCustomUpdateJson(raw)
        assertNotNull(info)
        assertEquals(2, info!!.versionCode)
        assertEquals("1.1.3", info.versionName)
        assertEquals("https://mohasin.free.nf/app-download.php?app=apk-generator&v=2", info.apkUrl)
        assertEquals(19_640_400L, info.sizeBytes)
        assertEquals("f62b831dad7d71865c329eb7783e5aad923ad56051ebe808019132bb848c69cb", info.sha256)
    }

    @Test
    fun defaultUpdateRepoIsGitHub() {
        assertEquals(
            "mohasinraza00/APK-generator",
            SecurePreferences.DEFAULT_UPDATE_REPO
        )
    }

    @Test
    fun looksLikeHtmlChallengeDetectsAntiBotPages() {
        val challenge = """<html><body><script type="text/javascript" src="/aes.js"></script><script>document.cookie="__test=abc";</script></body></html>"""
        assertTrue(AppUpdateHelper.looksLikeHtmlChallenge(challenge))
        assertTrue(AppUpdateHelper.looksLikeHtmlChallenge("<!DOCTYPE html><html><body>wait</body></html>"))
        assertFalse(AppUpdateHelper.looksLikeHtmlChallenge("""{"versionCode":2,"apkUrl":"https://mohasin.free.nf/app.apk"}"""))
        assertFalse(AppUpdateHelper.looksLikeHtmlChallenge(""))
    }

    @Test
    fun computeSha256MatchesKnownDigest() {
        val temp = File.createTempFile("sha_test", ".bin")
        try {
            temp.writeText("abc", Charsets.UTF_8)
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                AppUpdateHelper.computeSha256(temp)
            )
        } finally {
            temp.delete()
        }
    }

    @Test
    fun defaultGitHubReleasesLatestUrlIsPermanent() {
        assertEquals(
            "https://github.com/mohasinraza00/APK-generator/releases/latest",
            SecurePreferences.DEFAULT_GITHUB_RELEASES_LATEST_URL
        )
        val sampleUrl = "https://github.com/mohasinraza00/APK-generator/releases/download/1.1.18/apk-generator-v1.1.18-release.apk"
        val parsed = AppUpdateHelper.parseGitHubReleaseDirectUrl(sampleUrl)
        assertNotNull(parsed)
        assertEquals(0, parsed!!.versionCode)
        assertEquals("1.1.18", parsed.versionName)
        assertEquals("GitHub Releases", parsed.sourceLabel)
        assertEquals(sampleUrl, parsed.apkUrl)
        assertTrue(AppUpdateHelper.isUpdateNewer(parsed, 17, "1.1.17"))
        assertFalse(AppUpdateHelper.isUpdateNewer(parsed, 18, "1.1.18"))
        assertFalse(AppUpdateHelper.isUpdateNewer(parsed, 19, "1.1.19"))
        assertNull(AppUpdateHelper.parseGitHubReleaseDirectUrl("https://example.com/app.apk"))
    }
}

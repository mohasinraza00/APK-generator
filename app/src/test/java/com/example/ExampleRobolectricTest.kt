package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.WebAppConfig
import com.example.core.WebAppProjectGenerator
import com.example.core.WebAppSource
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun generatedWebAppIncludesMicrophoneAndCompliantFileUpload() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val result = WebAppProjectGenerator.generate(
      context = context,
      config = WebAppConfig(
        appName = "Upload Demo",
        packageName = "com.example.uploaddemo",
        versionName = "1.0.0",
        versionCode = 1,
        source = WebAppSource.WebLink("https://example.com")
      )
    )
    try {
      val manifest = File(result.extractedDir, "app/src/main/AndroidManifest.xml").readText()
      assertTrue(manifest.contains("android.permission.RECORD_AUDIO"))
      assertTrue(manifest.contains("android.permission.MODIFY_AUDIO_SETTINGS"))
      assertFalse(manifest.contains("android.permission.READ_EXTERNAL_STORAGE"))
      assertFalse(manifest.contains("android.permission.WRITE_EXTERNAL_STORAGE"))
      assertFalse(manifest.contains("android.permission.READ_MEDIA_IMAGES"))
      assertFalse(manifest.contains("android.permission.READ_MEDIA_VIDEO"))

      val mainActivity = File(
        result.extractedDir,
        "app/src/main/java/com/example/uploaddemo/MainActivity.kt"
      ).readText()
      assertTrue(mainActivity.contains("PickVisualMedia"))
      assertTrue(mainActivity.contains("PickMultipleVisualMedia"))
      assertTrue(mainActivity.contains("ACTION_OPEN_DOCUMENT"))
      assertTrue(mainActivity.contains("onPermissionRequest"))
      assertTrue(mainActivity.contains("RESOURCE_AUDIO_CAPTURE"))
    } finally {
      result.extractedDir.deleteRecursively()
    }
  }
}

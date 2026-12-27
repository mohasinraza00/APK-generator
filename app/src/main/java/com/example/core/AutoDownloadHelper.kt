package com.example.core

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

data class AutoDownloadTarget(
    val uri: Uri,
    val fileName: String,
    val displayLocation: String,
    val isMediaStore: Boolean,
    val backingFile: File? = null
)

data class SavedArtifactRecord(
    val artifactId: Long,
    val variantKey: String,
    val fileName: String,
    val displayLocation: String,
    val uriString: String,
    val extension: String,
    val sizeBytes: Long
)

/**
 * Permission-free helper that automatically downloads built APK/AAB artifacts into the
 * private app cache (cacheDir/built_artifacts/) exposed through FileProvider for instant
 * installation and offline Save-to-Phone export with zero re-downloading.
 */
object AutoDownloadHelper {

    private const val SUBFOLDER = "MohasinBuilder"
    private const val CACHE_DIR_NAME = "built_artifacts"
    private const val MAX_CACHED_ARTIFACTS = 8
    private const val PREFS_NAME = "mohasin_auto_download_records"
    private const val KEY_PREFIX = "artifact_"

    fun buildArtifactFileName(
        projectName: String,
        versionName: String,
        variantLabel: String,
        extension: String
    ): String {
        val safeName = projectName.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "-")
            .trim('-', '.', '_')
            .ifBlank { "app" }
            .take(40)
        val safeVer = versionName.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), ".")
            .trim('.')
            .ifBlank { "1.0.0" }
            .take(20)
        val safeVariant = variantLabel.trim().lowercase().ifBlank { "build" }
        val safeExt = extension.trim().lowercase().removePrefix(".")
        return "${safeName}-v${safeVer}-${safeVariant}.${safeExt}"
    }

    fun mimeTypeForExtension(extension: String): String = when (extension.lowercase().removePrefix(".")) {
        "apk" -> "application/vnd.android.package-archive"
        "aab" -> "application/octet-stream"
        else -> "application/octet-stream"
    }

    fun buildCacheFileName(artifactId: Long, fileName: String): String {
        val safe = fileName.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "-")
            .trim('-', '.')
            .ifBlank { "artifact.apk" }
        return "${artifactId}_$safe"
    }

    private fun getCacheDir(context: Context): File =
        File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }

    fun createCacheDestination(
        context: Context,
        artifactId: Long,
        fileName: String
    ): AutoDownloadTarget {
        val dir = getCacheDir(context)
        val cacheName = buildCacheFileName(artifactId, fileName)
        val file = File(dir, cacheName)
        if (file.exists()) {
            runCatching { file.delete() }
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return AutoDownloadTarget(
            uri = uri,
            fileName = fileName,
            displayLocation = "App Cache · $fileName",
            isMediaStore = false,
            backingFile = file
        )
    }

    fun getCachedArtifactFile(context: Context, artifactId: Long): File? {
        if (artifactId <= 0L) return null
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return null
        val prefix = "${artifactId}_"
        return dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(prefix) && it.length() > 0L }
            ?.maxByOrNull { it.lastModified() }
    }

    fun pruneOldCacheFiles(context: Context, keepArtifactId: Long = -1L) {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return
        val keepPrefix = if (keepArtifactId > 0L) "${keepArtifactId}_" else null
        var kept = 0
        for (file in files) {
            val mustKeep = keepPrefix != null && file.name.startsWith(keepPrefix)
            if (mustKeep || kept < MAX_CACHED_ARTIFACTS) {
                kept++
            } else {
                runCatching { file.delete() }
            }
        }
    }

    fun copyFileToUri(
        context: Context,
        sourceFile: File,
        targetUri: Uri,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<Long> = runCatching {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            throw IOException("Cached file is missing or empty.")
        }
        val total = sourceFile.length()
        var copied = 0L
        val buffer = ByteArray(64 * 1024)
        sourceFile.inputStream().use { input ->
            context.contentResolver.openOutputStream(targetUri)?.use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    onProgress(copied, total)
                }
                output.flush()
            } ?: throw IOException("Could not open destination file for writing.")
        }
        if (copied <= 0L) throw IOException("Cached file is empty.")
        copied
    }

    fun encodeRecord(record: SavedArtifactRecord): String {
        return listOf(
            record.artifactId.toString(),
            escapeField(record.variantKey),
            escapeField(record.fileName),
            escapeField(record.displayLocation),
            escapeField(record.uriString),
            escapeField(record.extension),
            record.sizeBytes.toString()
        ).joinToString("|")
    }

    fun decodeRecord(raw: String?): SavedArtifactRecord? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split('|')
        if (parts.size != 7) return null
        val artifactId = parts[0].toLongOrNull() ?: return null
        val sizeBytes = parts[6].toLongOrNull() ?: 0L
        val uriString = unescapeField(parts[4])
        if (uriString.isBlank()) return null
        return SavedArtifactRecord(
            artifactId = artifactId,
            variantKey = unescapeField(parts[1]),
            fileName = unescapeField(parts[2]),
            displayLocation = unescapeField(parts[3]),
            uriString = uriString,
            extension = unescapeField(parts[5]),
            sizeBytes = sizeBytes
        )
    }

    private fun escapeField(value: String): String {
        return value
            .replace("%", "%25")
            .replace("|", "%7C")
            .replace("\n", "%0A")
            .replace("\r", "%0D")
    }

    private fun unescapeField(value: String): String {
        return value
            .replace("%0D", "\r")
            .replace("%0A", "\n")
            .replace("%7C", "|")
            .replace("%25", "%")
    }

    fun saveArtifactRecord(context: Context, record: SavedArtifactRecord) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$KEY_PREFIX${record.artifactId}", encodeRecord(record))
            .apply()
    }

    fun getArtifactRecord(context: Context, artifactId: Long): SavedArtifactRecord? {
        if (artifactId <= 0L) return null
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("$KEY_PREFIX$artifactId", null)
        return decodeRecord(raw)
    }

    fun removeArtifactRecord(context: Context, artifactId: Long) {
        if (artifactId <= 0L) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_PREFIX$artifactId")
            .apply()
    }

    fun findValidSavedRecords(
        context: Context,
        artifactIdsByKey: Map<String, Long?>
    ): Map<String, SavedArtifactRecord> {
        val result = mutableMapOf<String, SavedArtifactRecord>()
        for ((key, artifactId) in artifactIdsByKey) {
            if (artifactId == null || artifactId <= 0L) continue
            // 1. Prefer direct private app cache file (always readable, zero MediaStore issues)
            val cachedFile = getCachedArtifactFile(context, artifactId)
            if (cachedFile != null) {
                val stored = getArtifactRecord(context, artifactId)
                val cleanName = stored?.fileName
                    ?: cachedFile.name.removePrefix("${artifactId}_").ifBlank { cachedFile.name }
                val ext = stored?.extension?.ifBlank { cachedFile.extension }
                    ?: cachedFile.extension.ifBlank { if (key == "aab") "aab" else "apk" }
                val uri = runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cachedFile)
                }.getOrNull()
                if (uri != null) {
                    val record = SavedArtifactRecord(
                        artifactId = artifactId,
                        variantKey = key,
                        fileName = cleanName,
                        displayLocation = "App Cache · $cleanName",
                        uriString = uri.toString(),
                        extension = ext,
                        sizeBytes = cachedFile.length()
                    )
                    saveArtifactRecord(context, record)
                    result[key] = record
                    continue
                }
            }
            // 2. Fallback to any previously saved external URI record if still readable
            val record = getArtifactRecord(context, artifactId) ?: continue
            val uri = runCatching { Uri.parse(record.uriString) }.getOrNull()
            if (uri != null && doesSavedUriExist(context, uri)) {
                result[key] = record
            } else {
                removeArtifactRecord(context, artifactId)
            }
        }
        return result
    }

    fun doesSavedUriExist(context: Context, uri: Uri): Boolean {
        return runCatching {
            val resolver = context.contentResolver
            val afd = resolver.openAssetFileDescriptor(uri, "r")
            if (afd != null) {
                afd.use { descriptor ->
                    val len = descriptor.length
                    if (len > 0L) return@runCatching true
                    if (len == 0L) return@runCatching false
                    if (len == AssetFileDescriptor.UNKNOWN_LENGTH) {
                        descriptor.createInputStream().use { input ->
                            return@runCatching input.read() != -1
                        }
                    }
                    false
                }
            } else {
                resolver.openInputStream(uri)?.use { input -> input.read() != -1 } ?: false
            }
        }.getOrDefault(false)
    }

    fun copyLocalArtifactToUri(
        context: Context,
        sourceUri: Uri,
        targetUri: Uri,
        expectedTotalBytes: Long = 0L,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<Long> = runCatching {
        val resolver = context.contentResolver
        val reportedTotal = expectedTotalBytes.takeIf { it > 0L } ?: runCatching {
            resolver.openAssetFileDescriptor(sourceUri, "r")?.use { it.length.takeIf { len -> len > 0L } }
        }.getOrNull() ?: 0L

        var bytesCopied = 0L
        val buffer = ByteArray(64 * 1024)
        resolver.openInputStream(sourceUri)?.use { input ->
            resolver.openOutputStream(targetUri)?.use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    bytesCopied += read
                    onProgress(bytesCopied, reportedTotal)
                }
                output.flush()
            } ?: throw IOException("Could not open destination file for writing.")
        } ?: throw IOException("Saved local file is no longer accessible.")

        if (bytesCopied <= 0L) {
            throw IOException("Saved local file is empty.")
        }
        bytesCopied
    }

    fun createDestination(
        context: Context,
        fileName: String,
        mimeType: String
    ): AutoDownloadTarget {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create file in Downloads folder.")
            val actualName = runCatching {
                resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
                }
            }.getOrNull() ?: fileName
            return AutoDownloadTarget(
                uri = uri,
                fileName = actualName,
                displayLocation = "Downloads/$SUBFOLDER/$actualName",
                isMediaStore = true
            )
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(context.cacheDir, "updates")
            val dir = File(baseDir, SUBFOLDER).apply { mkdirs() }
            val file = uniqueFile(dir, fileName)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            return AutoDownloadTarget(
                uri = uri,
                fileName = file.name,
                displayLocation = "App Files/Download/$SUBFOLDER/${file.name}",
                isMediaStore = false,
                backingFile = file
            )
        }
    }

    fun finalizeDestination(context: Context, target: AutoDownloadTarget) {
        if (target.isMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            runCatching {
                context.contentResolver.update(target.uri, values, null, null)
            }
        }
    }

    fun cleanupFailedDestination(context: Context, target: AutoDownloadTarget) {
        if (target.isMediaStore) {
            runCatching { context.contentResolver.delete(target.uri, null, null) }
        } else {
            runCatching { target.backingFile?.delete() }
        }
    }

    fun launchApkInstaller(context: Context, apkUri: Uri): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun uniqueFile(dir: File, fileName: String): File {
        val candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var counter = 1
        while (counter < 1000) {
            val next = File(dir, "$base ($counter)$ext")
            if (!next.exists()) return next
            counter++
        }
        return File(dir, "${base}_${System.currentTimeMillis()}$ext")
    }
}

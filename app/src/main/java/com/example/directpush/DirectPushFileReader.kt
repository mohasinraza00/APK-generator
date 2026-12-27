package com.example.directpush

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * Isolated file reader for Direct GitHub Push (ZIP, SAF folder tree, or individual files).
 * Reads exact raw bytes without modifying project source code.
 */
object DirectPushFileReader {

    suspend fun readFromZip(
        resolver: ContentResolver,
        zipUri: Uri,
        skipBuildJunk: Boolean
    ): Pair<String, List<DirectPushFile>> = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(resolver, zipUri) ?: "project.zip"
        val rawFiles = mutableListOf<DirectPushFile>()
        var totalBytes = 0L

        val input = resolver.openInputStream(zipUri)
            ?: throw IOException("Could not open selected ZIP file.")

        input.use { stream ->
            ZipInputStream(stream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val normalized = DirectPushHelpers.normalizePath(entry.name)
                        if (normalized.isNotBlank() &&
                            (!skipBuildJunk || !DirectPushHelpers.shouldSkipBuildJunk(normalized))
                        ) {
                            if (rawFiles.size >= DirectPushHelpers.MAX_FILE_COUNT) {
                                throw IOException("ZIP has more than ${DirectPushHelpers.MAX_FILE_COUNT} files.")
                            }
                            val bytes = readStreamWithLimit(
                                zis,
                                DirectPushHelpers.MAX_SINGLE_FILE_BYTES,
                                normalized
                            )
                            totalBytes += bytes.size
                            if (totalBytes > DirectPushHelpers.MAX_TOTAL_BYTES) {
                                throw IOException("Total extracted size exceeds 250 MB limit.")
                            }
                            rawFiles.add(DirectPushFile(normalized, bytes))
                        }
                    }
                    zis.closeEntry()
                }
            }
        }

        val cleaned = DirectPushHelpers.stripCommonRootFolder(rawFiles)
        val deduped = cleaned.associateBy { it.path }.values.toList()
        displayName to deduped
    }

    suspend fun readFromFolder(
        resolver: ContentResolver,
        treeUri: Uri,
        skipBuildJunk: Boolean
    ): Pair<String, List<DirectPushFile>> = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val folderName = queryDocumentName(resolver, treeUri, rootDocId) ?: "project-folder"
        val collected = mutableListOf<DirectPushFile>()
        var totalBytes = 0L

        fun walk(parentDocId: String, prefix: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val relPath = DirectPushHelpers.normalizePath(
                        if (prefix.isBlank()) name else "$prefix/$name"
                    )
                    if (relPath.isBlank()) continue

                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    if (isDir) {
                        if (!skipBuildJunk || !DirectPushHelpers.shouldSkipBuildJunk("$relPath/placeholder")) {
                            walk(docId, relPath)
                        }
                    } else {
                        if (skipBuildJunk && DirectPushHelpers.shouldSkipBuildJunk(relPath)) continue
                        if (collected.size >= DirectPushHelpers.MAX_FILE_COUNT) {
                            throw IOException("Folder has more than ${DirectPushHelpers.MAX_FILE_COUNT} files.")
                        }
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val bytes = resolver.openInputStream(docUri)?.use { stream ->
                            readStreamWithLimit(stream, DirectPushHelpers.MAX_SINGLE_FILE_BYTES, relPath)
                        } ?: continue
                        totalBytes += bytes.size
                        if (totalBytes > DirectPushHelpers.MAX_TOTAL_BYTES) {
                            throw IOException("Total folder size exceeds 250 MB limit.")
                        }
                        collected.add(DirectPushFile(relPath, bytes))
                    }
                }
            }
        }

        walk(rootDocId, "")
        folderName to collected
    }

    suspend fun readFromMultipleFiles(
        resolver: ContentResolver,
        uris: List<Uri>,
        skipBuildJunk: Boolean
    ): Pair<String, List<DirectPushFile>> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<DirectPushFile>()
        var totalBytes = 0L

        for (uri in uris) {
            val rawName = queryDisplayName(resolver, uri) ?: continue
            val normalized = DirectPushHelpers.normalizePath(rawName)
            if (normalized.isBlank()) continue
            if (skipBuildJunk && DirectPushHelpers.shouldSkipBuildJunk(normalized)) continue

            val bytes = resolver.openInputStream(uri)?.use { stream ->
                readStreamWithLimit(stream, DirectPushHelpers.MAX_SINGLE_FILE_BYTES, normalized)
            } ?: continue
            totalBytes += bytes.size
            if (totalBytes > DirectPushHelpers.MAX_TOTAL_BYTES) {
                throw IOException("Total selected file size exceeds 250 MB limit.")
            }
            collected.add(DirectPushFile(normalized, bytes))
        }

        val label = if (collected.size == 1) collected.first().path else "${collected.size} files selected"
        label to collected.associateBy { it.path }.values.toList()
    }

    private fun readStreamWithLimit(
        stream: java.io.InputStream,
        limitBytes: Long,
        label: String
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > limitBytes) {
                throw IOException("File \"$label\" exceeds 50 MB GitHub limit.")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun queryDocumentName(resolver: ContentResolver, treeUri: Uri, docId: String): String? {
        return runCatching {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}

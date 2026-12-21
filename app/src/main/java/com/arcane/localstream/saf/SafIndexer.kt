package com.arcane.localstream.saf

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SafIndexer(private val context: Context) {

    private val resolver: ContentResolver
        get() = context.contentResolver

    private val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    /**
     * Fast cursor-based scan of a persisted SAF tree URI.
     * Avoids DocumentFile.listFiles() IPC overhead.
     */
    suspend fun scanTree(
        treeUri: Uri,
        previousSnapshot: Map<String, IndexedEntry> = emptyMap(),
        maxDepth: Int = 32
    ): SafScanResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val results = ArrayList<IndexedEntry>(256)
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L

        fun walk(parentDocId: String, parentRelPath: String, depth: Int) {
            if (depth > maxDepth) return

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val cursor: Cursor? = try {
                resolver.query(childrenUri, projection, null, null, null)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }

            cursor?.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val mtimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (c.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) continue
                    val docId = c.getString(idIdx) ?: continue
                    val name = c.getString(nameIdx) ?: continue
                    if (name.isEmpty() || name == "." || name == "..") continue

                    val mime = c.getString(mimeIdx) ?: "application/octet-stream"
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                    val mtime = if (mtimeIdx >= 0 && !c.isNull(mtimeIdx)) c.getLong(mtimeIdx) else 0L
                    val relPath = if (parentRelPath.isEmpty()) name else "$parentRelPath/$name"
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)

                    val prev = previousSnapshot[relPath]
                    val entry = if (
                        prev != null &&
                        prev.documentId == docId &&
                        prev.isDirectory == isDir &&
                        prev.sizeBytes == size &&
                        prev.lastModifiedEpochMs == mtime
                    ) {
                        prev.copy(documentUri = docUri, displayName = name, mimeType = mime)
                    } else {
                        IndexedEntry(
                            documentId = docId,
                            parentDocumentId = parentDocId,
                            relativePath = relPath,
                            displayName = name,
                            mimeType = mime,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else size,
                            lastModifiedEpochMs = mtime,
                            documentUri = docUri
                        )
                    }

                    results.add(entry)
                    if (isDir) {
                        dirCount++
                        walk(docId, relPath, depth + 1)
                    } else {
                        fileCount++
                        totalBytes += entry.sizeBytes
                    }
                }
            }
        }

        walk(parentDocId = rootDocId, parentRelPath = "", depth = 0)

        SafScanResult(
            entries = results,
            totalFiles = fileCount,
            totalDirectories = dirCount,
            totalBytes = totalBytes,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        )
    }

    /**
     * Resolves a validated relative path inside [treeUri] to its SAF document [Uri].
     */
    suspend fun resolveDocumentUri(treeUri: Uri, rawRelativePath: String?): Uri? =
        withContext(Dispatchers.IO) {
            val guarded = PathGuard.normalizeRelativePath(rawRelativePath)
            if (guarded !is PathGuardResult.Valid) return@withContext null

            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            if (guarded.segments.isEmpty()) {
                return@withContext DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            }

            var currentDocId = rootDocId
            for (segment in guarded.segments) {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
                var nextDocId: String? = null

                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME
                    ),
                    null,
                    null,
                    null
                )?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    while (c.moveToNext()) {
                        if (idIdx >= 0 && nameIdx >= 0 && c.getString(nameIdx) == segment) {
                            nextDocId = c.getString(idIdx)
                            break
                        }
                    }
                }

                currentDocId = nextDocId ?: return@withContext null
            }

            DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDocId)
        }
}

package com.arcane.localstream.saf

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class SafScanLimits(
    val maxDepth: Int = 32,
    val maxEntries: Int = 5_000,
    val maxTotalBytes: Long = 100L * 1024L * 1024L * 1024L,
    val maxDurationMs: Long = 15_000L
) {
    init {
        require(maxDepth >= 0)
        require(maxEntries > 0)
        require(maxTotalBytes >= 0L)
        require(maxDurationMs > 0L)
    }
}

class SafIndexer(private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    /** Bounded cursor scan. A truncated result is explicitly identified to callers. */
    suspend fun scanTree(
        treeUri: Uri,
        previousSnapshot: Map<String, IndexedEntry> = emptyMap(),
        limits: SafScanLimits = SafScanLimits()
    ): SafScanResult = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val coroutineContext = currentCoroutineContext()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val results = ArrayList<IndexedEntry>(minOf(limits.maxEntries, 256))
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        var truncationReason: String? = null

        fun timeLimitReached() = System.currentTimeMillis() - startedAt >= limits.maxDurationMs

        suspend fun walk(parentDocId: String, parentRelPath: String, depth: Int) {
            coroutineContext.ensureActive()
            if (truncationReason != null) return
            if (timeLimitReached()) { truncationReason = "MAX_DURATION"; return }
            if (depth > limits.maxDepth) { truncationReason = "MAX_DEPTH"; return }

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            // Do not turn permission denial into an apparently successful empty listing.
            // SecurityException is mapped by the server to HTTP 410 so hosted clients clear stale rows.
            val cursor: Cursor? = resolver.query(childrenUri, projection, null, null, null)

            cursor?.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val mtimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (c.moveToNext()) {
                    coroutineContext.ensureActive()
                    if (truncationReason != null) break
                    if (timeLimitReached()) { truncationReason = "MAX_DURATION"; break }
                    if (results.size >= limits.maxEntries) { truncationReason = "MAX_ENTRIES"; break }
                    if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) continue

                    val docId = c.getString(idIdx) ?: continue
                    val name = c.getString(nameIdx) ?: continue
                    if (name.isEmpty() || name == "." || name == ".." ||
                        name.contains('/') || name.contains('\\') || name.contains('\u0000')
                    ) continue

                    val mime = c.getString(mimeIdx) ?: "application/octet-stream"
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                    val mtime = if (mtimeIdx >= 0 && !c.isNull(mtimeIdx)) c.getLong(mtimeIdx) else 0L
                    if (!isDir && size > limits.maxTotalBytes - totalBytes) {
                        truncationReason = "MAX_TOTAL_BYTES"
                        break
                    }

                    val relPath = if (parentRelPath.isEmpty()) name else "$parentRelPath/$name"
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val previous = previousSnapshot[relPath]
                    val entry = if (
                        previous != null && previous.documentId == docId &&
                        previous.isDirectory == isDir && previous.sizeBytes == size &&
                        previous.lastModifiedEpochMs == mtime
                    ) {
                        previous.copy(documentUri = docUri, displayName = name, mimeType = mime)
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
                        if (depth >= limits.maxDepth) { truncationReason = "MAX_DEPTH"; break }
                        walk(docId, relPath, depth + 1)
                    } else {
                        fileCount++
                        totalBytes += size
                    }
                }
            }
            if (truncationReason == null && timeLimitReached()) {
                truncationReason = "MAX_DURATION"
            }
        }

        walk(rootDocId, "", 0)
        SafScanResult(
            entries = results,
            totalFiles = fileCount,
            totalDirectories = dirCount,
            totalBytes = totalBytes,
            durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
            isTruncated = truncationReason != null,
            truncationReason = truncationReason
        )
    }

    /** Resolves a validated relative path inside [treeUri] to its SAF document [Uri]. */
    suspend fun resolveDocumentUri(treeUri: Uri, rawRelativePath: String?): Uri? =
        withContext(Dispatchers.IO) {
            val coroutineContext = currentCoroutineContext()
            val guarded = PathGuard.normalizeRelativePath(rawRelativePath)
            if (guarded !is PathGuardResult.Valid) return@withContext null
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            if (guarded.segments.isEmpty()) {
                return@withContext DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            }

            var currentDocId = rootDocId
            for (segment in guarded.segments) {
                coroutineContext.ensureActive()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
                var nextDocId: String? = null
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME
                    ),
                    null, null, null
                )?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    while (c.moveToNext()) {
                        coroutineContext.ensureActive()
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

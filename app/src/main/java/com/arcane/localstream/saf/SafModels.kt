package com.arcane.localstream.saf

import android.net.Uri

data class IndexedEntry(
    val documentId: String,
    val parentDocumentId: String,
    val relativePath: String,
    val displayName: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val documentUri: Uri
)

data class SafScanResult(
    val entries: List<IndexedEntry>,
    val totalFiles: Int,
    val totalDirectories: Int,
    val totalBytes: Long,
    val durationMs: Long,
    val isTruncated: Boolean = false,
    val truncationReason: String? = null
)

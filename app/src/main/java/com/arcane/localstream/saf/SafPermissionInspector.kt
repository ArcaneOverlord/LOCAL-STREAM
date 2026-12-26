package com.arcane.localstream.saf

import android.content.ContentResolver

/**
 * Read-only snapshot of Android's persisted SAF URI grants.
 *
 * This deliberately reports persisted grants only. It does not prove that a provider
 * will successfully open a document, and it does not inspect transient URI grants.
 */
data class PersistedSafGrant(
    val uri: String,
    val canRead: Boolean,
    val canWrite: Boolean
)

object SafPermissionInspector {
    fun snapshot(contentResolver: ContentResolver): List<PersistedSafGrant> =
        contentResolver.persistedUriPermissions
            .map { permission ->
                PersistedSafGrant(
                    uri = permission.uri.toString(),
                    canRead = permission.isReadPermission,
                    canWrite = permission.isWritePermission
                )
            }
            .distinctBy { it.uri }
            .sortedBy { it.uri }
}

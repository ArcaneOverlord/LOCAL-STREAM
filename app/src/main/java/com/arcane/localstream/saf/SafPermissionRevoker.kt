package com.arcane.localstream.saf

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri

enum class SafPermissionReleaseResult {
    RELEASED,
    NO_PERSISTED_GRANT
}

/**
 * Releases only Local Stream's persisted grant for an exact SAF tree URI.
 * Verifies Android no longer reports a persisted grant after release.
 */
object SafPermissionRevoker {
    fun hasPersistedGrant(contentResolver: ContentResolver, treeUri: Uri): Boolean =
        contentResolver.persistedUriPermissions.any { it.uri == treeUri }

    fun release(contentResolver: ContentResolver, treeUri: Uri): SafPermissionReleaseResult {
        val permission = contentResolver.persistedUriPermissions
            .firstOrNull { it.uri == treeUri } ?: return SafPermissionReleaseResult.NO_PERSISTED_GRANT
        val flags =
            (if (permission.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
            (if (permission.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        if (flags == 0) return SafPermissionReleaseResult.NO_PERSISTED_GRANT

        contentResolver.releasePersistableUriPermission(treeUri, flags)

        check(!hasPersistedGrant(contentResolver, treeUri)) {
            "Android still reports a persisted SAF grant after release for the requested tree URI"
        }
        return SafPermissionReleaseResult.RELEASED
    }
}

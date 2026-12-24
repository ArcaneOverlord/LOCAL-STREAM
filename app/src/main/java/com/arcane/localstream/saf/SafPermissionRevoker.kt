package com.arcane.localstream.saf

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri

/**
 * Releases only Local Stream's persisted grant for an exact SAF tree URI.
 * Returns false when Android has no persisted grant for that URI.
 */
object SafPermissionRevoker {
    fun release(contentResolver: ContentResolver, treeUri: Uri): Boolean {
        val permission = contentResolver.persistedUriPermissions
            .firstOrNull { it.uri == treeUri } ?: return false
        val flags =
            (if (permission.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
            (if (permission.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        if (flags == 0) return false
        contentResolver.releasePersistableUriPermission(treeUri, flags)
        return true
    }
}

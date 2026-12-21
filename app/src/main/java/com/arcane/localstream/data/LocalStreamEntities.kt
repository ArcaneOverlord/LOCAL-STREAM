package com.arcane.localstream.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class Visibility {
    PUBLIC,
    PRIVATE,
    HIDDEN
}

enum class DownloadPolicy {
    ALL,
    SELECTED,
    STREAM_ONLY,
    NONE
}

enum class KeyPolicy {
    NO_KEY,
    MASTER_KEY,
    SCOPED_KEY
}

@Entity(tableName = "shares")
data class ShareEntity(
    @PrimaryKey val id: String,
    val alias: String,
    val treeUri: String,
    val hasPersistableWrite: Boolean = false,
    val isEnabled: Boolean = true,
    val defaultVisibility: Visibility = Visibility.PRIVATE,
    val defaultKeyPolicy: KeyPolicy = KeyPolicy.MASTER_KEY,
    val defaultDownloadPolicy: DownloadPolicy = DownloadPolicy.STREAM_ONLY,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "access_rules",
    foreignKeys = [
        ForeignKey(
            entity = ShareEntity::class,
            parentColumns = ["id"],
            childColumns = ["shareId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("shareId"), Index(value = ["shareId", "relativePath"], unique = true)]
)
data class AccessRuleEntity(
    @PrimaryKey val id: String,
    val shareId: String,
    val relativePath: String, // "" for root, "folder/sub", "folder/file.mp4"
    val visibility: Visibility = Visibility.PRIVATE,
    val allowRead: Boolean = true,
    val allowWrite: Boolean = false,
    val allowDelete: Boolean = false,
    val downloadPolicy: DownloadPolicy = DownloadPolicy.STREAM_ONLY,
    val keyPolicy: KeyPolicy = KeyPolicy.MASTER_KEY,
    val requiredKeyId: String? = null
)

@Entity(
    tableName = "api_keys",
    indices = [Index("keyHash", unique = true)]
)
data class ApiKeyEntity(
    @PrimaryKey val id: String,
    val label: String,
    val keyHash: String, // SHA-256 hex digest of salted token (never store raw token in DB)
    val saltHex: String,
    val scopeShareId: String? = null, // null = global/master-compatible
    val expiresAtEpochMs: Long? = null,
    val maxUses: Int? = null,
    val usesCount: Int = 0,
    val isActive: Boolean = true,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "audit_logs",
    indices = [Index("timestampEpochMs"), Index("shareId")]
)
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampEpochMs: Long,
    val shareId: String?,
    val clientIp: String,
    val method: String,
    val path: String,
    val statusCode: Int,
    val bytesSent: Long,
    val outcome: String // e.g., "ALLOW", "DENY_AUTH", "DENY_POLICY", "DENY_TRAVERSAL"
)

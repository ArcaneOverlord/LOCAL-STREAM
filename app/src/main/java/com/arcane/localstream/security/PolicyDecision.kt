package com.arcane.localstream.security

enum class RequestedAction {
    LIST_TREE,
    READ_META,
    STREAM_INLINE,
    DOWNLOAD_ATTACHMENT,
    UPLOAD_WRITE,
    DELETE_ITEM
}

sealed interface PolicyDecision {
    data class Allow(
        val effectiveRulePath: String,
        val matchedKeyId: String? = null,
        val allowAttachment: Boolean = false
    ) : PolicyDecision

    data class Deny(
        val httpStatus: Int,
        val code: String,
        val reason: String
    ) : PolicyDecision
}

data class AuthContext(
    val providedKey: String?,
    val masterKeyPlaintext: String?,
    val nowEpochMs: Long = System.currentTimeMillis()
)

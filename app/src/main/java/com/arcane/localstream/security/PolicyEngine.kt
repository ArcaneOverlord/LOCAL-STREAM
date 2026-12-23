package com.arcane.localstream.security

import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.data.ApiKeyEntity
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import com.arcane.localstream.saf.PathGuard
import com.arcane.localstream.saf.PathGuardResult

class PolicyEngine {

    fun evaluate(
        share: ShareEntity,
        rawRelativePath: String?,
        action: RequestedAction,
        rules: List<AccessRuleEntity>,
        activeKeys: List<ApiKeyEntity>,
        auth: AuthContext
    ): PolicyDecision {
        if (!share.isEnabled) {
            return PolicyDecision.Deny(404, "SHARE_DISABLED", "Share is disabled")
        }

        val guarded = PathGuard.normalizeRelativePath(rawRelativePath)
        if (guarded !is PathGuardResult.Valid) {
            return PolicyDecision.Deny(400, "DENY_TRAVERSAL", guarded.let {
                if (it is PathGuardResult.Rejected) it.reason else "Invalid path"
            })
        }

        val normalizedPath = guarded.normalizedPath
        val rule = resolveEffectiveRule(share, normalizedPath, rules)

        if (rule.visibility != Visibility.PUBLIC && rule.keyPolicy == KeyPolicy.NO_KEY) {
            return PolicyDecision.Deny(403, "INVALID_KEY_POLICY", "Private and hidden paths must require an access key")
        }

        if (rule.visibility == Visibility.HIDDEN &&
            action in setOf(RequestedAction.LIST_TREE, RequestedAction.READ_META)
        ) {
            return PolicyDecision.Deny(404, "NOT_FOUND", "Item not found")
        }

        // 1. Check action-specific gates
        when (action) {
            RequestedAction.UPLOAD_WRITE -> {
                if (!share.hasPersistableWrite || !rule.allowWrite) {
                    return PolicyDecision.Deny(403, "DENY_WRITE", "Write not permitted")
                }
            }
            RequestedAction.DELETE_ITEM -> {
                if (!share.hasPersistableWrite || !rule.allowDelete) {
                    return PolicyDecision.Deny(403, "DENY_DELETE", "Delete not permitted")
                }
            }
            RequestedAction.DOWNLOAD_ATTACHMENT -> {
                if (!rule.allowRead || rule.downloadPolicy == DownloadPolicy.NONE || rule.downloadPolicy == DownloadPolicy.STREAM_ONLY) {
                    return PolicyDecision.Deny(403, "DENY_DOWNLOAD", "Attachment download disabled by policy")
                }
            }
            RequestedAction.STREAM_INLINE, RequestedAction.READ_META, RequestedAction.LIST_TREE -> {
                if (!rule.allowRead) {
                    return PolicyDecision.Deny(403, "DENY_READ", "Read not permitted")
                }
            }
        }

        // 2. Visibility + Key Policy evaluation
        val requiresAuth = when (rule.visibility) {
            Visibility.PUBLIC -> action in setOf(
                RequestedAction.UPLOAD_WRITE,
                RequestedAction.DELETE_ITEM
            ) || rule.keyPolicy != KeyPolicy.NO_KEY || rule.requiredKeyId != null
            Visibility.PRIVATE -> true
            Visibility.HIDDEN -> true
        }

        if (!requiresAuth) {
            return PolicyDecision.Allow(
                effectiveRulePath = normalizedPath,
                matchedKeyId = null,
                allowAttachment = action == RequestedAction.DOWNLOAD_ATTACHMENT &&
                    rule.downloadPolicy in setOf(DownloadPolicy.ALL, DownloadPolicy.SELECTED)
            )
        }

        val provided = auth.providedKey?.trim()
        if (provided.isNullOrEmpty()) {
            return PolicyDecision.Deny(401, "DENY_AUTH", "Authentication required")
        }

        // Check Master Key if applicable
        if (rule.keyPolicy == KeyPolicy.MASTER_KEY && rule.requiredKeyId == null) {
            val master = auth.masterKeyPlaintext
            if (master != null && constantTimeTextEquals(master, provided)) {
                return PolicyDecision.Allow(
                    effectiveRulePath = normalizedPath,
                    matchedKeyId = "MASTER",
                    allowAttachment = action == RequestedAction.DOWNLOAD_ATTACHMENT &&
                        rule.downloadPolicy in setOf(DownloadPolicy.ALL, DownloadPolicy.SELECTED)
                )
            }
        }

        // Check Scoped / Active API Keys (also allow global master-compatible keys if requiredKeyId == null)
        val matchedKey = activeKeys.firstOrNull { key ->
            val notExpired = key.expiresAtEpochMs == null || key.expiresAtEpochMs > auth.nowEpochMs
            val underUseCap = key.maxUses == null || key.usesCount < key.maxUses
            val scopeMatches = key.scopeShareId == null || key.scopeShareId == share.id
            val rulePinMatches = rule.requiredKeyId == null || rule.requiredKeyId == key.id

            notExpired && underUseCap && scopeMatches && rulePinMatches &&
                KeyCrypto.verifyToken(provided, key.saltHex, key.keyHash)
        }

        if (matchedKey == null) {
            return PolicyDecision.Deny(403, "DENY_AUTH", "Invalid, expired, or out-of-scope key")
        }

        return PolicyDecision.Allow(
            effectiveRulePath = normalizedPath,
            matchedKeyId = matchedKey.id,
            allowAttachment = action == RequestedAction.DOWNLOAD_ATTACHMENT &&
                rule.downloadPolicy in setOf(DownloadPolicy.ALL, DownloadPolicy.SELECTED)
        )
    }

    /**
     * Precedence: Exact File/Folder Rule > Nearest Ancestor Folder Rule > Share Root Rule > Share Defaults.
     */
    fun resolveEffectiveRule(
        share: ShareEntity,
        normalizedPath: String,
        rules: List<AccessRuleEntity>
    ): AccessRuleEntity {
        val byPath = rules.associateBy { it.relativePath }

        // Exact match first
        byPath[normalizedPath]?.let { return it }

        // Nearest ancestor folders up to ""
        for (ancestor in PathGuard.ancestorPaths(normalizedPath)) {
            byPath[ancestor]?.let { return it }
        }

        // Fallback default rule built from ShareEntity
        return AccessRuleEntity(
            id = "default_${share.id}",
            shareId = share.id,
            relativePath = "",
            visibility = share.defaultVisibility,
            allowRead = true,
            allowWrite = false,
            allowDelete = false,
            downloadPolicy = share.defaultDownloadPolicy,
            keyPolicy = share.defaultKeyPolicy,
            requiredKeyId = null
        )
    }

    private fun constantTimeTextEquals(expected: String, candidate: String): Boolean {
        val a = expected.toByteArray(Charsets.UTF_8)
        val b = candidate.toByteArray(Charsets.UTF_8)
        return java.security.MessageDigest.isEqual(a, b)
    }
}

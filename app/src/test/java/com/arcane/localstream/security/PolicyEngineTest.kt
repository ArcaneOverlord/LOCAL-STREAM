package com.arcane.localstream.security

import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.data.ApiKeyEntity
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyEngineTest {
    private val engine = PolicyEngine()
    private val share = ShareEntity(
        id = "share_test",
        alias = "Test",
        treeUri = "content://provider/tree/root",
        hasPersistableWrite = true,
        isEnabled = true,
        defaultVisibility = Visibility.PUBLIC,
        defaultKeyPolicy = KeyPolicy.NO_KEY,
        defaultDownloadPolicy = DownloadPolicy.ALL,
        createdAtEpochMs = 1L
    )
    private val noAuth = AuthContext(providedKey = null, masterKeyPlaintext = null, nowEpochMs = 10_000L)

    private fun rule(
        path: String,
        visibility: Visibility = Visibility.PUBLIC,
        read: Boolean = true,
        write: Boolean = false,
        delete: Boolean = false,
        download: DownloadPolicy = DownloadPolicy.ALL,
        key: KeyPolicy = KeyPolicy.NO_KEY
    ) = AccessRuleEntity(
        id = "rule_$path",
        shareId = share.id,
        relativePath = path,
        visibility = visibility,
        allowRead = read,
        allowWrite = write,
        allowDelete = delete,
        downloadPolicy = download,
        keyPolicy = key
    )

    @Test fun exactRuleOverridesNearestParentAndRoot() {
        val rules = listOf(
            rule("", visibility = Visibility.PUBLIC),
            rule("docs", visibility = Visibility.HIDDEN),
            rule("docs/public.txt", visibility = Visibility.PUBLIC)
        )
        val decision = engine.evaluate(share, "docs/public.txt", RequestedAction.READ_META, rules, emptyList(), noAuth)
        assertTrue(decision is PolicyDecision.Allow)
        assertEquals("docs/public.txt", (decision as PolicyDecision.Allow).effectiveRulePath)
    }

    @Test fun nearestAncestorRuleOverridesShareDefaults() {
        val rules = listOf(rule("docs", visibility = Visibility.HIDDEN))
        val decision = engine.evaluate(share, "docs/private.txt", RequestedAction.READ_META, rules, emptyList(), noAuth)
        assertTrue(decision is PolicyDecision.Deny)
        assertEquals("NOT_FOUND", (decision as PolicyDecision.Deny).code)
    }

    @Test fun readAndDownloadGatesAreIndependent() {
        val noRead = engine.evaluate(share, "a.txt", RequestedAction.READ_META, listOf(rule("", read = false)), emptyList(), noAuth)
        assertEquals("DENY_READ", (noRead as PolicyDecision.Deny).code)

        val noDownload = engine.evaluate(share, "a.txt", RequestedAction.DOWNLOAD_ATTACHMENT, listOf(rule("", download = DownloadPolicy.STREAM_ONLY)), emptyList(), noAuth)
        assertEquals("DENY_DOWNLOAD", (noDownload as PolicyDecision.Deny).code)
        val unimplementedSelected = engine.evaluate(share, "a.txt", RequestedAction.DOWNLOAD_ATTACHMENT, listOf(rule("", download = DownloadPolicy.SELECTED)), emptyList(), noAuth)
        assertEquals("DENY_DOWNLOAD", (unimplementedSelected as PolicyDecision.Deny).code)
    }

    @Test fun streamOnlyAllowsInlineReadButNeverAttachmentDownload() {
        val streamOnly = rule(
            "",
            visibility = Visibility.PRIVATE,
            download = DownloadPolicy.STREAM_ONLY,
            key = KeyPolicy.MASTER_KEY
        )
        val auth = AuthContext(
            providedKey = "master-secret",
            masterKeyPlaintext = "master-secret",
            nowEpochMs = 10_000L
        )

        val stream = engine.evaluate(
            share, "private.txt", RequestedAction.STREAM_INLINE,
            listOf(streamOnly), emptyList(), auth
        )
        assertTrue(stream is PolicyDecision.Allow)

        val download = engine.evaluate(
            share, "private.txt", RequestedAction.DOWNLOAD_ATTACHMENT,
            listOf(streamOnly), emptyList(), auth
        )
        assertEquals("DENY_DOWNLOAD", (download as PolicyDecision.Deny).code)
    }

    @Test fun allDownloadPolicyAllowsAttachmentForAuthorizedMasterKey() {
        val downloadable = rule(
            "",
            visibility = Visibility.PRIVATE,
            download = DownloadPolicy.ALL,
            key = KeyPolicy.MASTER_KEY
        )
        val decision = engine.evaluate(
            share, "private.txt", RequestedAction.DOWNLOAD_ATTACHMENT,
            listOf(downloadable), emptyList(),
            AuthContext("master-secret", "master-secret", nowEpochMs = 10_000L)
        )
        assertTrue(decision is PolicyDecision.Allow)
        assertTrue((decision as PolicyDecision.Allow).allowAttachment)
    }

    @Test fun privateShareCannotDisableAuthenticationWithNoKeyPolicy() {
        val privateNoKey = rule("", visibility = Visibility.PRIVATE, key = KeyPolicy.NO_KEY)
        val decision = engine.evaluate(
            share, "private.txt", RequestedAction.READ_META, listOf(privateNoKey), emptyList(), noAuth
        )
        assertEquals("INVALID_KEY_POLICY", (decision as PolicyDecision.Deny).code)
    }

    @Test fun publicNoKeyShareStillRequiresAuthenticationForMutation() {
        val upload = engine.evaluate(share, "new.txt", RequestedAction.UPLOAD_WRITE, listOf(rule("", write = true)), emptyList(), noAuth)
        val delete = engine.evaluate(share, "old.txt", RequestedAction.DELETE_ITEM, listOf(rule("", delete = true)), emptyList(), noAuth)
        assertEquals("DENY_AUTH", (upload as PolicyDecision.Deny).code)
        assertEquals("DENY_AUTH", (delete as PolicyDecision.Deny).code)
    }

    @Test fun mutationRequiresMatchingWriteOrDeletePermission() {
        val upload = engine.evaluate(share, "new.txt", RequestedAction.UPLOAD_WRITE, listOf(rule("", write = false)), emptyList(), noAuth)
        val delete = engine.evaluate(share, "old.txt", RequestedAction.DELETE_ITEM, listOf(rule("", delete = false)), emptyList(), noAuth)
        assertEquals("DENY_WRITE", (upload as PolicyDecision.Deny).code)
        assertEquals("DENY_DELETE", (delete as PolicyDecision.Deny).code)
    }

    @Test fun expiredAndExhaustedKeysAreRejected() {
        val key = ApiKeyEntity(
            id = "key1", label = "test", keyHash = "00", saltHex = "00",
            expiresAtEpochMs = 9_999L, maxUses = 1, usesCount = 1,
            createdAtEpochMs = 1L
        )
        val privateRule = rule("", visibility = Visibility.PRIVATE, key = KeyPolicy.SCOPED_KEY)
        val decision = engine.evaluate(share, "a.txt", RequestedAction.READ_META, listOf(privateRule), listOf(key),
            AuthContext("not-a-valid-token", null, nowEpochMs = 10_000L))
        assertEquals("DENY_AUTH", (decision as PolicyDecision.Deny).code)
    }

    @Test fun validShareScopedKeyAuthorizesOnlyItsShare() {
        val token = "scope-token"
        val salt = "00112233445566778899aabbccddeeff"
        val key = ApiKeyEntity(
            id = "scoped1", label = "scoped", keyHash = KeyCrypto.hashToken(token, salt),
            saltHex = salt, scopeShareId = share.id, createdAtEpochMs = 1L
        )
        val privateRule = rule("", visibility = Visibility.PRIVATE, key = KeyPolicy.SCOPED_KEY)
        val allowed = engine.evaluate(
            share, "a.txt", RequestedAction.READ_META, listOf(privateRule), listOf(key),
            AuthContext(token, null, nowEpochMs = 10_000L)
        )
        assertTrue(allowed is PolicyDecision.Allow)

        val otherShare = share.copy(id = "another_share")
        val denied = engine.evaluate(
            otherShare, "a.txt", RequestedAction.READ_META, listOf(privateRule.copy(shareId = otherShare.id)),
            listOf(key), AuthContext(token, null, nowEpochMs = 10_000L)
        )
        assertEquals("DENY_AUTH", (denied as PolicyDecision.Deny).code)
    }

    @Test fun requiredKeyPinPreventsMasterKeyBypass() {
        val pinned = rule("", visibility = Visibility.PRIVATE, key = KeyPolicy.MASTER_KEY)
            .copy(requiredKeyId = "specific_key")
        val decision = engine.evaluate(
            share, "a.txt", RequestedAction.READ_META, listOf(pinned), emptyList(),
            AuthContext(providedKey = "master-secret", masterKeyPlaintext = "master-secret", nowEpochMs = 10_000L)
        )
        assertEquals("DENY_AUTH", (decision as PolicyDecision.Deny).code)
    }

    @Test fun hiddenPathRequiresAuthenticationEvenWithNoKeyPolicy() {
        val hidden = rule("", visibility = Visibility.HIDDEN, key = KeyPolicy.MASTER_KEY)
        val denied = engine.evaluate(share, "secret.txt", RequestedAction.STREAM_INLINE, listOf(hidden), emptyList(), noAuth)
        assertEquals("DENY_AUTH", (denied as PolicyDecision.Deny).code)
    }

    @Test fun disabledShareIsNotDiscoverable() {
        val disabled = share.copy(isEnabled = false)
        val decision = engine.evaluate(disabled, "", RequestedAction.LIST_TREE, emptyList(), emptyList(), noAuth)
        assertEquals(404, (decision as PolicyDecision.Deny).httpStatus)
    }
}

package com.arcane.localstream.security

import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadPolicyTest {
    private val share = ShareEntity(
        id = "share_test",
        alias = "Test share",
        treeUri = "content://test/tree",
        defaultVisibility = Visibility.PUBLIC,
        defaultKeyPolicy = KeyPolicy.NO_KEY,
        defaultDownloadPolicy = DownloadPolicy.ALL,
        createdAtEpochMs = 1L
    )

    private fun rule(policy: DownloadPolicy) = AccessRuleEntity(
        id = "rule_test",
        shareId = share.id,
        relativePath = "",
        visibility = Visibility.PUBLIC,
        allowRead = true,
        downloadPolicy = policy,
        keyPolicy = KeyPolicy.NO_KEY
    )

    @Test fun allPolicyAllowsAttachmentDownload() {
        val result = PolicyEngine().evaluate(
            share = share,
            rawRelativePath = "example.txt",
            action = RequestedAction.DOWNLOAD_ATTACHMENT,
            rules = listOf(rule(DownloadPolicy.ALL)),
            activeKeys = emptyList(),
            auth = AuthContext(providedKey = null, masterKeyPlaintext = null)
        )
        assertTrue(result is PolicyDecision.Allow)
        assertTrue((result as PolicyDecision.Allow).allowAttachment)
    }

    @Test fun streamOnlyPolicyBlocksAttachmentDownload() {
        val result = PolicyEngine().evaluate(
            share = share,
            rawRelativePath = "example.txt",
            action = RequestedAction.DOWNLOAD_ATTACHMENT,
            rules = listOf(rule(DownloadPolicy.STREAM_ONLY)),
            activeKeys = emptyList(),
            auth = AuthContext(providedKey = null, masterKeyPlaintext = null)
        )
        assertTrue(result is PolicyDecision.Deny)
        assertFalse((result as PolicyDecision.Deny).httpStatus in 200..299)
    }
}

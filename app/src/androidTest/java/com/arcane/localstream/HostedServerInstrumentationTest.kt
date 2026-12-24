package com.arcane.localstream

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arcane.localstream.data.LocalStreamStore
import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.ApiKeyEntity
import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.saf.SafPermissionRevoker
import android.net.Uri
import com.arcane.localstream.server.LocalStreamServer
import com.arcane.localstream.security.KeyCrypto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL

@RunWith(AndroidJUnit4::class)
class HostedServerInstrumentationTest {
    private fun request(port: Int, path: String): Pair<Int, String> {
        val connection = URL("http://localhost:$port$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 3_000
        connection.readTimeout = 3_000
        connection.requestMethod = "GET"
        return try {
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            status to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun rawRequest(port: Int, method: String, path: String, headers: Map<String, String> = emptyMap()): String {
        return Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5_000
            val request = buildString {
                append("$method $path HTTP/1.1\\r\\n")
                append("Host: 127.0.0.1:$port\\r\\n")
                append("Connection: close\\r\\n")
                headers.forEach { (name, value) -> append("$name: $value\\r\\n") }
                append("\\r\\n")
            }
            socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()
            socket.getInputStream().bufferedReader().use { it.readText() }
        }
    }

    private fun responseHeader(port: Int, path: String, name: String): String? {
        val connection = URL("http://localhost:$port$path").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 3_000
            connection.responseCode
            connection.getHeaderField(name)
        } finally {
            connection.disconnect()
        }
    }


    @Test
    fun hostedPageServesBrowserAndDownloadControls() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val server = LocalStreamServer(context, LocalStreamStore.getInstance(context))
        val port = freePort()
        try {
            server.start(host = "127.0.0.1", port = port)
            var result: Pair<Int, String>? = null
            for (attempt in 0 until 20) {
                try {
                    result = request(port, "/")
                    break
                } catch (_: Exception) {
                    Thread.sleep(100)
                }
            }
            assertEquals(200, result?.first)
            assertTrue(result!!.second.contains("Load Tree"))
            assertTrue(result!!.second.contains("/app.js"))
            val script = request(port, "/app.js")
            assertEquals(200, script.first)
            assertTrue(script.second.contains("Download"))
            assertTrue(script.second.contains("Authorization"))
            assertTrue(script.second.contains("clearShareListing"))
            assertTrue(script.second.contains("This share has been revoked or no longer exists"))
            assertFalse(script.second.contains("innerHTML"))
            assertTrue(responseHeader(port, "/", "Content-Security-Policy")?.contains("script-src") == true)
            assertEquals("nosniff", responseHeader(port, "/", "X-Content-Type-Options"))
            assertEquals("no-referrer", responseHeader(port, "/", "Referrer-Policy"))
            val css = request(port, "/app.css")
            assertEquals(200, css.first)
        } finally {
            server.stop()
        }
    }

    @Test
    fun keyUsageQuotaFieldsPersistAndIncrement() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalStreamStore.getInstance(context)
        val keyId = "instrumentation_key_${System.currentTimeMillis()}"
        try {
            store.upsertKey(
                ApiKeyEntity(
                    id = keyId,
                    label = "Quota instrumentation",
                    keyHash = "00",
                    saltHex = "00",
                    maxUses = 3,
                    usesCount = 1,
                    isActive = true,
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
            assertTrue(store.consumeKeyUse(keyId))
            assertTrue(store.consumeKeyUse(keyId))
            assertFalse(store.consumeKeyUse(keyId))
            val saved = store.getActiveKeys().first { it.id == keyId }
            assertEquals(3, saved.maxUses)
            assertEquals(3, saved.usesCount)
            val raw = context.getSharedPreferences("local_stream_store_v1", 0).getString("keys_json", "") ?: ""
            assertTrue(raw.contains("\"maxUses\":3"))
            assertTrue(raw.contains("\"usesCount\":3"))
        } finally {
            store.revokeKey(keyId)
        }
    }

    @Test
    fun hostedTreeRejectsMissingCredentialsWithoutLeakingShareData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shareId = "instrumentation_${System.currentTimeMillis()}"
        val store = LocalStreamStore.getInstance(context)
        val createdAt = System.currentTimeMillis()
        store.upsertShare(
            ShareEntity(
                id = shareId,
                alias = "Instrumentation private share",
                treeUri = "content://com.example.provider/tree/root",
                defaultVisibility = Visibility.PRIVATE,
                defaultKeyPolicy = KeyPolicy.MASTER_KEY,
                defaultDownloadPolicy = DownloadPolicy.ALL,
                createdAtEpochMs = createdAt
            )
        )
        val server = LocalStreamServer(context, store)
        val port = freePort()
        try {
            server.start(host = "127.0.0.1", port = port)
            var result: Pair<Int, String>? = null
            for (attempt in 0 until 20) {
                try {
                    result = request(port, "/api/v1/tree?shareId=$shareId")
                    break
                } catch (_: Exception) {
                    Thread.sleep(100)
                }
            }
            assertEquals(401, result?.first)
            assertTrue(result!!.second.contains("DENY_AUTH"))
            val queryCredential = request(port, "/api/v1/tree?shareId=$shareId&key=not-a-valid-key")
            assertEquals(401, queryCredential.first)
        } finally {
            server.stop()
            store.deleteShare(shareId)
        }
    }
    @Test
    fun revokingTreeRegistrationRemovesAllAliasesRulesAndScopedKeysButPreservesOtherShares() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalStreamStore.getInstance(context)
        val treeUri = "content://instrumentation.provider/tree/revoke_${System.currentTimeMillis()}"
        val firstId = "revoke_first_${System.currentTimeMillis()}"
        val duplicateId = "revoke_duplicate_${System.currentTimeMillis()}"
        val unrelatedId = "revoke_unrelated_${System.currentTimeMillis()}"
        val scopedKeyIds = listOf("revoke_key_a_${System.currentTimeMillis()}", "revoke_key_b_${System.currentTimeMillis()}")
        val globalKeyId = "revoke_global_${System.currentTimeMillis()}"

        fun share(id: String, uri: String) = ShareEntity(
            id = id,
            alias = id,
            treeUri = uri,
            defaultVisibility = Visibility.PRIVATE,
            defaultKeyPolicy = KeyPolicy.MASTER_KEY,
            defaultDownloadPolicy = DownloadPolicy.STREAM_ONLY,
            createdAtEpochMs = System.currentTimeMillis()
        )

        try {
            store.upsertShare(share(firstId, treeUri))
            store.upsertShare(share(duplicateId, treeUri))
            store.upsertShare(share(unrelatedId, "${treeUri}/other"))
            store.upsertRule(AccessRuleEntity(id = "rule_$firstId", shareId = firstId, relativePath = ""))
            store.upsertRule(AccessRuleEntity(id = "rule_$duplicateId", shareId = duplicateId, relativePath = ""))
            store.upsertRule(AccessRuleEntity(id = "rule_$unrelatedId", shareId = unrelatedId, relativePath = ""))

            scopedKeyIds.forEachIndexed { index, id ->
                store.upsertKey(
                    ApiKeyEntity(
                        id = id,
                        label = "Scoped $index",
                        keyHash = "00",
                        saltHex = "00",
                        scopeShareId = if (index == 0) firstId else duplicateId,
                        createdAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
            store.upsertKey(
                ApiKeyEntity(
                    id = globalKeyId,
                    label = "Global key",
                    keyHash = "00",
                    saltHex = "00",
                    scopeShareId = null,
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )

            assertEquals(2, store.deleteSharesForTreeUri(treeUri))
            assertEquals(null, store.getShare(firstId))
            assertEquals(null, store.getShare(duplicateId))
            assertTrue(store.getShare(unrelatedId) != null)
            assertTrue(store.getRulesForShare(firstId).isEmpty())
            assertTrue(store.getRulesForShare(duplicateId).isEmpty())
            assertEquals(1, store.getRulesForShare(unrelatedId).size)

            val remainingKeys = store.getActiveKeys().map { it.id }.toSet()
            assertTrue(scopedKeyIds.none { it in remainingKeys })
            assertTrue(globalKeyId in remainingKeys)

            assertEquals(0, store.deleteSharesForTreeUri(treeUri))
            assertTrue(store.getShare(unrelatedId) != null)
        } finally {
            store.deleteSharesForTreeUri(treeUri)
            store.deleteShare(unrelatedId)
            scopedKeyIds.forEach { store.revokeKey(it) }
            store.revokeKey(globalKeyId)
        }
    }

    @Test
    fun permissionRevokerIsSafeWhenNoPersistedGrantExists() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = Uri.parse("content://instrumentation.provider/tree/no_grant_${System.currentTimeMillis()}")
        assertFalse(SafPermissionRevoker.hasPersistedGrant(context.contentResolver, uri))
        assertEquals(
            com.arcane.localstream.saf.SafPermissionReleaseResult.NO_PERSISTED_GRANT,
            SafPermissionRevoker.release(context.contentResolver, uri)
        )
        assertFalse(SafPermissionRevoker.hasPersistedGrant(context.contentResolver, uri))
    }


    @Test
    fun disabledShareIsNotFoundForTreeAndBundleWithoutLeakingAlias() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shareId = "instrumentation_disabled_${System.currentTimeMillis()}"
        val secretAlias = "Disabled private folder alias"
        val store = LocalStreamStore.getInstance(context)
        store.upsertShare(
            ShareEntity(
                id = shareId,
                alias = secretAlias,
                treeUri = "content://com.example.provider/tree/disabled",
                isEnabled = false,
                defaultVisibility = Visibility.PUBLIC,
                defaultKeyPolicy = KeyPolicy.NO_KEY,
                defaultDownloadPolicy = DownloadPolicy.ALL,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        val server = LocalStreamServer(context, store)
        val port = freePort()
        try {
            server.start(host = "127.0.0.1", port = port)
            var tree: Pair<Int, String>? = null
            var bundle: Pair<Int, String>? = null
            for (attempt in 0 until 20) {
                try {
                    tree = request(port, "/api/v1/tree?shareId=$shareId")
                    bundle = request(port, "/bundle/$shareId")
                    break
                } catch (_: Exception) {
                    Thread.sleep(100)
                }
            }
            assertEquals(404, tree?.first)
            assertEquals(404, bundle?.first)
            assertFalse(tree!!.second.contains(secretAlias))
            assertFalse(bundle!!.second.contains(secretAlias))
        } finally {
            server.stop()
            store.deleteShare(shareId)
        }
    }

    @Test
    fun bundleRejectsMissingCredentialsBeforeReadingShareContents() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shareId = "instrumentation_bundle_private_${System.currentTimeMillis()}"
        val secretAlias = "Private bundle alias"
        val store = LocalStreamStore.getInstance(context)
        store.upsertShare(
            ShareEntity(
                id = shareId,
                alias = secretAlias,
                treeUri = "content://com.example.provider/tree/private_bundle",
                defaultVisibility = Visibility.PRIVATE,
                defaultKeyPolicy = KeyPolicy.MASTER_KEY,
                defaultDownloadPolicy = DownloadPolicy.ALL,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        val server = LocalStreamServer(context, store)
        val port = freePort()
        try {
            server.start(host = "127.0.0.1", port = port)
            var result: Pair<Int, String>? = null
            for (attempt in 0 until 20) {
                try {
                    result = request(port, "/bundle/$shareId")
                    break
                } catch (_: Exception) {
                    Thread.sleep(100)
                }
            }
            assertEquals(401, result?.first)
            assertTrue(result!!.second.contains("DENY_AUTH"))
            assertFalse(result!!.second.contains(secretAlias))
        } finally {
            server.stop()
            store.deleteShare(shareId)
        }
    }

    @Test
    fun pathRuleUpsertReplacesSameSharePathInsteadOfCreatingDuplicates() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalStreamStore.getInstance(context)
        val shareId = "instrumentation_rules_${System.currentTimeMillis()}"
        store.upsertShare(
            ShareEntity(
                id = shareId,
                alias = "Rule persistence test",
                treeUri = "content://com.example.provider/tree/rules",
                defaultVisibility = Visibility.PRIVATE,
                defaultKeyPolicy = KeyPolicy.MASTER_KEY,
                defaultDownloadPolicy = DownloadPolicy.STREAM_ONLY,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        try {
            store.upsertRule(
                AccessRuleEntity(
                    id = "rule_old_${shareId}",
                    shareId = shareId,
                    relativePath = "Documents/Private",
                    visibility = Visibility.HIDDEN
                )
            )
            store.upsertRule(
                AccessRuleEntity(
                    id = "rule_new_${shareId}",
                    shareId = shareId,
                    relativePath = "Documents/Private",
                    visibility = Visibility.PRIVATE,
                    allowRead = false
                )
            )
            val rules = store.getRulesForShare(shareId)
            val matching = rules.filter { it.relativePath == "Documents/Private" }
            assertEquals(1, matching.size)
            assertEquals("rule_new_${shareId}", matching.single().id)
            assertFalse(matching.single().allowRead)
        } finally {
            store.deleteShare(shareId)
        }
    }

    @Test
    fun uploadRejectsDeclaredBodyAboveHardLimitBeforeOpeningSaf() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalStreamStore.getInstance(context)
        val shareId = "instrumentation_upload_limit_${System.currentTimeMillis()}"
        val masterKey = KeyCrypto.getOrCreateMasterKey(context)
        assertTrue("Master key must be available for this route test", !masterKey.isNullOrBlank())
        store.upsertShare(
            ShareEntity(
                id = shareId,
                alias = "Upload limit test",
                treeUri = "content://com.example.provider/tree/upload_limit",
                hasPersistableWrite = true,
                defaultVisibility = Visibility.PRIVATE,
                defaultKeyPolicy = KeyPolicy.MASTER_KEY,
                defaultDownloadPolicy = DownloadPolicy.ALL,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        store.upsertRule(
            AccessRuleEntity(
                id = "rule_upload_limit_${shareId}",
                shareId = shareId,
                relativePath = "",
                visibility = Visibility.PRIVATE,
                allowRead = true,
                allowWrite = true,
                allowDelete = false,
                downloadPolicy = DownloadPolicy.ALL,
                keyPolicy = KeyPolicy.MASTER_KEY
            )
        )
        val server = LocalStreamServer(context, store)
        val port = freePort()
        try {
            server.start(host = "127.0.0.1", port = port)
            var response = ""
            for (attempt in 0 until 20) {
                try {
                    response = rawRequest(
                        port,
                        "POST",
                        "/upload/$shareId/oversized.bin",
                        mapOf(
                            "Authorization" to "Bearer $masterKey",
                            "Content-Type" to "application/octet-stream",
                            "Content-Length" to (100L * 1024L * 1024L + 1L).toString()
                        )
                    )
                    break
                } catch (_: Exception) {
                    Thread.sleep(100)
                }
            }
            assertTrue("Expected HTTP 413 for declared oversized upload, got: $response", response.startsWith("HTTP/1.1 413"))
            assertTrue(response.contains("UPLOAD_TOO_LARGE"))
        } finally {
            server.stop()
            store.deleteShare(shareId)
        }
    }

    @Test
    fun uploadAndDeleteRoutesEnforceTheirOwnPolicyGates() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalStreamStore.getInstance(context)
        val shareId = "instrumentation_mutation_policy_${System.currentTimeMillis()}"
        val masterKey = KeyCrypto.getOrCreateMasterKey(context)
        assertTrue("Master key must be available for this route test", !masterKey.isNullOrBlank())
        store.upsertShare(
            ShareEntity(
                id = shareId,
                alias = "Mutation policy test",
                treeUri = "content://com.example.provider/tree/mutation_policy",
                hasPersistableWrite = true,
                defaultVisibility = Visibility.PRIVATE,
                defaultKeyPolicy = KeyPolicy.MASTER_KEY,
                defaultDownloadPolicy = DownloadPolicy.ALL,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        store.upsertRule(
            AccessRuleEntity(
                id = "rule_mutation_policy_${shareId}",
                shareId = shareId,
                relativePath = "",
                visibility = Visibility.PRIVATE,
                allowRead = true,
                allowWrite = false,
                allowDelete = false,
                downloadPolicy = DownloadPolicy.ALL,
                keyPolicy = KeyPolicy.MASTER_KEY
            )
        )
        val server = LocalStreamServer(context, store)
        val port = freePort()
        try {
            server.start(host = "127.0.0.1", port = port)
            var uploadResponse = ""
            var deleteResponse = ""
            for (attempt in 0 until 20) {
                try {
                    uploadResponse = rawRequest(
                        port,
                        "POST",
                        "/upload/$shareId/new.txt",
                        mapOf("Authorization" to "Bearer $masterKey", "Content-Length" to "0")
                    )
                    deleteResponse = rawRequest(
                        port,
                        "DELETE",
                        "/api/v1/item/$shareId/old.txt",
                        mapOf("Authorization" to "Bearer $masterKey")
                    )
                    break
                } catch (_: Exception) {
                    Thread.sleep(100)
                }
            }
            assertTrue("Upload should be denied by UPLOAD_WRITE policy: $uploadResponse", uploadResponse.startsWith("HTTP/1.1 403"))
            assertTrue("Delete should be denied by DELETE_ITEM policy: $deleteResponse", deleteResponse.startsWith("HTTP/1.1 403"))
            assertTrue(uploadResponse.contains("DENY_WRITE"))
            assertTrue(deleteResponse.contains("DENY_DELETE"))
        } finally {
            server.stop()
            store.deleteShare(shareId)
        }
    }
}

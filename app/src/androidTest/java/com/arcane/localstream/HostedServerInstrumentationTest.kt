package com.arcane.localstream

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arcane.localstream.data.LocalStreamStore
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.ApiKeyEntity
import com.arcane.localstream.server.LocalStreamServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.ServerSocket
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
            assertFalse(script.second.contains("innerHTML"))
            assertTrue(responseHeader(port, "/", "Content-Security-Policy")?.contains("script-src") == true)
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
}

package com.arcane.localstream.server

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.arcane.localstream.data.AuditLogEntity
import com.arcane.localstream.data.LocalStreamDao
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import com.arcane.localstream.saf.IndexedEntry
import com.arcane.localstream.saf.PathGuard
import com.arcane.localstream.saf.PathGuardResult
import com.arcane.localstream.saf.SafIndexer
import com.arcane.localstream.saf.SafStreamSource
import com.arcane.localstream.security.AuthContext
import com.arcane.localstream.security.KeyCrypto
import com.arcane.localstream.security.PolicyDecision
import com.arcane.localstream.security.PolicyEngine
import com.arcane.localstream.security.RequestedAction
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class TreeItemDto(
    val relativePath: String,
    val name: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long
)

@Serializable
data class TreeResponseDto(
    val shareId: String,
    val alias: String,
    val items: List<TreeItemDto>
)

@Serializable
data class MetaResponseDto(
    val shareId: String,
    val relativePath: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long
)

@Serializable
data class ErrorResponseDto(
    val code: String,
    val message: String
)

class LocalStreamServer(
    private val context: Context,
    private val dao: LocalStreamDao,
    private val safIndexer: SafIndexer = SafIndexer(context),
    private val streamSource: SafStreamSource = SafStreamSource(context),
    private val policyEngine: PolicyEngine = PolicyEngine()
) {
    private var engine: EmbeddedServer<*, *>? = null
    private val logScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val activeStreams = AtomicInteger(0)
    val totalBytesServed = AtomicLong(0L)

    fun start(host: String = "0.0.0.0", port: Int = 8080) {
        if (engine != null) return

        val masterKey = KeyCrypto.getOrCreateMasterKey(context)

        engine = embeddedServer(CIO, host = host, port = port) {
            install(PartialContent)
            install(AutoHeadResponse)
            install(CORS) {
                anyHost()
                allowHeader(HttpHeaders.Authorization)
                allowHeader("X-API-Key")
                allowHeader(HttpHeaders.Range)
                exposeHeader(HttpHeaders.ContentRange)
                exposeHeader(HttpHeaders.AcceptRanges)
                allowMethod(HttpMethod.Get)
                allowMethod(HttpMethod.Head)
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; prettyPrint = false })
            }
            install(StatusPages) {
                exception<Throwable> { call, cause ->
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ErrorResponseDto("INTERNAL_ERROR", cause.message ?: "Unexpected server error")
                    )
                }
            }

            routing {
                get("/") {
                    call.respondText(
                        contentType = ContentType.Text.Html,
                        text = buildMinimalWebUiHtml()
                    )
                }

                get("/api/v1/tree") {
                    val shareId = call.request.queryParameters["shareId"]
                        ?: return@get call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponseDto("MISSING_SHARE_ID", "Query parameter shareId is required")
                        )

                    val (share, decision) = evaluateRequest(call, shareId, "", RequestedAction.LIST_TREE, masterKey)
                        ?: return@get
                    if (decision is PolicyDecision.Deny) {
                        recordAudit(call, shareId, decision.httpStatus, 0L, decision.code)
                        return@get call.respond(
                            HttpStatusCode.fromValue(decision.httpStatus),
                            ErrorResponseDto(decision.code, decision.reason)
                        )
                    }

                    val scan = safIndexer.scanTree(Uri.parse(share.treeUri))
                    val rules = dao.getRulesForShare(share.id)
                    val activeKeys = dao.getActiveKeys()
                    val auth = AuthContext(extractApiKey(call), masterKey)

                    val visibleItems = scan.entries.filter { entry ->
                        val effectiveRule = policyEngine.resolveEffectiveRule(share, entry.relativePath, rules)
                        if (effectiveRule.visibility == Visibility.HIDDEN) {
                            false
                        } else {
                            policyEngine.evaluate(
                                share = share,
                                rawRelativePath = entry.relativePath,
                                action = RequestedAction.READ_META,
                                rules = rules,
                                activeKeys = activeKeys,
                                auth = auth
                            ) is PolicyDecision.Allow
                        }
                    }.map {
                        TreeItemDto(
                            relativePath = it.relativePath,
                            name = it.displayName,
                            mimeType = it.mimeType,
                            isDirectory = it.isDirectory,
                            sizeBytes = it.sizeBytes,
                            lastModifiedEpochMs = it.lastModifiedEpochMs
                        )
                    }

                    recordAudit(call, shareId, 200, 0L, "ALLOW")
                    call.respond(TreeResponseDto(share.id, share.alias, visibleItems))
                }

                get("/api/v1/meta") {
                    val shareId = call.request.queryParameters["shareId"]
                        ?: return@get call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponseDto("MISSING_SHARE_ID", "Query parameter shareId is required")
                        )
                    val rawPath = call.request.queryParameters["path"] ?: ""

                    val (share, decision) = evaluateRequest(call, shareId, rawPath, RequestedAction.READ_META, masterKey)
                        ?: return@get
                    if (decision is PolicyDecision.Deny) {
                        recordAudit(call, shareId, decision.httpStatus, 0L, decision.code)
                        return@get call.respond(
                            HttpStatusCode.fromValue(decision.httpStatus),
                            ErrorResponseDto(decision.code, decision.reason)
                        )
                    }

                    val entry = findEntryByPath(share, rawPath)
                        ?: return@get call.respond(
                            HttpStatusCode.NotFound,
                            ErrorResponseDto("NOT_FOUND", "File not found")
                        )

                    recordAudit(call, shareId, 200, 0L, "ALLOW")
                    call.respond(
                        MetaResponseDto(
                            shareId = share.id,
                            relativePath = entry.relativePath,
                            name = entry.displayName,
                            mimeType = entry.mimeType,
                            sizeBytes = entry.sizeBytes,
                            lastModifiedEpochMs = entry.lastModifiedEpochMs
                        )
                    )
                }

                get("/stream/{shareId}/{path...}") {
                    handleFileTransfer(
                        call = call,
                        asAttachment = false,
                        action = RequestedAction.STREAM_INLINE,
                        masterKey = masterKey
                    )
                }

                get("/download/{shareId}/{path...}") {
                    handleFileTransfer(
                        call = call,
                        asAttachment = true,
                        action = RequestedAction.DOWNLOAD_ATTACHMENT,
                        masterKey = masterKey
                    )
                }

                get("/bundle/{shareId}") {
                    val shareId = call.parameters["shareId"]
                        ?: return@get call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponseDto("MISSING_SHARE_ID", "Missing shareId")
                        )

                    val (share, decision) = evaluateRequest(call, shareId, "", RequestedAction.LIST_TREE, masterKey)
                        ?: return@get
                    if (decision is PolicyDecision.Deny) {
                        recordAudit(call, shareId, decision.httpStatus, 0L, decision.code)
                        return@get call.respond(
                            HttpStatusCode.fromValue(decision.httpStatus),
                            ErrorResponseDto(decision.code, decision.reason)
                        )
                    }

                    val scan = safIndexer.scanTree(Uri.parse(share.treeUri))
                    val rules = dao.getRulesForShare(share.id)
                    val sb = StringBuilder()
                    sb.appendLine("# Share: ${share.alias} (${share.id})")
                    sb.appendLine("Files: ${scan.totalFiles} | Dirs: ${scan.totalDirectories} | Bytes: ${scan.totalBytes}")
                    sb.appendLine()
                    for (entry in scan.entries) {
                        val rule = policyEngine.resolveEffectiveRule(share, entry.relativePath, rules)
                        if (rule.visibility == Visibility.HIDDEN) continue
                        val tag = if (entry.isDirectory) "[DIR]" else "[FILE ${entry.sizeBytes}B]"
                        sb.appendLine("- $tag `${entry.relativePath}` (${entry.mimeType})")
                    }

                    val payload = sb.toString()
                    recordAudit(call, shareId, 200, payload.toByteArray().size.toLong(), "ALLOW")
                    call.respondText(payload, ContentType.Text.Plain)
                }
            }
        }.start(wait = false)
    }

    fun stop() {
        engine?.stop(gracePeriodMillis = 500, timeoutMillis = 1500)
        engine = null
    }

    private suspend fun handleFileTransfer(
        call: ApplicationCall,
        asAttachment: Boolean,
        action: RequestedAction,
        masterKey: String?
    ) {
        val shareId = call.parameters["shareId"]
            ?: return call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponseDto("MISSING_SHARE_ID", "Missing shareId")
            )
        val rawPath = call.parameters.getAll("path")?.joinToString("/") ?: ""

        val (share, decision) = evaluateRequest(call, shareId, rawPath, action, masterKey)
            ?: return
        if (decision is PolicyDecision.Deny) {
            recordAudit(call, shareId, decision.httpStatus, 0L, decision.code)
            return call.respond(
                HttpStatusCode.fromValue(decision.httpStatus),
                ErrorResponseDto(decision.code, decision.reason)
            )
        }

        val docUri = safIndexer.resolveDocumentUri(Uri.parse(share.treeUri), rawPath)
            ?: return call.respond(
                HttpStatusCode.NotFound,
                ErrorResponseDto("NOT_FOUND", "Item not found")
            )

        val meta = querySingleDocumentMeta(docUri)
            ?: return call.respond(
                HttpStatusCode.NotFound,
                ErrorResponseDto("NOT_FOUND", "Unable to read document metadata")
            )

        if (meta.isDirectory) {
            return call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponseDto("IS_DIRECTORY", "Cannot stream a directory")
            )
        }

        val disposition = if (asAttachment && (decision as PolicyDecision.Allow).allowAttachment) {
            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, meta.displayName)
        } else {
            ContentDisposition.Inline.withParameter(ContentDisposition.Parameters.FileName, meta.displayName)
        }
        call.response.header(HttpHeaders.ContentDisposition, disposition.toString())

        val contentType = try {
            ContentType.parse(meta.mimeType)
        } catch (_: Exception) {
            ContentType.Application.OctetStream
        }

        val content = object : OutgoingContent.WriteChannelContent() {
            override val contentType: ContentType = contentType
            override val contentLength: Long? = if (meta.sizeBytes >= 0L) meta.sizeBytes else null

            override suspend fun writeTo(channel: ByteWriteChannel) {
                activeStreams.incrementAndGet()
                var sent = 0L
                try {
                    withContext(Dispatchers.IO) {
                        val input: InputStream = streamSource.openReadStream(docUri)
                            ?: return@withContext
                        input.use { stream ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                channel.writeFully(buffer, 0, read)
                                sent += read
                            }
                        }
                    }
                } finally {
                    activeStreams.decrementAndGet()
                    totalBytesServed.addAndGet(sent)
                    recordAudit(call, shareId, 200, sent, "ALLOW")
                }
            }
        }

        call.respond(content)
    }

    private suspend fun evaluateRequest(
        call: ApplicationCall,
        shareId: String,
        rawPath: String,
        action: RequestedAction,
        masterKey: String?
    ): Pair<ShareEntity, PolicyDecision>? {
        val share = dao.getShare(shareId)
        if (share == null) {
            recordAudit(call, shareId, 404, 0L, "SHARE_NOT_FOUND")
            call.respond(
                HttpStatusCode.NotFound,
                ErrorResponseDto("SHARE_NOT_FOUND", "Share not found")
            )
            return null
        }

        val rules = dao.getRulesForShare(share.id)
        val activeKeys = dao.getActiveKeys()
        val auth = AuthContext(
            providedKey = extractApiKey(call),
            masterKeyPlaintext = masterKey
        )

        val decision = policyEngine.evaluate(
            share = share,
            rawRelativePath = rawPath,
            action = action,
            rules = rules,
            activeKeys = activeKeys,
            auth = auth
        )
        return share to decision
    }

    private suspend fun findEntryByPath(share: ShareEntity, rawPath: String): IndexedEntry? {
        val guarded = PathGuard.normalizeRelativePath(rawPath)
        if (guarded !is PathGuardResult.Valid) return null
        val scan = safIndexer.scanTree(Uri.parse(share.treeUri))
        return scan.entries.firstOrNull { it.relativePath == guarded.normalizedPath }
    }

    private data class SingleDocMeta(
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val isDirectory: Boolean
    )

    private fun querySingleDocumentMeta(docUri: Uri): SingleDocMeta? {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        return context.contentResolver.query(docUri, projection, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val name = c.getString(0) ?: "file"
            val mime = c.getString(1) ?: "application/octet-stream"
            val size = if (!c.isNull(2)) c.getLong(2) else -1L
            SingleDocMeta(name, mime, size, mime == DocumentsContract.Document.MIME_TYPE_DIR)
        }
    }

    private fun extractApiKey(call: ApplicationCall): String? {
        call.request.headers["X-API-Key"]?.takeIf { it.isNotBlank() }?.let { return it }
        call.request.headers[HttpHeaders.Authorization]?.let { authHeader ->
            if (authHeader.startsWith("Bearer ", ignoreCase = true)) {
                val token = authHeader.substring(7).trim()
                if (token.isNotEmpty()) return token
            }
        }
        return call.request.queryParameters["key"]?.takeIf { it.isNotBlank() }
    }

    private fun recordAudit(
        call: ApplicationCall,
        shareId: String?,
        statusCode: Int,
        bytesSent: Long,
        outcome: String
    ) {
        val safePath = call.request.local.uri.substringBefore('?') // strip ?key= so secrets are never logged
        val clientIp = call.request.local.remoteAddress
        val method = call.request.local.method.value
        logScope.launch {
            dao.insertLog(
                AuditLogEntity(
                    timestampEpochMs = System.currentTimeMillis(),
                    shareId = shareId,
                    clientIp = clientIp,
                    method = method,
                    path = safePath,
                    statusCode = statusCode,
                    bytesSent = bytesSent,
                    outcome = outcome
                )
            )
        }
    }

    private fun buildMinimalWebUiHtml(): String = """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>Local Stream</title>
          <style>
            body{margin:0;padding:24px;background:#000;color:#e6e6e6;font-family:system-ui,-apple-system,sans-serif;}
            .card{max-width:680px;margin:auto;background:#0d0d0d;border:1px solid #222;border-radius:14px;padding:20px;}
            h1{margin:0 0 8px;font-size:20px;letter-spacing:0.3px;}
            p{margin:0 0 12px;color:#9aa0a6;font-size:14px;}
            code{background:#161616;padding:2px 6px;border-radius:6px;color:#8ab4f8;}
          </style>
        </head>
        <body>
          <div class="card">
            <h1>Local Stream</h1>
            <p>Server is running. Use the API endpoints with your share ID and key (if required):</p>
            <p><code>/api/v1/tree?shareId=ID</code></p>
            <p><code>/stream/{shareId}/{path}</code></p>
            <p><code>/download/{shareId}/{path}</code></p>
            <p><code>/bundle/{shareId}</code></p>
          </div>
        </body>
        </html>
    """.trimIndent()
}

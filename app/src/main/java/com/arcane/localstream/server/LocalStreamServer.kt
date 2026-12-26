package com.arcane.localstream.server

import android.content.Context
import android.net.Uri
import android.util.Log
import android.provider.DocumentsContract
import com.arcane.localstream.data.AuditLogEntity
import com.arcane.localstream.data.LocalStreamStore
import com.arcane.localstream.data.ShareEntity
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
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receiveStream
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class TreeItemDto(
    val relativePath: String,
    val name: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val canDownload: Boolean = false
)

@Serializable
data class TreeResponseDto(
    val shareId: String,
    val alias: String,
    val items: List<TreeItemDto>,
    val totalItems: Int,
    val nextOffset: Int?,
    val scanTruncated: Boolean,
    val truncationReason: String?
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
data class StatusDto(
    val code: String,
    val message: String,
    val path: String? = null
)

@Serializable
data class ErrorResponseDto(
    val code: String,
    val message: String
)

class LocalStreamServer(
    private val context: Context,
    private val store: LocalStreamStore,
    private val safIndexer: SafIndexer = SafIndexer(context),
    private val streamSource: SafStreamSource = SafStreamSource(context),
    private val policyEngine: PolicyEngine = PolicyEngine()
) {
    private var engine: EmbeddedServer<*, *>? = null
    private val logScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingAuditJobs = ConcurrentHashMap.newKeySet<Job>()

    val activeStreams = AtomicInteger(0)
    val totalBytesServed = AtomicLong(0L)

    private class UploadTooLargeException : Exception()
    private val rateLimiter = BoundedRateLimiter()
    private val activeUploads = AtomicInteger(0)
    private val maxConcurrentUploads = 2
    private val maxUploadBytes = 100L * 1024L * 1024L

    fun start(host: String = "0.0.0.0", port: Int = 8080) {
        if (engine != null) return

        val masterKey = KeyCrypto.getOrCreateMasterKey(context)

        engine = embeddedServer(CIO, host = host, port = port) {
            install(PartialContent)
            install(AutoHeadResponse)
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; prettyPrint = false })
            }
            install(StatusPages) {
                exception<SecurityException> { call, _ ->
                    if (!call.response.isCommitted) {
                        call.respond(
                            HttpStatusCode.Gone,
                            ErrorResponseDto("SAF_ACCESS_REVOKED", "The folder permission is no longer available")
                        )
                    }
                }
                exception<Throwable> { call, cause ->
                    Log.e("LOCAL_STREAM_SERVER", "Unhandled request failure: ${call.request.local.method.value} ${call.request.local.uri.substringBefore('?')}", cause)
                    if (!call.response.isCommitted) {
                        call.respond(
                            HttpStatusCode.InternalServerError,
                            ErrorResponseDto("INTERNAL_ERROR", "Unexpected server error")
                        )
                    }
                }
            }

            routing {
                get("/") {
                    call.response.header("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; media-src 'self' blob:; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")
                    call.response.header("X-Content-Type-Options", "nosniff")
                    call.response.header("Referrer-Policy", "no-referrer")
                    call.respondText(
                        contentType = ContentType.Text.Html,
                        text = buildHostedWebUiHtml()
                    )
                }

                get("/app.js") {
                    call.respondText(contentType = ContentType.Application.JavaScript, text = buildHostedWebUiScript())
                }

                get("/app.css") {
                    call.respondText(contentType = ContentType.Text.CSS, text = buildHostedWebUiCss())
                }

                get("/api/v1/tree") {
                    if (!checkRateLimit(call)) return@get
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

                    val offset = call.request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                    val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 200
                    val scan = safIndexer.scanTree(Uri.parse(share.treeUri))
                    val rules = store.getRulesForShare(share.id)
                    val activeKeys = store.getActiveKeys()
                    val auth = AuthContext(extractApiKey(call), masterKey)

                    val visibleItems = scan.entries.filter { entry ->
                        runCatching {
                            policyEngine.evaluate(
                                share = share,
                                rawRelativePath = entry.relativePath,
                                action = RequestedAction.READ_META,
                                rules = rules,
                                activeKeys = activeKeys,
                                auth = auth
                            ) is PolicyDecision.Allow
                        }.getOrDefault(false)
                    }
                    val pageItems = visibleItems.drop(offset).take(limit).map {
                        TreeItemDto(
                            relativePath = it.relativePath,
                            name = it.displayName,
                            mimeType = it.mimeType,
                            isDirectory = it.isDirectory,
                            sizeBytes = it.sizeBytes,
                            lastModifiedEpochMs = it.lastModifiedEpochMs,
                            canDownload = policyEngine.evaluate(
                                share = share,
                                rawRelativePath = it.relativePath,
                                action = RequestedAction.DOWNLOAD_ATTACHMENT,
                                rules = rules,
                                activeKeys = activeKeys,
                                auth = auth
                            ) is PolicyDecision.Allow
                        )
                    }
                    val nextOffset = (offset + pageItems.size).takeIf { it < visibleItems.size }
                    recordAudit(call, shareId, 200, 0L, if (scan.isTruncated) "ALLOW_SCAN_TRUNCATED" else "ALLOW")
                    call.respond(
                        TreeResponseDto(
                            shareId = share.id,
                            alias = share.alias,
                            items = pageItems,
                            totalItems = visibleItems.size,
                            nextOffset = nextOffset,
                            scanTruncated = scan.isTruncated,
                            truncationReason = scan.truncationReason
                        )
                    )
                }

                get("/api/v1/meta") {
                    if (!checkRateLimit(call)) return@get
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
                    if (!checkRateLimit(call)) return@get
                    handleFileTransfer(
                        call = call,
                        asAttachment = false,
                        action = RequestedAction.STREAM_INLINE,
                        masterKey = masterKey
                    )
                }

                get("/download/{shareId}/{path...}") {
                    if (!checkRateLimit(call)) return@get
                    handleFileTransfer(
                        call = call,
                        asAttachment = true,
                        action = RequestedAction.DOWNLOAD_ATTACHMENT,
                        masterKey = masterKey
                    )
                }

                get("/bundle/{shareId}") {
                    if (!checkRateLimit(call)) return@get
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
                    val rules = store.getRulesForShare(share.id)
                    val activeKeys = store.getActiveKeys()
                    val auth = AuthContext(extractApiKey(call), masterKey)
                    val visibleEntries = scan.entries.filter { entry ->
                        runCatching {
                            policyEngine.evaluate(
                                share = share,
                                rawRelativePath = entry.relativePath,
                                action = RequestedAction.READ_META,
                                rules = rules,
                                activeKeys = activeKeys,
                                auth = auth
                            ) is PolicyDecision.Allow
                        }.getOrDefault(false)
                    }
                    val visibleFiles = visibleEntries.filterNot { it.isDirectory }
                    val visibleDirs = visibleEntries.count { it.isDirectory }
                    val visibleBytes = visibleFiles.sumOf { it.sizeBytes }
                    val sb = StringBuilder()
                    sb.appendLine("# Share: ${share.alias} (${share.id})")
                    sb.appendLine("Files: ${visibleFiles.size} | Dirs: $visibleDirs | Bytes: $visibleBytes")
                    if (scan.isTruncated) sb.appendLine("Scan truncated: ${scan.truncationReason ?: "safety limit"}")
                    sb.appendLine()
                    for (entry in visibleEntries) {
                        val tag = if (entry.isDirectory) "[DIR]" else "[FILE ${entry.sizeBytes}B]"
                        sb.appendLine("- $tag `${entry.relativePath}` (${entry.mimeType})")
                    }

                    val payload = sb.toString()
                    recordAudit(call, shareId, 200, payload.toByteArray().size.toLong(), "ALLOW")
                    call.respondText(payload, ContentType.Text.Plain)
                }

                post("/upload/{shareId}/{path...}") {
                    if (!checkRateLimit(call)) return@post
                    val shareId = call.parameters["shareId"]
                        ?: return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponseDto("MISSING_SHARE_ID", "Missing shareId")
                        )
                    val rawPath = call.parameters.getAll("path")?.joinToString("/") ?: ""
                    val guarded = PathGuard.normalizeRelativePath(rawPath)
                    if (guarded !is PathGuardResult.Valid || guarded.normalizedPath.isBlank()) {
                        recordAudit(call, shareId, 400, 0L, "INVALID_PATH")
                        return@post call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponseDto("INVALID_PATH", "Invalid upload path")
                        )
                    }

                    val (share, decision) = evaluateRequest(
                        call,
                        shareId,
                        guarded.normalizedPath,
                        RequestedAction.UPLOAD_WRITE,
                        masterKey
                    ) ?: return@post

                    if (decision is PolicyDecision.Deny) {
                        recordAudit(call, shareId, decision.httpStatus, 0L, decision.code)
                        return@post call.respond(
                            HttpStatusCode.fromValue(decision.httpStatus),
                            ErrorResponseDto(decision.code, decision.reason)
                        )
                    }
                    val declaredLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                    if (declaredLength != null && declaredLength > maxUploadBytes) {
                        recordAudit(call, shareId, 413, 0L, "UPLOAD_TOO_LARGE")
                        return@post call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponseDto("UPLOAD_TOO_LARGE", "Maximum upload size is 100 MiB"))
                    }
                    if (activeUploads.incrementAndGet() > maxConcurrentUploads) {
                        activeUploads.decrementAndGet()
                        return@post call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponseDto("UPLOAD_BUSY", "Too many uploads are active"))
                    }

                    var targetUri: Uri? = null
                    var written = 0L
                    try {
                        val fileName = guarded.normalizedPath.substringAfterLast('/')
                        val parentRel = guarded.normalizedPath.substringBeforeLast('/', "")
                        val parentUri = if (parentRel.isBlank()) {
                            DocumentsContract.buildDocumentUriUsingTree(
                                Uri.parse(share.treeUri),
                                DocumentsContract.getTreeDocumentId(Uri.parse(share.treeUri))
                            )
                        } else {
                            safIndexer.resolveDocumentUri(Uri.parse(share.treeUri), parentRel)
                        } ?: return@post call.respond(
                            HttpStatusCode.NotFound,
                            ErrorResponseDto("PARENT_NOT_FOUND", "Target parent directory not found")
                        )

                        val mime = call.request.headers[HttpHeaders.ContentType] ?: "application/octet-stream"
                        targetUri = withContext(Dispatchers.IO) {
                            DocumentsContract.createDocument(context.contentResolver, parentUri, mime, fileName)
                        } ?: return@post call.respond(
                            HttpStatusCode.InternalServerError,
                            ErrorResponseDto("CREATE_FAILED", "Failed to create document via SAF")
                        )

                        withTimeout(120_000L) {
                            withContext(Dispatchers.IO) {
                                val output = context.contentResolver.openOutputStream(targetUri!!, "wt")
                                    ?: throw IllegalStateException("SAF provider did not open an output stream")
                                output.use { out ->
                                    call.receiveStream().use { input ->
                                        val buffer = ByteArray(64 * 1024)
                                        while (true) {
                                            val count = input.read(buffer)
                                            if (count < 0) break
                                            if (count == 0) continue
                                            if (written > maxUploadBytes - count) {
                                                throw UploadTooLargeException()
                                            }
                                            out.write(buffer, 0, count)
                                            written += count
                                        }
                                        out.flush()
                                    }
                                }
                            }
                        }
                        recordAudit(call, shareId, 201, written, "UPLOAD_OK")
                        call.respond(HttpStatusCode.Created, StatusDto("UPLOADED", "Uploaded $written bytes", guarded.normalizedPath))
                    } catch (_: TimeoutCancellationException) {
                        targetUri?.let { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) } }
                        recordAudit(call, shareId, 408, written, "UPLOAD_TIMEOUT")
                        call.respond(HttpStatusCode.RequestTimeout, ErrorResponseDto("UPLOAD_TIMEOUT", "Upload timed out; incomplete file was removed when possible"))
                    } catch (cancelled: CancellationException) {
                        targetUri?.let { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) } }
                        throw cancelled
                    } catch (_: UploadTooLargeException) {
                        targetUri?.let { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) } }
                        recordAudit(call, shareId, 413, written, "UPLOAD_TOO_LARGE")
                        call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponseDto("UPLOAD_TOO_LARGE", "Maximum upload size is 100 MiB"))
                    } catch (error: Exception) {
                        targetUri?.let { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) } }
                        Log.e("LOCAL_STREAM_SERVER", "Upload failed for share=$shareId", error)
                        recordAudit(call, shareId, 500, written, "UPLOAD_FAILED")
                        if (!call.response.isCommitted) {
                            call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto("UPLOAD_FAILED", "Upload failed; incomplete file was removed when possible"))
                        }
                    } finally {
                        activeUploads.decrementAndGet()
                    }
                }

                delete("/api/v1/item/{shareId}/{path...}") {
                    if (!checkRateLimit(call)) return@delete
                    val shareId = call.parameters["shareId"]
                        ?: return@delete call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponseDto("MISSING_SHARE_ID", "Missing shareId")
                        )
                    val rawPath = call.parameters.getAll("path")?.joinToString("/") ?: ""
                    val guarded = PathGuard.normalizeRelativePath(rawPath)
                    if (guarded !is PathGuardResult.Valid || guarded.normalizedPath.isBlank()) {
                        recordAudit(call, shareId, 400, 0L, "INVALID_PATH")
                        return@delete call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponseDto("INVALID_PATH", "Invalid item path")
                        )
                    }

                    val (share, decision) = evaluateRequest(
                        call,
                        shareId,
                        guarded.normalizedPath,
                        RequestedAction.DELETE_ITEM,
                        masterKey
                    ) ?: return@delete

                    if (decision is PolicyDecision.Deny) {
                        recordAudit(call, shareId, decision.httpStatus, 0L, decision.code)
                        return@delete call.respond(
                            HttpStatusCode.fromValue(decision.httpStatus),
                            ErrorResponseDto(decision.code, decision.reason)
                        )
                    }

                    val docUri = safIndexer.resolveDocumentUri(Uri.parse(share.treeUri), guarded.normalizedPath)
                        ?: return@delete call.respond(
                            HttpStatusCode.NotFound,
                            ErrorResponseDto("NOT_FOUND", "Item not found")
                        )

                    val deleted = withContext(Dispatchers.IO) {
                        DocumentsContract.deleteDocument(context.contentResolver, docUri)
                    }
                    if (!deleted) {
                        recordAudit(call, shareId, 500, 0L, "DELETE_FAILED")
                        return@delete call.respond(
                            HttpStatusCode.InternalServerError,
                            ErrorResponseDto("DELETE_FAILED", "SAF deleteDocument returned false")
                        )
                    }

                    recordAudit(call, shareId, 200, 0L, "DELETE_OK")
                    call.respond(StatusDto("DELETED", "Removed item", guarded.normalizedPath))
                }
            }
        }.start(wait = false)
    }

    fun stop() {
        engine?.stop(gracePeriodMillis = 500, timeoutMillis = 1500)
        engine = null
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(2_000L) {
                pendingAuditJobs.toList().joinAll()
            }
        }
        logScope.cancel()
    }

    private suspend fun checkRateLimit(call: ApplicationCall): Boolean {
        val ip = call.request.local.remoteAddress
        return when (rateLimiter.check(ip, System.currentTimeMillis())) {
            BoundedRateLimiter.Decision.ALLOWED -> true
            BoundedRateLimiter.Decision.RATE_LIMITED -> {
                recordAudit(call, null, 429, 0L, "RATE_LIMITED")
                call.respond(
                    HttpStatusCode.TooManyRequests,
                    ErrorResponseDto("RATE_LIMITED", "Too many requests from this IP")
                )
                false
            }
            BoundedRateLimiter.Decision.CAPACITY -> {
                recordAudit(call, null, 503, 0L, "RATE_LIMIT_CAPACITY")
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    ErrorResponseDto("RATE_LIMIT_CAPACITY", "Server request capacity is temporarily full")
                )
                false
            }
        }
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
        val share = store.getShare(shareId)
        if (share == null) {
            recordAudit(call, shareId, 404, 0L, "SHARE_NOT_FOUND")
            call.respond(
                HttpStatusCode.NotFound,
                ErrorResponseDto("SHARE_NOT_FOUND", "Share not found")
            )
            return null
        }

        val rules = store.getRulesForShare(share.id)
        val activeKeys = store.getActiveKeys()
        val providedKey = extractApiKey(call)
        val auth = AuthContext(
            providedKey = providedKey,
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
        if (decision is PolicyDecision.Allow && decision.matchedKeyId != null && decision.matchedKeyId != "MASTER") {
            val now = System.currentTimeMillis()
            val matchedId = decision.matchedKeyId
            if (activeKeys.none { it.id == matchedId } || !store.consumeKeyUse(matchedId, now)) {
                return share to PolicyDecision.Deny(403, "KEY_USE_LIMIT", "Key is expired, revoked, or has reached its use limit")
            }
        }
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
        return null
    }

    private fun recordAudit(
        call: ApplicationCall,
        shareId: String?,
        statusCode: Int,
        bytesSent: Long,
        outcome: String
    ) {
        val safePath = call.request.local.uri.substringBefore('?')
        val clientIp = call.request.local.remoteAddress
        val method = call.request.local.method.value
        val job = logScope.launch {
            store.insertLog(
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
        pendingAuditJobs.add(job)
        job.invokeOnCompletion { pendingAuditJobs.remove(job) }
    }

    private fun buildHostedWebUiScript(): String = """
            document.getElementById('host-ip').textContent = location.host;
            document.getElementById('load-tree').addEventListener('click', loadTree);
            document.getElementById('open-bundle').addEventListener('click', exportInventory);
            document.getElementById('load-more').addEventListener('click', loadMore);
            document.getElementById('filter').addEventListener('input', renderRows);
            let currentItems = [];
            let currentShare = '';
            let nextOffset = null;
            let listingGeneration = 0;
            const pageSize = 200;
            function clearShareListing(message){
              listingGeneration++;
              currentItems = [];
              nextOffset = null;
              document.getElementById('rows').replaceChildren();
              document.getElementById('load-more').hidden = true;
              document.getElementById('scan-warning').textContent = '';
              document.getElementById('status').textContent = message;
            }
            function requestHeaders(){
              const key = document.getElementById('api-key').value.trim();
              return key ? { 'Authorization': 'Bearer ' + key } : {};
            }
            function fileUrl(action, relativePath){
              const encodedPath = relativePath.split('/').map(encodeURIComponent).join('/');
              return '/' + action + '/' + encodeURIComponent(currentShare) + '/' + encodedPath;
            }
            async function openFile(action, relativePath, saveAs){
              const status = document.getElementById('status');
              const requestedShare = currentShare;
              const requestGeneration = listingGeneration;
              status.textContent = saveAs ? 'Preparing download...' : 'Opening stream...';
              const streamWindow = saveAs ? null : window.open('about:blank', '_blank');
              if(!saveAs && !streamWindow){
                status.textContent = 'Allow pop-ups for this local page to open the stream.';
                return;
              }
              if(streamWindow) streamWindow.opener = null;
              try {
                const response = await fetch(fileUrl(action, relativePath), { headers: requestHeaders() });
                if(requestGeneration !== listingGeneration || currentShare !== requestedShare){ if(streamWindow) streamWindow.close(); return; }
                if(!response.ok){
                  if(streamWindow) streamWindow.close();
                  if((response.status === 404 || response.status === 410) && currentShare === requestedShare){
                    clearShareListing('This share has been revoked or no longer exists. Its cached file list has been cleared.');
                  } else {
                    status.textContent = showHttpError(response.status);
                  }
                  return;
                }
                const blob = await response.blob();
                if(requestGeneration !== listingGeneration || currentShare !== requestedShare){ if(streamWindow) streamWindow.close(); return; }
                const objectUrl = URL.createObjectURL(blob);
                if(saveAs){
                  const link = document.createElement('a');
                  link.href = objectUrl;
                  link.download = relativePath.split('/').pop() || 'download';
                  document.body.appendChild(link);
                  link.click();
                  link.remove();
                  setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000);
                } else {
                  streamWindow.location.href = objectUrl;
                  streamWindow.addEventListener('pagehide', () => URL.revokeObjectURL(objectUrl), { once: true });
                }
                status.textContent = saveAs ? 'Download ready.' : 'Stream opened.';
              } catch(_error) {
                if(streamWindow) streamWindow.close();
                status.textContent = 'Transfer failed. Check the server connection and try again.';
              }
            }
            function showHttpError(status){
              if(status === 401 || status === 403) return 'Access denied. Check the Share ID and access key; shares are private by default.';
              if(status === 404 || status === 410) return 'Share not found or revoked. Reload the share from the app if it is still available.';
              return 'Request failed (HTTP ' + status + '). Check the server and try again.';
            }
            async function loadTree(){
              currentShare = document.getElementById('share-id').value.trim();
              clearShareListing('Loading share...');
              if(!currentShare){ document.getElementById('status').textContent = 'Enter a Share ID.'; return; }
              await loadPage(true);
            }
            async function loadMore(){ if(nextOffset !== null) await loadPage(false); }
            async function loadPage(reset){
              const status = document.getElementById('status');
              const requestedShare = currentShare;
              const requestGeneration = listingGeneration;
              status.textContent = reset ? 'Loading share...' : 'Loading more...';
              const offset = reset ? 0 : nextOffset;
              try {
                const res = await fetch('/api/v1/tree?shareId=' + encodeURIComponent(currentShare) +
                  '&offset=' + offset + '&limit=' + pageSize, { headers: requestHeaders() });
                if(requestGeneration !== listingGeneration || requestedShare !== currentShare) return;
                if(!res.ok){
                  let detail = '';
                  try {
                    const errorBody = await res.json();
                    if(errorBody && typeof errorBody.message === 'string') detail = errorBody.message;
                    else if(errorBody && typeof errorBody.code === 'string') detail = errorBody.code;
                  } catch(_error) {}
                  if(res.status === 404 || res.status === 410){
                    clearShareListing('This share has been revoked or no longer exists. Its cached file list has been cleared.');
                  } else {
                    currentItems = [];
                    nextOffset = null;
                    renderRows();
                    document.getElementById('load-more').hidden = true;
                    status.textContent = showHttpError(res.status) + (detail ? ' · ' + detail : '');
                  }
                  return;
                }
                const data = await res.json();
                if(requestGeneration !== listingGeneration || requestedShare !== currentShare) return;
                currentItems = reset ? (data.items || []) : currentItems.concat(data.items || []);
                nextOffset = data.nextOffset === undefined ? null : data.nextOffset;
                status.textContent = data.alias + ' · ' + currentItems.length + ' of ' + data.totalItems;
                document.getElementById('load-more').hidden = nextOffset === null;
                if(data.scanTruncated){
                  document.getElementById('scan-warning').textContent =
                    'Partial listing: scan reached ' + (data.truncationReason || 'a safety limit') +
                    '. Reduce the folder size or split it into smaller shares.';
                }
                renderRows();
              } catch(_error) {
                status.textContent = 'Could not reach Local Stream. Check that the server is running and try again.';
              }
            }
            function renderRows(){
              const filter = document.getElementById('filter').value.toLowerCase();
              const tbody = document.getElementById('rows');
              tbody.replaceChildren();
              for(const item of currentItems){
                if(filter && !item.relativePath.toLowerCase().includes(filter)) continue;
                const row = document.createElement('tr');
                const name = document.createElement('td');
                name.textContent = item.relativePath;
                const type = document.createElement('td');
                type.className = 'mono';
                type.textContent = item.isDirectory ? 'DIR' : item.mimeType;
                const size = document.createElement('td');
                size.className = 'mono';
                size.textContent = String(item.sizeBytes);
                const actions = document.createElement('td');
                if(!item.isDirectory){
                  const stream = document.createElement('button');
                  stream.type = 'button';
                  stream.textContent = 'Stream';
                  stream.addEventListener('click', () => openFile('stream', item.relativePath, false));
                  actions.append(stream);
                  if(item.canDownload === true){
                    const download = document.createElement('button');
                    download.type = 'button';
                    download.textContent = 'Download';
                    download.addEventListener('click', () => openFile('download', item.relativePath, true));
                    actions.append(download);
                  }
                }
                row.append(name, type, size, actions);
                tbody.appendChild(row);
              }
            }
            async function exportInventory(){
              const shareId = document.getElementById('share-id').value.trim();
              if(!shareId){ document.getElementById('status').textContent = 'Enter a Share ID.'; return; }
              const status = document.getElementById('status');
              status.textContent = 'Preparing file inventory...';
              try {
                const response = await fetch('/bundle/' + encodeURIComponent(shareId), { headers: requestHeaders() });
                if(!response.ok){ status.textContent = showHttpError(response.status); return; }
                const blob = await response.blob();
                const objectUrl = URL.createObjectURL(blob);
                const link = document.createElement('a');
                link.href = objectUrl;
                link.download = 'local-stream-' + shareId + '-inventory.txt';
                document.body.appendChild(link);
                link.click();
                link.remove();
                setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000);
                status.textContent = 'File inventory download ready.';
              } catch(_error) {
                status.textContent = 'Inventory request failed. Check the server connection and try again.';
              }
            }
    """.trimIndent()

    private fun buildHostedWebUiCss(): String = """
            :root{--bg:#111317;--low:#1A1C20;--lowest:#0C0E12;--line:#424936;--fg:#E2E2E8;--muted:#C2CAB0;--lime:#CCFF80;--sky:#7BD0FF;--warn:#FFB4AB;}
            *{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font-family:system-ui,-apple-system,sans-serif;}
            header{display:flex;flex-wrap:wrap;gap:12px;align-items:center;justify-content:space-between;padding:14px 20px;background:var(--lowest);border-bottom:1px solid var(--line);}
            .brand{display:flex;gap:10px;align-items:center;font-weight:600;font-size:18px;}
            .ip{font-family:ui-monospace,monospace;font-size:12px;color:var(--sky);background:var(--low);border:1px solid var(--line);padding:4px 8px;border-radius:6px;}
            main{max-width:1120px;margin:20px auto;padding:0 16px;display:grid;gap:16px;}
            .bar{display:flex;flex-wrap:wrap;gap:10px;align-items:center;justify-content:space-between;}
            input,button{font:inherit;border-radius:8px;border:1px solid var(--line);}
            input{background:var(--lowest);color:var(--fg);padding:8px 12px;min-width:220px;}
            button{background:var(--low);color:var(--fg);padding:8px 12px;cursor:pointer;}
            button.primary{background:var(--lime);color:#213600;border-color:var(--lime);font-weight:600;}
            .panel{background:var(--low);border:1px solid var(--line);border-radius:12px;overflow:hidden;}
            table{width:100%;border-collapse:collapse;}
            th,td{padding:10px 14px;border-bottom:1px solid rgba(66,73,54,.5);text-align:left;font-size:14px;overflow-wrap:anywhere;}
            th{font-size:12px;color:var(--muted);background:var(--lowest);}
            .mono{font-family:ui-monospace,monospace;font-size:12px;color:var(--muted);}
            .help{color:var(--muted);font-size:13px;line-height:1.5;background:var(--low);border:1px solid var(--line);border-radius:10px;padding:12px;}
            .warning{color:var(--warn);font-size:12px;line-height:1.5}
            a{color:var(--sky);text-decoration:none;margin-right:10px;}
            #load-more[hidden]{display:none}
    """.trimIndent()

    private fun buildHostedWebUiHtml(): String = """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>Local Stream</title>
          <link rel="stylesheet" href="/app.css" />

        </head>
        <body>
          <header>
            <div class="brand">Local Stream <span class="ip" id="host-ip"></span></div>
            <div class="bar">
              <input id="share-id" aria-label="Share ID" placeholder="Share ID (share_...)" />
              <input id="api-key" aria-label="Access key" type="password" autocomplete="off" placeholder="Access key" />
              <button id="load-tree" class="primary" type="button">Load Tree</button>
              <button id="open-bundle" type="button">Export inventory</button>
            </div>
          </header>
          <main>
            <section class="help">
              <strong>How to open a share</strong><br />
              In the Android app, open <strong>Shares</strong>, add a folder, then copy its Share ID into this page.
              Shares are private and require a key by default. Open <strong>Keys → Master key</strong> in the app
              and use that key here, unless you configured another access policy.
              The access key is sent to this local server. Do not use this page over an untrusted network:
              HTTP does not encrypt credentials or file contents.
            </section>
            <div class="bar">
              <input id="filter" placeholder="Filter files..." />
              <span class="mono" id="status" role="status" aria-live="polite">Enter a Share ID to begin.</span>
            </div>
            <div class="panel">
              <table>
                <thead><tr><th>Name</th><th>Type</th><th>Size</th><th>Actions</th></tr></thead>
                <tbody id="rows"></tbody>
              </table>
            </div>
            <div class="bar">
              <button id="load-more" type="button" hidden>Load more</button>
              <span class="warning" id="scan-warning"></span>
            </div>
          </main>
          <script src="/app.js" defer></script>

        </body>
        </html>
    """.trimIndent()
}

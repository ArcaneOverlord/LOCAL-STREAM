# Local Stream — Static Security Audit

Audit baseline: main at 229aaf2e4af75eae465c7cc2badb9be733cfd2e0, reviewed 22 Dec 2026.
Scope: static inspection of Kotlin, manifest, persistence, UI-hosted HTML and build configuration. No live exploit, device test, SAST, dependency CVE scan or penetration test was run.

## Executive summary
The design has good foundations: SAF is the file authority, share defaults are private/read-only/key-protected, scoped tokens are random and salted-hashed, master key material is protected with Android Keystore, and stream reads use bounded buffers. However, several server/UI paths undermine those protections. Do not treat the current build as security-reviewed for public release until High findings are fixed and regression-tested.

## Findings

### LS-SEC-01 — Stored cross-site scripting in hosted file browser
Severity: HIGH
Confidence: High (direct unsafe sink in source).
Evidence: app/src/main/java/com/arcane/localstream/server/LocalStreamServer.kt, buildHostedWebUiHtml(), around line 769. renderRows() assigns row HTML with tr.innerHTML and interpolates it.relativePath, it.mimeType and it.sizeBytes. The data originates from SAF document names/metadata.
Impact: A crafted filename or MIME value can inject markup/script into the origin hosting the server. A person opening the hosted UI for a share can execute attacker-controlled script in that origin. If a key is entered into the UI, script can read page state and issue same-origin authenticated requests.
Remediation:
- Never interpolate provider-controlled values into innerHTML or HTML templates.
- Create elements with document.createElement and assign untrusted values through textContent; set href only from validated/encoded URL components.
- Apply a restrictive Content-Security-Policy (at minimum no inline script; move script/style to controlled assets or use nonces/hashes).
- Add a regression test with filenames containing HTML/script payloads and verify they render as text.

### LS-SEC-02 — Bundle endpoint bypasses per-entry read policy
Severity: HIGH
Confidence: High.
Evidence: LocalStreamServer.kt, GET /bundle/{shareId}, around lines 273–296. The route authenticates/evaluates LIST_TREE for the share root, then includes every scan entry except those whose effective visibility is HIDDEN. It does not evaluate READ_META / allowRead or per-entry key policy.
Impact: A user authorized for the share root can enumerate names, paths, MIME types and sizes of entries that have an explicit allowRead=false rule or a more restrictive per-entry key policy. This is metadata disclosure even though file bytes are not returned.
Remediation:
- Apply the same per-entry PolicyEngine evaluation used by /api/v1/tree for every entry, with the same request auth context.
- Do not expose hidden or unreadable paths in bundle output.
- Add tests for denied child, hidden child, scoped-key child and inherited rules.

### LS-SEC-03 — Mutation routes use the wrong policy action
Severity: HIGH
Confidence: High.
Evidence: LocalStreamServer.kt, POST /upload around line 323 and DELETE /api/v1/item around line 413. Both call evaluateRequest(... RequestedAction.STREAM_INLINE ...), then perform separate SAF-grant and allowWrite/allowDelete checks.
Impact: PolicyEngine's action-specific gates and authentication behavior for UPLOAD_WRITE / DELETE_ITEM are not executed. In particular, its logic intentionally requires authentication for PUBLIC + NO_KEY mutation actions, but STREAM_INLINE can allow the request without that mutation-specific authentication. It also incorrectly requires allowRead for a write/delete operation, so write-only or delete-only policy configurations fail.
Remediation:
- Pass RequestedAction.UPLOAD_WRITE and RequestedAction.DELETE_ITEM respectively.
- Remove duplicate, divergent authorization logic or centralize it in one policy evaluation that includes both app rule and persisted SAF grant.
- Fail closed before creating/deleting a document.
- Add tests for public/no-key mutation, private/master-key mutation, scoped-key mutation, read-disabled write-enabled paths, missing SAF grant and disabled rules.

### LS-SEC-04 — Unbounded upload body permits storage exhaustion
Severity: HIGH
Confidence: High.
Evidence: LocalStreamServer.kt, upload handler around lines 323–385. The request stream is copied in 64 KiB chunks, but there is no maximum Content-Length/body byte count, storage quota, upload timeout or concurrent upload limit.
Impact: Any client that passes the mutation gates can send an arbitrarily large stream and consume storage and service resources. Chunking limits memory, not total disk consumption.
Remediation:
- Define per-file and per-share byte quotas.
- Reject excessive Content-Length before creating a document; enforce the same byte ceiling while streaming for unknown/chunked lengths.
- Add request/idle timeout and bounded concurrent uploads.
- On any failure or cancellation, delete the partially created SAF document and record a redacted failure.
- Add boundary tests at limit, over limit, unknown length and interrupted stream.

### LS-SEC-05 — Exception details are returned to remote clients
Severity: HIGH
Confidence: High.
Evidence: LocalStreamServer.kt, StatusPages exception handler around lines 140–143 returns cause.message in ErrorResponseDto.
Impact: Provider errors, internal paths, implementation details or request-specific data may be disclosed to LAN clients. It also makes accidental secret propagation more likely.
Remediation:
- Return a stable generic message and correlation ID.
- Keep detailed diagnostics local only, with secrets, paths and credentials redacted.
- Test that injected exceptions never expose their messages.

### LS-SEC-06 — API credentials accepted in query strings
Severity: HIGH
Confidence: High.
Evidence: LocalStreamServer.kt, extractApiKey() around line 664 reads query parameter key. Embedded hosted UI constructs stream/download URLs with ?key=... / &key=... .
Impact: URL credentials can persist in browser history, copied URLs, screenshots, analytics, referrer headers and intermediary logs. The app audit helper strips the query from its own saved path, but that does not prevent exposure elsewhere.
Remediation:
- Use Authorization: Bearer or X-API-Key headers for all API calls.
- Change hosted UI fetch/link behavior so credentials are sent as headers (use fetch for media and manage blob/stream response carefully, or use a short-lived one-time URL token if absolutely required).
- Deprecate and then remove query-string key support.
- Ensure referrer policy is strict and no third-party resources are loaded.

### LS-SEC-07 — CORS allows every origin
Severity: MEDIUM
Confidence: High (configuration confirmed; exploitability depends on browser credential flow).
Evidence: LocalStreamServer.kt around line 125 uses anyHost() and permits Authorization and X-API-Key headers.
Impact: Any web origin can make cross-origin requests to the LAN server from a browser. CORS alone does not bypass key checks, but it unnecessarily broadens browser attack surface, especially if credentials are placed in URLs or exposed in the hosted page.
Remediation:
- Restrict origins to the hosted UI origin where possible; consider same-origin-only API access.
- Avoid wildcard CORS and query-string tokens.
- Add browser-level CORS tests for allowed and rejected origins.

### LS-SEC-08 — Rate-limit state has unbounded cardinality and no expiry
Severity: MEDIUM
Confidence: High.
Evidence: LocalStreamServer.kt, clientRateWindows and checkRateLimit() around line 474. ConcurrentHashMap retains a key per remote IP; old entries are not removed. Limit is fixed-window 240 requests/minute.
Impact: A client able to vary source IPs or exploit a large LAN can grow memory use over the lifetime of the server. Fixed-window counters can also allow bursts around window boundaries.
Remediation:
- Use bounded cache with TTL/periodic pruning or a bounded token-bucket implementation.
- Add global concurrency/request limits and keep the per-client map size bounded.
- Test high-cardinality client traffic and window-boundary bursts.

### LS-SEC-09 — SAF scans and bundle/tree responses are unbounded
Severity: MEDIUM
Confidence: High.
Evidence: SafIndexer.scanTree() accumulates all entries in ArrayList and has only maxDepth=32; /api/v1/tree serializes all visible entries; /bundle builds the full text in a StringBuilder.
Impact: Very large or provider-hostile trees can cause excessive CPU, IPC, heap usage and long request times. This can degrade or crash the foreground server even though individual file streams are chunked.
Remediation:
- Add entry/byte/time budgets, cancellation and paging.
- Cache a bounded index and invalidate it on refresh.
- Stream or page bundle output rather than constructing an unbounded string.
- Return a controlled error when limits are exceeded.

### LS-SEC-11 — Key management UI exposes the master secret continuously
Severity: MEDIUM (local-device exposure / hardening).
Confidence: High.
Evidence: LocalStreamScreens.kt around line 728 renders state.masterKeyPlaintext directly in the Keys tab and provides a copy action. The key is not masked or gated behind an explicit reveal action.
Impact: Anyone who can view the unlocked device while the Keys screen is open can read the master credential. This is primarily a shoulder-surfing / local-access risk, not a remote authentication bypass.
Remediation:
- Mask the master key by default and require an explicit reveal action.
- Auto-hide after a short interval or when leaving the screen.
- Keep copy as an explicit action and consider a device-authentication gate for reveal.

### LS-SEC-10 — Query key redaction is incomplete as a system-wide control
Severity: MEDIUM
Confidence: High.
Evidence: recordAudit() strips query strings from persisted request paths, but extractApiKey() accepts query credentials and hosted UI builds URLs containing them.
Impact: Audit table redaction is good but can give a false sense of safety; browser and network layers still see the secret.
Remediation: Eliminate query credentials as described in LS-SEC-06. Keep a regression test asserting audit records never contain key values.

## Reliability / functional defects with security implications

### LS-FUNC-01 — Upload can report success without writing bytes
Evidence: upload handler uses openOutputStream(targetUri, "wt")?.use { ... } and then unconditionally records UPLOAD_OK / responds 201. If provider returns null, the body is not written but the endpoint still reports success.
Fix: Treat a null output stream as an error; verify write/flush/close and remove partial document on failure.

### LS-FUNC-02 — Room processor disabled; fallback data omits key quota fields
Evidence: app/build.gradle.kts comments out KSP and room-compiler. LocalStreamStore falls back to SharedPreferences JSON. saveKeys/loadKeys omit maxUses and usesCount. incrementKeyUsage is a no-op when DAO exists.
Fix: Choose a supported persistence strategy, wire and test it, persist every key field, and implement atomic DAO counter updates.

### LS-FUNC-03 — Auto-stop setting is cosmetic
Evidence: LocalStreamViewModel.toggleServer() calls LocalStreamService.start(ctx, _port.value), not passing selected duration. Service defaults to 1 hour.
Fix: Convert selected label to milliseconds and pass EXTRA_AUTO_STOP_MS; persist preference and test each choice.

### LS-FUNC-04 — clearLogs is a no-op with Room
Evidence: LocalStreamStore.clearLogs() only clears when dao == null; DAO has no delete-all operation.
Fix: Add DAO delete query and invoke it for Room.

### LS-FUNC-05 — PathGuard normalization differs from its documented contract
Evidence: PathGuard.normalizeRelativePath() trims input, URLDecoder-decodes it, and filters empty/dot segments. Leading slash and repeated separators are normalized rather than rejected; URLDecoder maps plus to space; encoded slash is not explicitly rejected.
Impact: More than a direct traversal exploit, this creates path identity mismatches and makes rule behavior surprising for legitimate filenames.
Fix: Define whether Ktor supplies already-decoded path segments; decode exactly once; reject ambiguous encoded separators and absolute paths; preserve literal plus; do not silently rewrite names; test encoded and Unicode edge cases.

### LS-FUNC-06 — Logging coroutine scope is not cancelled on server stop
Evidence: LocalStreamServer.stop() stops the engine but does not cancel logScope.
Fix: Add a close lifecycle that cancels logScope after pending audit writes are safely drained.

## Positive controls observed
- SAF tree URI and DocumentsContract are used as the file authority; the app does not use broad MANAGE_EXTERNAL_STORAGE.
- New shares and root rules default private, read-only, stream-only and master-key protected.
- Scoped keys are random, salted-hashed and verified with MessageDigest.isEqual.
- Master key encryption uses AES/GCM with a key in AndroidKeyStore.
- Read streaming uses 64 KiB buffers and closes streams with use/finally.
- Audit path persistence strips query parameters.
- Manifest declares allowBackup=false and service exported=false.

## Release gate
Do not call the server security-ready until:
1. LS-SEC-01 through LS-SEC-06 are fixed.
2. Mutation and bundle authorization regression tests pass.
3. Upload limits and cleanup are implemented.
4. Key-use limits work with the actual persistence mode.
5. Device tests cover SAF grants, stream cancellation, service lifecycle and HTTP behavior.
6. A dependency CVE scan, Android lint/build and a controlled LAN penetration test are completed.

## Scope limitations
Static source inspection only. This document does not claim an exploit was executed, a dependency CVE scan was run, or an APK/device build was tested.

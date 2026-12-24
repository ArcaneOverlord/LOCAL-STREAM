# LOCAL-STREAM — Repository Audit Report

**Review type:** Static source-code, architecture, roadmap and security review  
**Baseline reviewed:** `main` at `229aaf2e4af75eae465c7cc2badb9be733cfd2e0`  
**Review date:** 22 December 2026  
**Status:** Historical baseline report; remediation progress is tracked in SECURITY_AUDIT.md and the follow-up PRs  
**Companion documents:** [ROADMAP.md](ROADMAP.md) · [SECURITY_AUDIT.md](SECURITY_AUDIT.md) · [ARCHITECTURE.md](ARCHITECTURE.md)

---

## 1. Executive summary

LOCAL-STREAM has a meaningful working foundation: Android Storage Access Framework (SAF) integration, a foreground service, an embedded HTTP server, share/key policy concepts, stream/download endpoints, and a hosted browser UI are present in source.

The repository is **not yet ready to treat as a secure, production-grade file-sharing service**. The static review identified several high-priority authorization, browser-injection, credential-handling, resource-exhaustion, and error-disclosure risks. It also found functional gaps where UI choices or persistence features are not connected to the implementation that the UI implies.

**Overall assessment: remediation required before a public or untrusted-network release.** This is a source-review judgement, not a penetration-test certification.

### Priority snapshot

| Priority | Findings | Required response |
|---|---:|---|
| High | 7 | Fix before exposing the server to untrusted clients or networks |
| Medium | 4 | Fix before production release; add limits and hardening |
| Functional/reliability | 8 | Correct before calling the corresponding feature complete |
| Validation gaps | Build/tests/device/CVE checks not performed | Establish repeatable verification before release |

Severity reflects plausible impact from the inspected code paths. It does not mean exploitability has been independently demonstrated.

---

## 2. Scope and method

Reviewed the default-branch source at the baseline commit above, including:

- Product mockups and the supplied roadmap.
- Android manifest, Gradle build files, dependency catalog and packaging rules.
- HTTP server routes and hosted web UI.
- Path validation, SAF indexing and SAF streaming.
- Policy evaluation, key cryptography and service lifecycle.
- ViewModel, Compose screens, persistence layer and Room declarations.
- Backup/ProGuard configuration and repository test/workflow layout.

This was a **static inspection**. The following were not performed and must not be inferred from this report:

- APK/Gradle build or JVM/instrumentation test execution.
- Runtime testing on physical Android devices or across LAN clients.
- Dynamic security testing, penetration testing or exploit reproduction.
- Dependency vulnerability/CVE scanning or software-composition analysis.
- Performance/load testing, large-tree testing or storage-exhaustion testing.

A missing test/workflow directory in the inspected tree is recorded as a repository gap, not proof that no tests have ever been run elsewhere.

---

## 3. Security findings

### High priority — fix before release

- [ ] **SEC-01 — Prevent stored XSS in hosted file listing.**  
  **Location:** `LocalStreamServer.kt`, `buildHostedWebUiHtml()`, approximately line 769.  
  **Observation:** `renderRows()` interpolates file metadata such as relative path, MIME type and size into `innerHTML`. SAF filenames and metadata must be treated as untrusted.  
  **Risk:** A crafted filename or metadata value may inject script into the hosted UI origin.  
  **Remediation:** Build DOM nodes with `createElement`; put untrusted values into `textContent`; validate URL components; add a restrictive Content Security Policy and regression tests.

- [ ] **SEC-02 — Enforce per-entry authorization in bundle responses.**  
  **Location:** `LocalStreamServer.kt`, `/bundle/{shareId}`, approximately lines 273–296.  
  **Observation:** The route authorizes the root listing and filters hidden entries, but does not apply each child's read/key policy before including it.  
  **Risk:** A caller authorized for the root may receive metadata for child entries that should be restricted.  
  **Remediation:** Apply the same per-entry visibility, read permission and key checks used by the normal tree endpoint. Fail closed and test mixed-policy trees.

- [ ] **SEC-03 — Use mutation-specific policy actions.**  
  **Location:** Upload route around line 323; DELETE route around line 413.  
  **Observation:** Both routes call policy evaluation with `STREAM_INLINE` rather than `UPLOAD_WRITE` or `DELETE_ITEM`.  
  **Risk:** Action-specific authorization and extra-key requirements can be skipped or incorrectly applied; write/delete may be coupled to read permission.  
  **Remediation:** Pass the correct action for each route; centralize authorization; add allow/deny tests for every action and key combination.

- [ ] **SEC-04 — Bound upload size, duration and concurrency.**  
  **Location:** Upload request handler.  
  **Observation:** The handler streams in chunks but has no enforced maximum request size, per-share quota, timeout or concurrent-upload ceiling.  
  **Risk:** Resource and storage exhaustion.  
  **Remediation:** Enforce a streaming byte cap regardless of Content-Length, add quotas and timeouts, cap concurrent uploads, and clean up incomplete documents.

- [ ] **SEC-05 — Do not return internal exception messages to clients.**  
  **Location:** Ktor StatusPages exception handling, approximately lines 140–143.  
  **Observation:** The response includes `cause.message`.  
  **Risk:** Internal paths, provider details or implementation information may be disclosed.  
  **Remediation:** Return a generic error and correlation ID; retain redacted diagnostic details only in controlled local logs.

- [ ] **SEC-06 — Remove API credentials from query strings.**  
  **Location:** `extractApiKey()`, approximately line 664, and hosted UI stream/download URL generation.  
  **Observation:** Credentials can be accepted as `?key=` and generated into resource URLs.  
  **Risk:** URL credentials can leak through browser history, copied links, referrers, screenshots and intermediary logs.  
  **Remediation:** Use an Authorization or dedicated API-key header; remove query-key generation; deprecate query authentication and ensure logs redact legacy tokens.

- [ ] **SEC-07 — Protect master-key display in the Keys screen.**  
  **Location:** `LocalStreamScreens.kt`, approximately line 728.  
  **Observation:** The plaintext master key is rendered directly with a copy affordance.  
  **Risk:** Shoulder-surfing or accidental exposure during screen sharing, screenshots or device access.  
  **Remediation:** Mask by default; require an explicit reveal action; auto-hide after a short interval or navigation; consider device authentication for reveal/copy.

### Medium priority — complete before production release

- [ ] **SEC-08 — Restrict CORS.**  
  **Location:** Ktor CORS configuration, approximately line 125.  
  **Observation:** `anyHost()` and broad headers are enabled. CORS is not authentication, but this unnecessarily broadens browser access.  
  **Remediation:** Prefer same-origin operation; allow only required origins, methods and headers. Keep authentication mandatory independently of CORS.

- [ ] **SEC-09 — Bound and expire rate-limit state.**  
  **Location:** `clientRateWindows` / `checkRateLimit()`, approximately line 474.  
  **Observation:** The per-IP map is not bounded or pruned.  
  **Risk:** Memory growth under many distinct source addresses.  
  **Remediation:** Use a bounded TTL cache or token-bucket implementation and global request/concurrency limits.

- [ ] **SEC-10 — Bound SAF indexing and response generation.**  
  **Location:** `SafIndexer.scanTree()`, tree and bundle response construction.  
  **Observation:** A depth cap exists, but no clear total-entry, response-byte, elapsed-time or cancellation ceiling is enforced. Bundle output is assembled in memory.  
  **Risk:** Large trees can cause latency or memory pressure.  
  **Remediation:** Add entry/byte/time caps, pagination or streaming, cancellation, and bounded caching.

- [ ] **SEC-11 — Canonicalize paths consistently.**  
  **Location:** `PathGuard.kt`.  
  **Observation:** Several traversal and malformed-input cases are rejected, but decoding and normalization behavior (including `+`, encoded separators and repeated/leading slashes) needs a single strict contract. A direct traversal exploit was not confirmed by this review.  
  **Remediation:** Decode exactly once; reject encoded separators and ambiguous forms; canonicalize before both policy lookup and SAF resolution; test encoded and double-encoded adversarial inputs.

---

## 4. Functional and reliability checklist

- [ ] **REL-01 — Treat a null SAF output stream as upload failure.**  
  Upload currently uses nullable stream handling and may still return HTTP 201 when `openOutputStream()` returns null. Return an error instead.

- [ ] **REL-02 — Clean up partial uploads.**  
  If writing fails after `createDocument()`, delete the incomplete target where possible and report cleanup failure safely.

- [ ] **REL-03 — Wire Room persistence or remove the misleading inactive path.**  
  Room KSP/compiler setup is commented out in `app/build.gradle.kts`; `LocalStreamStore` reflectively checks for `LocalStreamDatabase_Impl` and falls back to SharedPreferences JSON. Verify the intended persistence backend and make it explicit.

- [ ] **REL-04 — Persist and enforce key usage limits.**  
  `saveKeys/loadKeys` omit `maxUses` and `usesCount`; the DAO-backed usage increment path returns without updating the DAO. Fix serialization and atomic usage enforcement.

- [ ] **REL-05 — Make clear-logs clear the active persistence backend.**  
  The current clear operation only clears the SharedPreferences fallback; add a DAO clear-all operation if Room is active.

- [ ] **REL-06 — Wire the selected auto-stop duration.**  
  The service supports `EXTRA_AUTO_STOP_MS`, but the ViewModel start call does not pass the selected duration, so the service default is used. Pass and verify the UI selection.

- [ ] **REL-07 — Expose scoped-key controls that the model supports.**  
  The UI currently creates a global-scope key with a fixed 24-hour TTL. Add share/path scope, expiry and max-use controls, or clearly label the current restricted behavior.

- [ ] **REL-08 — Add file/folder-level rule editing.**  
  The policy model supports path rules, but the UI exposes only the root rule editor. Add per-file/folder rule management and clear effective-policy feedback.

- [ ] **REL-09 — Expose analytics or mark them internal-only.**  
  In-memory stream/byte counters exist but are not exposed through the API/UI. Decide whether these are a product feature and implement persistence/visibility, or document them as internal metrics.

- [ ] **REL-10 — Cancel server-owned coroutine scopes on shutdown.**  
  Review `LocalStreamServer.stop()` and cancel its log scope and other owned jobs to avoid lifecycle leaks.

---

## 5. Roadmap implementation status

Status key: **[x]** source implementation present; **[~]** partial, incomplete or not reliably wired; **[ ]** not found/implemented in inspected source; **[?]** requires runtime verification.

| Area | Status | Audit conclusion |
|---|---|---|
| Phase 0 — project/foundation | [x] | Android app foundation and core project structure are present. Build still needs independent verification. |
| Phase 1 — SAF access/indexing | [~] | SAF tree integration and indexing exist; scalability, cancellation and adversarial path handling need work. |
| Phase 2 — HTTP server/API | [~] | Server and routes exist; hosted UI and API have security and reliability defects listed above. |
| Phase 3 — policy, keys and persistence | [~] | Policy/key foundations exist; route action mismatch, bundle authorization and persistence gaps remain. |
| B1 — foreground service/network UX | [~] | Service and network address logic exist; auto-stop selection is not wired end-to-end. |
| B2 — upload/delete | [~] | Routes and SAF write checks exist; mutation policy action and upload reliability defects remain. |
| B3 — browser/hosted UI | [~] | Hosted UI exists; stored XSS and credential-in-URL concerns must be fixed. |
| B4 — analytics | [~] | In-memory counters exist; user-facing reporting is incomplete. |
| B5 — HTTPS/TLS | [ ] | No complete TLS implementation was found in the inspected source. |
| B6 — advanced policy/key UX | [~] | Core policy concepts exist; path-level rules and scoped-key controls are incomplete in UI. |
| B7 — automated verification/CI | [ ] | No app test source sets or GitHub Actions workflows were found in the inspected tree. |

---

## 6. Recommended remediation sequence

### Gate 1 — Security blockers

- [ ] SEC-01 stored XSS
- [ ] SEC-02 bundle per-entry authorization
- [ ] SEC-03 mutation-specific authorization
- [ ] SEC-04 upload limits and concurrency
- [ ] SEC-05 generic client errors
- [ ] SEC-06 remove query-string credentials
- [ ] SEC-07 mask master key

**Exit criteria:** No known high-priority finding remains open; route authorization tests cover read, list, bundle, upload and delete with mixed permissions and keys.

### Gate 2 — Reliability and resource controls

- [ ] REL-01 null output stream handling
- [ ] REL-02 partial upload cleanup
- [ ] SEC-08 CORS restriction
- [ ] SEC-09 bounded rate-limit state
- [ ] SEC-10 bounded/paginated SAF scans and responses
- [ ] SEC-11 strict path canonicalization
- [ ] REL-10 coroutine lifecycle cleanup

**Exit criteria:** Bounded behavior for oversized uploads, large SAF trees, many client addresses, cancellation and interrupted writes.

### Gate 3 — Persistence and feature correctness

- [ ] REL-03 Room/persistence decision and wiring
- [ ] REL-04 key usage limits
- [ ] REL-05 clear logs
- [ ] REL-06 auto-stop duration
- [ ] REL-07 scoped-key UI
- [ ] REL-08 path-level rule editor
- [ ] REL-09 analytics decision and implementation

**Exit criteria:** UI state, persisted state and server enforcement agree; restart tests confirm persistence.

### Gate 4 — Verification and release readiness

- [ ] Add JVM tests for PathGuard, PolicyEngine, key handling and persistence.
- [ ] Add Ktor route tests for authentication, authorization, errors, upload limits and bundle filtering.
- [ ] Add Android instrumentation tests for SAF grants, service lifecycle and device behavior.
- [ ] Add CI workflow for build, unit tests, lint/static checks and dependency vulnerability scanning.
- [ ] Run a dependency/CVE scan against resolved dependencies and document results.
- [ ] Test on at least two Android API levels and across a real LAN client.
- [ ] Run dynamic security tests for XSS, credential leakage, authorization bypass and resource exhaustion.
- [ ] Decide and document TLS/reverse-proxy deployment expectations before exposing beyond a trusted LAN.

**Release rule:** Do not mark a checklist item complete solely because code was written. Require a passing test or a documented manual verification result. Record the tested commit and environment.

---

## 7. Positive controls observed

The review also found useful existing security foundations:

- SAF/DocumentContract-based access rather than broad `MANAGE_EXTERNAL_STORAGE`.
- New shares default to private/read-only/stream-only behavior with master-key protection.
- Root policy defaults deny write/delete.
- Scoped tokens use random material, salted SHA-256 storage and constant-time comparison.
- Master-key encryption uses AES-GCM backed by Android Keystore.
- Streaming uses bounded chunks and closes streams through structured cleanup.
- Audit paths strip query strings before persistence.
- Manifest disables backup and the foreground service is not exported.

These controls should be preserved while fixing the findings above. They do not cancel out the identified route/UI vulnerabilities.

---

## 8. Sign-off

| Role | Status |
|---|---|
| Static source audit | Complete for stated scope |
| Application build | Not run |
| Automated tests | Not run |
| Device/LAN validation | Not run |
| Dependency CVE scan | Not run |
| Dynamic security / penetration test | Not run |
| Remediation | Not started by this documentation change |
| Release approval | **Not granted by this report** |

**Bottom line:** The project has a substantial functional skeleton, but the high-priority security issues and incomplete enforcement/persistence paths must be addressed before production or untrusted-network use. Use this report as the master checklist and update each item with a commit, test evidence and verification date when resolved.


---

## 9. Remediation update — 24 December 2026

The original findings above describe the historical baseline and must not be read as the current source state. Subsequent source changes addressed the hosted UI injection issue, per-entry bundle authorization, mutation-specific policy actions, upload bounds and cleanup, generic exception responses, query-string credential removal, CORS removal, bounded SAF scans, strict path validation, explicit SharedPreferences persistence, key-use persistence, auto-stop wiring and server coroutine cleanup.

PR #10 adds folder-access revocation. PR #11 adds stale hosted-list clearing and persisted SAF grant verification. The current follow-up security branch adds:

- A read-only SAF permission inspector in Settings, listing persisted tree URIs and their read/write flags.
- A requirement for a persisted read grant before registering a folder as a share.
- A 30-second auto-hide for a revealed master key.
- A concurrency-safe bounded rate limiter with unit coverage for client capacity, expiry and simultaneous new clients.
- HTTP 410 handling for SAF SecurityException, with scan failures no longer silently converted into empty directory listings.
- Additional instrumentation checks for hosted security headers, disabled-share behavior, bundle authentication and the SAF inspector's read-only snapshot behavior.

The current status and remaining release gates are maintained in SECURITY_AUDIT.md. In particular, real system-picker grant release, SAF provider behavior, active-transfer cancellation, large/chunked upload limits, dynamic security testing, dependency CVE scanning and untrusted-network transport remain unverified or outstanding. No release or penetration-test approval is implied by these source changes.

# Local Stream — Engineering Roadmap

Baseline: main at merge commit 02fe7e28836c38cdbc97157e1c41a0bf91298dc1.
Active implementation branch: feat/phase-0-to-3-completion (PR #9). CI and expanded device validation remain release gates until their exact commit results are recorded.

This roadmap separates source implementation from test and device verification. A checked implementation item is not automatically a verified item.

## Status key

- [✓] Verified: acceptance criteria passed in CI or on a named physical-device commit. Evidence and SHA must be recorded.
- [x] Implemented: source/configuration is present; validation may still be pending.
- [~] Partial / defective: implementation exists but has a known limitation or is not fully wired.
- [ ] Not implemented: no implementation is present.
- [?] Unverified: requires a physical device, external environment, or other evidence unavailable from source review.

## Phase 0 — Foundation

- [x] Native Android application using Kotlin, Jetpack Compose and Material 3.
- [x] Android Gradle Plugin 9.3.1, Kotlin 2.3.21, compile/target SDK 36, min SDK 26.
- [x] Gradle wrapper pinned to Gradle 9.6.1.
- [x] App packages separated into UI, service, server, SAF, security and persistence.
- [x] Network, Wi-Fi, wake-lock, foreground-service, data-sync and notification manifest declarations.
- [x] GitHub Actions workflow runs debug build, instrumentation APK compilation, JVM unit tests and debug lint; retains debug/test APKs and lint report.
- [~] One upstream Compose lint detector (MutableCollectionMutableState) remains disabled because it crashes analysis with the current toolchain; all other configured lint checks remain enabled.
- [x] Unit-test source set covers path validation, policy decisions and salted key verification.
- [?] CI result for PR #9 and manual AndroidIDE / Code On The Go build on its exact commit are pending.

## Phase 1 — SAF folder access and indexing

- [x] OpenDocumentTree folder picker and persisted READ grant; WRITE grant recorded only when actually available.
- [x] Recursive DocumentsContract cursor indexing and SAF-backed InputStream streaming.
- [x] PathGuard validates already-decoded Ktor relative paths without URLDecoder rewriting; rejects absolute paths, dot/empty segments, backslashes, null bytes, drive/scheme prefixes and ambiguous encoded separator/percent chains; preserves literal plus and Unicode.
- [x] JVM adversarial PathGuard tests cover traversal, encoded separators, malformed shapes, Unicode, literal plus and length limits.
- [x] SAF scans enforce depth, entry-count, aggregate provider-reported byte and elapsed-time budgets; check coroutine cancellation and return explicit truncation metadata.
- [x] Hosted tree supports bounded pagination and indicates partial scans.
- [x] AndroidX instrumentation runner and JUnit XML listener write app-scoped reports and structured Logcat events. See docs/LOCAL_INSTRUMENTATION_TESTING.md.
- [x] Non-destructive instrumentation smoke tests cover app context and temporary cache I/O.
- [✓] Historical device evidence: 2 instrumentation smoke tests passed on vivo I2217 / Android 16 (API 36), commit f2d2617033c2d8a126864f672a58c3d3ca27b16b, with XML report and LogFox events inspected on 22 Dec 2026.
- [?] Re-run the expanded suite on the PR #9 commit; historical smoke evidence does not verify the new implementation.

## Phase 2 — Ktor server and foreground service

- [x] Embedded Ktor CIO server bound to the LAN interface; foreground service, StateFlow status, persistent notification Stop action and wake/Wi-Fi locks.
- [x] Routes: hosted UI, tree/meta APIs, stream, attachment download, bundle, upload and delete.
- [x] Kotlin serialization compiler plugin is enabled for Ktor JSON DTOs; JVM round-trip tests cover tree and error response serializers.
- [x] PartialContent and AutoHeadResponse support; stream body uses bounded 64 KiB reads and closes provider streams.
- [x] StatusPages logs internal exception detail to Logcat and returns a generic client error without exposing exception messages.
- [x] API credentials accepted in Authorization: Bearer or X-API-Key headers; query-string key authentication removed.
- [x] CORS plugin removed because the hosted UI and API are same-origin; cross-origin browser API access is not advertised.
- [x] Per-IP fixed-window request limit; stale client entries are pruned and client-map size has a hard capacity.
- [x] Upload action uses UPLOAD_WRITE; request body has a 100 MiB limit, two-upload concurrency cap, 120-second timeout, null-output-stream failure handling and best-effort partial-document cleanup.
- [x] Delete action uses DELETE_ITEM and requires a persisted SAF write grant plus the matching path rule.
- [~] Upload cleanup is best-effort because SAF providers may refuse deletion after a failed write; provider-specific behavior needs device testing.
- [~] LAN transport remains HTTP. Credentials and file contents are not encrypted in transit; use only on a trusted network.
- [?] Range requests, interrupted transfers, provider failures, upload limits and concurrent request behavior require physical-device/provider validation.

## Phase 3 — Policy, keys and persistence

- [x] Exact path rule > nearest ancestor folder rule > share root rule > share defaults.
- [x] Read, stream, attachment download, upload and delete use distinct policy actions.
- [x] Public shares still require an API key for mutation; hidden paths are omitted from tree/bundle metadata and require authentication for direct access.
- [x] Private/default share settings remain PRIVATE, MASTER_KEY and STREAM_ONLY; attachment policy is independent of stream permission.
- [x] Scoped API tokens use random token material, per-token salt, SHA-256 and constant-time digest comparison; malformed stored hash material fails closed.
- [x] Master key is encrypted with Android Keystore using AES-GCM; the Keys screen masks it until explicit reveal.
- [x] API keys enforce expiry, share scope and max-use limits; use consumption is synchronized and persisted.
- [x] SharedPreferences JSON is the explicit persistence backend. The previous reflective Room selection was inactive because Room code generation was not configured; unused Room entities/DAO/database and runtime dependencies were removed rather than presenting an ungenerated backend as active.
- [x] SharedPreferences key serialization includes maxUses and usesCount; clearLogs updates the active backend.
- [x] Audit request paths omit query strings; query-string credentials are no longer accepted.
- [?] Expanded policy/key/persistence tests need CI and physical-device execution on the current PR commit.
- [~] No migration from a generated Room database is implemented. The former Room implementation was not active in the shipped build configuration; verify actual user data before any future storage-backend migration.

## Hosted browser — included in Phase 2/3 validation

- [x] GET / serves a responsive single-page share browser with Share ID and access-key inputs, filtering, pagination and bundle action.
- [x] Tree and bundle apply per-path visibility/read policy; hidden/restricted entries and their totals are not included in the bundle listing.
- [x] File names and provider metadata are inserted with DOM nodes and textContent, not interpolated into innerHTML; JavaScript/CSS are external same-origin assets under a strict CSP.
- [x] Hosted API calls send credentials in Authorization headers, not URL query parameters.
- [x] Stream, Download and Bundle actions fetch content and create browser Blob URLs; downloads use a generated filename.
- [~] Blob-based download buffers the response in browser memory. Very large-file downloads may be memory-intensive; device/browser testing is required.
- [~] Share IDs are entered manually; there is no remote share discovery or share switcher.
- [x] Keys UI supports global or share-scoped keys, custom expiry, max-use limits and copyable key IDs; root rules can pin a specific key.
- [?] Instrumentation verifies hosted page delivery and authentication rejection; full tree/stream/download success with a real SAF provider must be verified on device.

## Cross-phase tests and release gates

- [x] JVM tests: PathGuard adversarial vectors, PolicyEngine precedence/action gates, KeyCrypto salted-token verification and malformed-hash handling.
- [x] Android instrumentation: safe smoke tests, hosted-page delivery, private-tree authentication and query-key rejection, SharedPreferences key quota persistence/consumption.
- [?] Run ./gradlew :app:connectedDebugAndroidTest on a physical device and inspect instrumentation-results.xml plus LOCAL_STREAM_TEST Logcat events for the exact PR SHA.
- [?] Test a real SAF folder with nested directories, unusual filenames, hidden rules, large files, Range requests, download, bundle, upload and delete.
- [?] Validate server Stop, auto-stop, notification action, process recreation and lock cleanup on Android API 26–36.
- [ ] Add a fake DocumentsProvider/instrumentation fixture for deterministic tree/stream/upload/delete integration tests.
- [ ] Add dependency verification and release/R8 smoke tests.
- [ ] Add optional TLS with certificate lifecycle and trust UX; until then retain the HTTP warning.

## Bonus behavior tied to Phases 2–3

- [x] Auto-stop selection is persisted and mapped to 15 minutes, 1 hour, 4 hours or Never when starting the service.
- [?] Verify each auto-stop duration, manual stop, service recreation and cleanup on device.
- [~] Rate limiting is a fixed window rather than a sliding window; the state is bounded and stale entries are pruned.
- [ ] Expose analytics counters in a status API and the app UI.
- [ ] Expose a path-specific rule editor beyond the root rule.

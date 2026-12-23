# Local Stream — Verified Engineering Roadmap

Audit baseline: default branch main at commit 229aaf2e4af75eae465c7cc2badb9be733cfd2e0 (reviewed 22 Dec 2026).
This checklist is based on source inspection, not a successful device test or penetration test.

## Status key

These markers describe implementation state, not a claim that a feature is safe or release-ready.

- [x] **Implemented:** relevant code/configuration is present in the inspected source. This alone does not mean it passed tests.
- [~] **Partial / defective:** some implementation exists, but it is incomplete, incorrectly wired, or has a known defect.
- [ ] **Not implemented:** no implementation was found in the inspected repository.
- [?] **Unverified:** source inspection cannot establish the behavior; device, environment, or external validation is required.
- [✓] **Verified:** acceptance criteria passed in automated CI or a recorded manual/device test on the identified commit. Do not use this marker without evidence.

For every item, keep implementation status separate from verification status. A source-level [x] must not be promoted to [✓] merely because code was committed.

## Phase 0 — Foundation

- [x] Android app module, Kotlin, Compose and Material 3.
- [x] Android Gradle Plugin 9.3.1 / Kotlin 2.3.21 configuration, compile/target SDK 36, min SDK 26.
- [x] Gradle wrapper pinned to Gradle 9.6.1.
- [x] App package separation for UI, service, server, SAF, security and persistence.
- [x] Manifest declares network, Wi-Fi, wake-lock, foreground-service, data-sync and notification permissions.
- [~] CI validation: Android debug build, instrumentation APK compilation, unit-test task and debug lint workflow are configured; awaiting a successful run. One upstream Compose lint detector (`MutableCollectionMutableState`) is temporarily disabled after it crashed lint analysis; all other lint checks remain enabled.
- [?] AndroidIDE / Code On The Go build and install validation has not been performed in this audit.
- [ ] Phase 0 does not include full feature/security test coverage; that remains tracked under Phase 1–3 and B7.

## Phase 1 — SAF folder access and indexing
- [x] Android OpenDocumentTree picker.
- [x] Attempts to persist READ and WRITE URI grants; records actual persisted write grant.
- [x] DocumentsContract cursor-based recursive indexing with depth cap.
- [x] SAF-backed InputStream source; media stream path uses 64 KiB buffers.
- [x] PathGuard treats Ktor path values as already decoded, preserves literal plus signs, and rejects absolute paths, dot/empty segments, backslashes, null bytes, drive/scheme prefixes and ambiguous encoded separators/percent chains.
- [x] JVM adversarial tests cover traversal, encoded separators, double encoding, absolute paths, malformed path shapes, Unicode and literal plus signs.
- [x] SAF scans enforce depth, 5,000-entry, 100 GiB metadata-size and 15-second budgets, check coroutine cancellation and report truncation reasons.
- [x] Hosted tree listing is paginated (200 default / 500 maximum) and indicates when a bounded scan is partial.
- [x] AndroidX instrumentation runner and local JUnit XML RunListener are configured; report is stored under the app-specific external files directory and mirrored to Logcat. See [LOCAL_INSTRUMENTATION_TESTING.md](docs/LOCAL_INSTRUMENTATION_TESTING.md).
- [x] Safe instrumentation smoke tests cover target-context access and temporary cache-file round-trip/cleanup only.
- [✓] Physical-device instrumentation executed on vivo I2217 / Android 16 (API 36), commit f2d2617033c2d8a126864f672a58c3d3ca27b16b: 2 smoke tests passed, 0 failed/skipped; XML report retrieved and LOCAL_STREAM_TEST lifecycle/report events inspected in LogFox (22 Dec 2026).
- [x] Bounded recursive scans and paginated tree responses are implemented. Persistent indexing/cache is not part of this change; each page request performs a fresh bounded SAF scan.

## Phase 2 — Ktor server and foreground service
- [x] Embedded Ktor CIO server bound to 0.0.0.0.
- [x] Foreground service, StateFlow status, persistent notification Stop action.
- [x] HTTP routes found: /, /api/v1/tree, /api/v1/meta, /stream, /download, /bundle, /upload and DELETE /api/v1/item.
- [x] PartialContent, AutoHeadResponse, StatusPages and CORS plugins installed.
- [x] Stream response reads SAF InputStream in 64 KiB chunks and closes it with use/finally.
- [~] Upload reads request body in 64 KiB chunks but has no maximum body size, quota, timeout or concurrent-upload cap.
- [~] Upload can return success when openOutputStream returns null; failures after createDocument can leave an incomplete document behind.
- [~] Server returns exception cause.message in HTTP 500 responses; replace with generic client message and internal redacted diagnostics.
- [~] CORS is configured with anyHost(); reduce to the intended local web UI origins or document why all origins are needed.
- [~] API keys are accepted in query parameter key as well as headers; the hosted UI constructs stream/download URLs with query credentials. Prefer Authorization or X-API-Key headers and remove query-key support after migration.
- [~] Server stop does not cancel logScope; per-IP rate-window map is never pruned.

## Phase 3 — Policy, keys and persistence
- [x] Share defaults are PRIVATE, MASTER_KEY and STREAM_ONLY; root read enabled, write/delete disabled.
- [x] Exact path, nearest ancestor and root policy resolution implemented.
- [x] Scoped tokens use random token material, per-token salt and SHA-256; comparison uses MessageDigest.isEqual.
- [x] Master token is encrypted using AES-GCM with an Android Keystore key.
- [x] Audit request path strips query parameters before persistence.
- [~] Upload and delete handlers call PolicyEngine with STREAM_INLINE instead of UPLOAD_WRITE / DELETE_ITEM. This bypasses action-specific authorization semantics, including the intended extra-key requirement for public/no-key shares. Fix before enabling write/delete.
- [~] Bundle endpoint checks root LIST_TREE access but only omits entries marked HIDDEN; it does not evaluate each entry's allowRead or key policy. This leaks metadata for individually restricted entries.
- [~] Room runtime/DAO/entities exist, but KSP plugin and Room compiler are commented out. The implementation reflectively checks for LocalStreamDatabase_Impl and falls back to SharedPreferences JSON. Do not describe Room as active until annotation processing is restored and verified.
- [~] SharedPreferences key serialization omits maxUses and usesCount on save/load. Room branch of incrementKeyUsage returns without updating the DAO. Maximum-use counters are therefore unreliable in both paths.
- [~] clearLogs only clears the SharedPreferences fallback; it does nothing when Room DAO is active.
- [?] Existing user data migration between SharedPreferences and Room is not implemented/verified.

## Bonus B1 — Insets and LAN address ordering
- [x] Top app bar applies statusBarsPadding().
- [~] Bottom navigation inset behavior relies on Material3 defaults; verify on gesture and three-button navigation across supported devices.
- [x] NetworkAddressResolver filters loopback and link-local IPv4 addresses.
- [x] Address ordering prefers 192.168.x, 10.x and 172.x ahead of 192.0.0.x and other addresses.
- [ ] Device validation for multiple interfaces, hotspot, VPN and Ethernet.

## Bonus B2 — Double-gated write and delete
- [x] POST /upload and DELETE /api/v1/item routes exist.
- [x] Both handlers check persisted SAF write grant and matching allowWrite / allowDelete rule.
- [~] Both handlers pass STREAM_INLINE into policy evaluation rather than the matching mutation action; this is a security defect and also incorrectly requires read permission for mutations.
- [~] Upload size/quota, timeout, concurrency and partial-file cleanup are missing.
- [ ] Tests proving unauthenticated public mutations are denied when policy requires a key.
- [ ] Tests for parent/child rule precedence and SAF provider failure.

## Bonus B3 — Auto-stop
- [x] Service accepts EXTRA_AUTO_STOP_MS and schedules a cancellable coroutine timer.
- [~] Settings UI changes autoStopLabel only. ViewModel starts service with port only, so the selected 15m / 1h / 4h / Never value is not passed. The service always receives its default 1h.
- [ ] Persist selected duration and map all UI choices to milliseconds.
- [ ] Device test expiry, manual stop, service recreation and onDestroy cleanup.

## Bonus B4 — Key usage and rate limiting
- [x] Fixed-window per-IP request limiter exists at 240 requests per minute on API routes that invoke it.
- [~] It is not a sliding window and its client map has no expiry/size cap.
- [~] Key-use increment is broken in DAO mode and SharedPreferences serialization drops maxUses/usesCount.
- [ ] Add atomic DAO increment conditioned on remaining uses; persist all fields in fallback mode.
- [ ] Bound and prune limiter state; add concurrent-request tests.

## Bonus B5 — HTTPS / TLS
- [ ] PKCS#12 import/generation.
- [ ] Ktor SSL connector and HTTP/HTTPS endpoint selection.
- [ ] Certificate lifecycle and trust UX.
- [ ] Until TLS exists, clearly warn users that LAN HTTP does not encrypt credentials or media in transit.

## Bonus B6 — Hosted web UI and analytics
- [x] GET / serves an embedded HTML share browser.
- [x] UI supports manually entering a share ID, filtering entries, bundle, stream and download actions.
- [~] No remote share discovery/share-switcher control; users copy a Share ID from the Android Shares tab and enter it in the hosted page.
- [~] Analytics counters exist in server memory (activeStreams and totalBytesServed) but are not exposed through a status API or surfaced in the UI.
- [~] Shares UI exposes only an Edit root rule flow; policy engine/data model support path rules, but no file/folder-specific rule editor is exposed.
- [~] Key UI creates keys with null share scope and a fixed 24-hour TTL; it does not expose share scoping, custom expiry or max-use configuration.
- [~] Hosted UI uses innerHTML with untrusted file path/name/MIME values; see SECURITY_AUDIT.md.
- [ ] Replace unsafe DOM construction and query-string credentials; verify mobile layout and keyboard/accessibility.

## Bonus B7 — Tests and release verification
- [x] Android instrumentation test source set, AndroidX runner and local JUnit XML report listener are present. The listener records test names, outcomes, durations, stack traces and device metadata; report-write errors do not mask test outcomes.
- [x] A non-destructive instrumentation smoke test suite is present; it is limited to app context and temporary app-cache I/O.
- [?] Physical-device execution and report retrieval through aShell/Shizuku plus LogFox review remain unverified.
- [ ] Unit tests for PathGuard encoding/traversal vectors.
- [ ] Unit tests for PolicyEngine precedence, visibility, action-specific authorization and key expiry/use limits.
- [ ] Server integration tests for 401/403, bundle metadata filtering, rate limits, upload/delete gates and error redaction.
- [ ] Device tests for SAF provider behavior, large-file Range requests, interrupted streams, service Stop/auto-stop and process death.
- [ ] Build, lint, dependency verification and release/R8 smoke test on the intended AndroidIDE/Code On The Go environment.

## Recommended implementation order
1. P0: Fix mutation authorization action; fix bundle per-entry authorization; eliminate hosted UI stored XSS; remove query-string credential use; stop returning exception messages.
2. P1: Add upload limits, timeouts, concurrency limits and partial-document cleanup; cap/prune rate-limit state; fix key counters and fallback serialization.
3. P1: Wire auto-stop selection; restore Room processor or formally standardize and test SharedPreferences storage; fix clearLogs behavior.
4. P2: Expand unit/integration/device tests and CI; test API 26–36 foreground-service lifecycle. Use the local XML/Logcat workflow documented in docs/LOCAL_INSTRUMENTATION_TESTING.md.
5. P2: Finish hosted UI analytics/share discovery, refine insets and validate LAN address behavior.
6. P3: Implement optional TLS with explicit certificate/trust UX.

## Phase 0 acceptance criteria

Phase 0 is complete only when all of the following are true:

- [ ] The CI workflow completes `:app:assembleDebug`, `:app:testDebugUnitTest` and `:app:lintDebug` successfully on the PR commit.
- [ ] The generated debug APK is retained as a workflow artifact for inspection.
- [ ] No signing secret or local SDK configuration is required for the debug workflow.
- [ ] A manual AndroidIDE / Code On The Go build and install is recorded separately; CI does not substitute for device validation.
- [ ] The CI run URL, tested commit SHA and date are recorded before changing the Phase 0 verification marker to [✓].

## Phase 1 instrumentation acceptance criteria

- [x] AndroidX instrumentation runner is configured for the app's debug variant.
- [x] JUnit XML listener writes a device-specific report to app-scoped external storage and emits structured Logcat events.
- [x] Listener escapes XML safely, captures full failure stack traces and treats report-write errors as non-fatal.
- [x] Smoke tests avoid user SAF data, preferences, network configuration and service state.
- [ ] Run `:app:connectedDebugAndroidTest` on a physical device and record the tested commit/device/API level.
- [ ] Retrieve and inspect `instrumentation-results.xml` with aShell/Shizuku and confirm the `LOCAL_STREAM_TEST` events in LogFox.
- [ ] Record the report path, test summary, tested commit SHA and date before marking device validation [✓].

## Audit scope and limitations
Inspected tracked files in main, including the original roadmap/mockups, Android manifest, Gradle build and version catalog, server, SAF, security, service, ViewModel, UI, persistence, DAO/entities and ProGuard configuration. The original audit was static source review only: no APK build, emulator/device run, dynamic network test, dependency vulnerability scan or formal penetration test was performed. The Phase 0 CI workflow is a follow-up change and its result must be read from the associated pull request checks.

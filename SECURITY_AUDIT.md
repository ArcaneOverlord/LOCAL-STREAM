# Local Stream — Security Review and Remediation Status

Baseline: main merge commit 02fe7e28836c38cdbc97157e1c41a0bf91298dc1.
Remediation under review: PR #9, feat/phase-0-to-3-completion.
This document records source-level findings and their current remediation state. PR #9 still requires CI and physical-device validation; this is not a penetration-test certification.

## Findings from the previous audit

| Finding | Previous risk | PR #9 source status | Remaining validation |
|---|---|---|---|
| Hosted browser stored XSS via innerHTML | High | [x] Rows use createElement/textContent; no untrusted metadata is interpolated into innerHTML; scripts/styles are external assets under a strict same-origin CSP | Add malicious-filename fixture and browser/device regression |
| Bundle bypassed per-entry read policy | High | [x] Bundle uses PolicyEngine READ_META for every entry and reports only visible counts | Real SAF nested-rule test |
| Upload/delete used STREAM_INLINE | High | [x] Routes use UPLOAD_WRITE / DELETE_ITEM | Exercise allowed and denied mutations against real SAF |
| Unbounded uploads | High | [x] 100 MiB body ceiling, 2 concurrent uploads, 120-second timeout, null output stream fails, partial cleanup attempted | Provider-specific cancellation and cleanup test |
| Exception details returned to clients | High | [x] Generic INTERNAL_ERROR response; stack trace logged locally | Verify response redaction with injected provider failure |
| Query-string API credentials | High | [x] Removed query key support; hosted fetch requests use Authorization header | Inspect browser network/history and compatibility behavior |
| Wildcard CORS | Medium | [x] CORS plugin removed; hosted page/API are same-origin | Confirm no required cross-origin client exists |
| Unbounded rate-limit map | Medium | [x] Stale entries pruned and map has a hard 4,096-client capacity | High-cardinality/concurrent traffic test |
| Unbounded SAF scan | Medium | [x] Depth, entry, byte and duration budgets; cancellation; pagination and truncation metadata | Provider behavior and large-tree device test |
| Master key always visible in Keys UI | Medium | [x] Master key is masked by default and requires an explicit reveal; copy remains a deliberate action | Mask/reveal UX remains a separate UI hardening item |
| Query key audit redaction | Medium | [x] Query keys are no longer accepted; persisted audit paths strip query strings | Assert no secret material in all audit fields |

- [x] Kotlin serialization compiler plugin is enabled; generated serializers are covered by JVM round-trip tests. This addresses the runtime failure mode where Ktor could not serialize API DTOs and return HTTP 500 for tree/error responses.

## Phase 2/3 reliability corrections

- [x] Upload rejects a null SAF output stream and does not report success unless writing and closing complete.
- [x] Failed or cancelled upload attempts best-effort deletion of the partial document.
- [x] API key maxUses and usesCount persist in the selected SharedPreferences backend.
- [x] Key use is consumed under a synchronization lock and denied when expired, inactive or exhausted.
- [x] clearLogs clears the active persistence backend.
- [x] Auto-stop preference is persisted and passed to the foreground service.
- [x] Server stop cancels the audit logging coroutine scope.
- [x] Persistence now explicitly uses SharedPreferences JSON. The prior Room code-generation path was commented out and not selected by the shipped build; the unused Room source/dependencies were removed to avoid a false dual-backend claim.

## Remaining risks and limitations

1. **HTTP transport:** the server is LAN HTTP. Credentials and media are not encrypted in transit. Do not expose the server on an untrusted network.
2. **Browser Blob buffering:** hosted download/stream actions use fetch + Blob URLs to keep credentials out of query strings. Large files may require substantial browser memory.
3. **SAF provider diversity:** providers may reject writes, report inaccurate sizes, ignore deletion, or behave differently for Range requests. A real-device provider matrix remains necessary.
4. **Master-key visibility:** the Android Keys screen still displays the master secret when opened. Mask-by-default and explicit reveal are not yet implemented.
5. **Rate limiter:** fixed-window, not a sliding window/token bucket. It is bounded but may permit bursts around window boundaries.
6. **Hosted browser feature scope:** share ID is entered manually; analytics, path-specific rule editing and advanced scoped-key controls are incomplete.
7. **Room migration:** the previous Room implementation was not active in the shipped build configuration. No migration from a generated Room database is included; confirm actual deployed data before changing persistence again.

## Required validation before release

- CI: assembleDebug, assembleDebugAndroidTest, testDebugUnitTest and lintDebug on the exact PR commit.
- Device: run the expanded instrumentation suite and inspect the XML report and LOCAL_STREAM_TEST logs.
- SAF: test a real user-selected tree, nested folders, unusual filenames, hidden/restricted entries, stream/download, Range, bundle, upload, delete and cancellation.
- Lifecycle: test manual Stop, each auto-stop option, process recreation and lock cleanup.
- Build: test AndroidIDE / Code On The Go and release/R8 behavior.
- Security: run a dependency vulnerability scan and a controlled LAN security review.

A successful compile or a passing synthetic test is not a substitute for the physical-device and provider validation above.

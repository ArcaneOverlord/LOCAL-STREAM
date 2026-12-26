# LOCAL-STREAM — Security Review and Remediation Status

**Review baseline:** Original static audit of the 22 December 2026 source tree, followed by source review of the Phase 0–3 remediation and the folder-revocation work in PRs #10 and #11.  
**Current review branch:** `security/comprehensive-hardening-saf-inspector`  
**Review date:** 24 December 2026  
**Status:** Source changes and regression tests added; exact-commit build, CI and device validation are still pending. This is not a penetration-test certification.

## Previous security findings — current source assessment

| ID | Finding | Current source status | Remaining evidence |
|---|---|---|---|
| SEC-01 | Stored XSS in hosted file listing | **Fixed in source.** DOM rows use safe node creation/textContent, external same-origin assets and restrictive CSP. | Add a real malicious-filename SAF provider fixture and browser regression. |
| SEC-02 | Bundle bypassed per-entry read policy | **Fixed in source.** Each entry is evaluated with `READ_META`; hidden/denied entries are omitted. | Exercise mixed nested rules with a real or deterministic fake SAF provider. |
| SEC-03 | Upload/delete used read policy action | **Fixed in source.** Upload and delete use `UPLOAD_WRITE` and `DELETE_ITEM`. | Test allowed and denied mutations against a provider with write support. |
| SEC-04 | Unbounded uploads | **Fixed in source.** 100 MiB streaming cap, declared-length early rejection, two-upload concurrency cap, 120-second timeout, null output-stream failure and best-effort partial cleanup. | Test chunked over-limit upload, provider failure, cancellation and partial cleanup. |
| SEC-05 | Exception detail disclosure | **Fixed in source.** Generic client error response; diagnostic details remain local. | Inject provider/runtime failures and assert no paths or exception messages reach clients. |
| SEC-06 | API credentials in query strings | **Fixed in source.** Only Authorization/X-API-Key headers are accepted; hosted fetch uses Authorization; audit path excludes query. | Inspect browser network/history and assert audit records never contain credentials. |
| SEC-07 | Master key visible by default | **Fixed in source.** Keys UI masks by default; this branch auto-hides a revealed key after 30 seconds. | Verify lifecycle/navigation and screen-capture behavior on device. |
| SEC-08 | Wildcard CORS | **Fixed in source.** CORS plugin removed; hosted UI is same-origin. | Confirm no supported cross-origin client is required. |
| SEC-09 | Unbounded rate-limit state | **Hardened in this branch.** New synchronized bounded limiter caps client state and prunes stale clients; concurrent capacity tests added. | Verify HTTP 429/503 behavior under device/network load. |
| SEC-10 | Unbounded SAF scans | **Fixed in source.** Depth, entry, byte and duration budgets, cancellation, pagination and truncation metadata. | Large-tree/provider matrix and cancellation tests. |
| SEC-11 | Ambiguous path canonicalization | **Hardened in source.** Single-decoding contract; rejects traversal, encoded separators, backslashes, NUL, percent-encoded ambiguity, empty segments and foreign prefixes. | Fuzz encoded and double-encoded paths through actual Ktor routing, not only PathGuard unit tests. |

## Reliability and feature findings

| ID | Finding | Current source assessment | Remaining work |
|---|---|---|---|
| REL-01 | Null SAF output stream reported as upload success | Fixed; null stream fails upload. | Provider test. |
| REL-02 | Partial upload cleanup | Fixed best-effort cleanup on failure/cancel/timeout. | Provider-specific deletion test. |
| REL-03 | Ambiguous Room/SharedPreferences persistence | Explicit SharedPreferences JSON backend; inactive Room path removed. | Confirm no deployed Room database requires migration before release. |
| REL-04 | Key max-use persistence/enforcement | Fixed; maxUses/usesCount persisted and use consumption synchronized. | Multi-request/device persistence tests. |
| REL-05 | Clear logs only cleared fallback | Fixed for active SharedPreferences backend. | Persistence/restart test. |
| REL-06 | Auto-stop selection not passed to service | Fixed; selected duration is passed to foreground service. | Device test each duration and process recreation. |
| REL-07 | Scoped-key controls incomplete | Scope, expiry and max-use controls exist. | Verify scope/key-pin behavior end-to-end. |
| REL-08 | Path-level rule editing incomplete | **Implemented in this branch.** Shares & Rules can create/edit exact relative folder/file rules for read, write, delete, visibility, download and key policy; duplicate share/path rules are replaced. | Exercise nested rules with a real/fake SAF tree and verify server-side enforcement. |
| REL-09 | Analytics not exposed | Counters remain internal/in-memory. | Decide whether to keep internal-only or build a documented analytics feature. |
| REL-10 | Server-owned jobs not cancelled | Server shutdown joins pending audit jobs and cancels its log scope; service cancels service scope. | Verify stop/restart and process lifecycle on device. |

## Additional current risks

1. **Transport security:** the embedded server is plain HTTP. Credentials and files are not encrypted in transit. Do not expose it on untrusted networks without a separately reviewed TLS/tunnel architecture.
2. **Hosted large-file buffering:** browser transfers use fetch + Blob URLs. Very large files may consume substantial browser memory; a streaming browser design remains desirable.
3. **SAF provider diversity:** providers differ in grant behavior, metadata, Range support, writes, deletes and cancellation.
4. **Revocation and active transfers:** registration removal and stale-page cleanup block subsequent requests, but an already-open response may continue until its stream closes. This requires an explicit cancellation test and likely per-share active-transfer cancellation.
5. **SAF diagnostics:** the in-app inspector reports Android's persisted grants only. It does not enumerate transient grants and does not prove that a provider can open a document.
6. **Room migration:** SharedPreferences JSON is the selected backend. No migration from a historical Room database is included.
7. **Rate-limit algorithm:** fixed-window limiting can permit bursts at window boundaries; state is bounded and concurrency-safe but not a token bucket.
8. **Feature completeness:** path-level rules and user-visible analytics remain incomplete.

## Validation matrix — required before release

- [ ] Exact-commit CI: `:app:assembleDebug`, `:app:assembleDebugAndroidTest`, `:app:testDebugUnitTest`, `:app:lintDebug`.
- [ ] Inspect connected instrumentation XML and logs; record device/API/commit and exact pass/fail/skip counts.
- [ ] SAF: real picker-issued read-only and read/write grants; verify inspector before/after revoke; confirm exact URI disappears.
- [ ] SAF: nested folders, unusual names, hidden/restricted entries, revoked/missing provider, stream/download, Range, bundle, upload, delete and cancellation.
- [ ] Security: malicious filename/XSS fixture, mixed-policy bundle, route authorization matrix, query-key rejection, generic error redaction.
- [ ] Resource controls: oversized fixed-length and chunked uploads, concurrent uploads, large trees, high-cardinality clients, interrupted transfers.
- [ ] Lifecycle: manual Stop, all auto-stop options, process recreation, lock release, server restart.
- [ ] Build: Code On The Go/AndroidIDE and minified release build.
- [ ] Dependency vulnerability/CVE scan and controlled LAN security review.
- [ ] Active transfer: revoke a folder during an in-progress download and verify that transfer is terminated or explicitly document its bounded completion behavior.

**Release rule:** Source changes and passing synthetic tests do not by themselves close a finding. Close each item only with exact-commit test evidence or documented manual verification. Never represent this static review as a penetration test.

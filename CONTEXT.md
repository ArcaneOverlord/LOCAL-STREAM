# Project Context — Local Stream

## Product
Local Stream turns a user-selected Android SAF folder into a permission-controlled local HTTP file server. The user picks a folder, configures share/path policies, starts the server and shares a LAN address or QR code. Other devices use a browser or media player. The product differentiator is deterministic per-path access policy, optional master/scoped keys, stream-first delivery and audit logs.

Primary users: Android power users, developers and people sharing or streaming media across Wi-Fi/hotspot without cloud intermediaries.

## Design references
The mockups in mock up designs/artifact 1/ are product/design specifications:
- server_dashboard.html — server state, endpoint, start/stop, QR and telemetry.
- hosted_web_ui.html and hosted_web_ui_mobile.html — browser share explorer, desktop/mobile.
- shares_rules.html — share and path policy editor.
- keys_manager.html — master/scoped key management.
- analytics_performance.html — bytes served, blocked requests and active streams.
- settings.html — configuration.
- local_stream_design_system.md — canonical visual tokens.
- local_stream_roadmap_with_bonus.txt — phases and security checklist.
- product_intelligence.md — positioning and target needs.
Mockups are not evidence that the same feature is implemented in Kotlin.

## Observed implementation on main at documentation review
Package root: com.arcane.localstream; one Android app module.
- MainActivity hosts Compose, requests POST_NOTIFICATIONS on Android 13+, sets edge-to-edge decor and registers OpenDocumentTree.
- LocalStreamViewModel exposes DashboardUiState using StateFlow/combine; manages tabs, port, server toggle, shares, rules, scoped keys, QR and log state.
- LocalStreamService owns foreground execution, Ktor server lifecycle, notification Stop action, auto-stop coroutine, partial WakeLock and Wi-Fi lock.
- LocalStreamServer embeds Ktor CIO and owns HTTP routes, request validation, authorization/policy, hosted browser assets, streaming and audit logging.
- PathGuard validates client relative paths. SafIndexer enumerates SAF documents. SafStreamSource opens SAF streams.
- PolicyEngine resolves effective per-path access. KeyCrypto creates/verifies scoped tokens and encrypts the master key with Android Keystore.
- LocalStreamStore uses SharedPreferences JSON plus StateFlows as the explicit persistence backend; the inactive Room implementation was removed.
- NetworkAddressResolver enumerates non-loopback/non-link-local IPv4 addresses and prioritizes common LAN prefixes.
- PrecisionObsidianTheme implements the dark visual system.

## Data model
ShareEntity stores tree URI, alias, persisted write-grant flag, enabled state and default visibility/key/download policy. AccessRuleEntity stores share-relative path, visibility, read/write/delete, download and key policy. ApiKeyEntity stores salted hash, scope, expiry/use limits/count and active status. AuditLogEntity stores timestamp, share/client/method/path/status/bytes/outcome.

## Security defaults
New shares are PRIVATE, MASTER_KEY and STREAM_ONLY. Root rule permits read but denies write/delete. Scoped key plaintext is generated for one-time display; database stores hash and salt. Server-side checks are mandatory. The selected SAF tree is the authority boundary.

## Roadmap
The roadmap claims core phases 0–3 complete and bonus B1–B7 pending. Treat that as a planning snapshot, not test evidence. Pending items include SAF upload/delete with double gates, user-configurable auto-stop, key usage/rate limiting, optional PKCS#12 TLS, hosted web UI/analytics parity and unit/device verification.

## Caveats to investigate
- Room compiler/KSP wiring is commented in app/build.gradle.kts; confirm generated implementation is present in actual builds. JSON fallback is intentional.
- Version catalog Compose/AndroidX entries look old relative to AGP 9.3.1 and Kotlin 2.3.21; verify resolved graph and AndroidIDE sync.
- Auto-stop exists in service, but check if selected UI duration is passed to service.
- Confirm GET / serves the designed hosted UI rather than a placeholder.
- Verify security checklist items in code and tests before marking them complete.

# Agent Guide — Local Stream

## Mission
Maintain an Android app that exposes user-selected Storage Access Framework (SAF) folders as a local-network HTTP file server. Browser and media-player clients need no companion app. The app is local-first: no cloud relay, root, or broad storage permission.

## Source-of-truth order
1. Kotlin implementation and tests describe runtime behavior.
2. mock up designs/artifact 1/ defines intended product UX and visual direction.
3. local_stream_roadmap_with_bonus.txt is a plan, not proof that a feature works.
4. Keep these docs aligned with code. Never treat mockup HTML as production code unless it is explicitly integrated.

## Non-negotiable rules
- SAF only. Use persisted tree URI grants, ContentResolver and DocumentsContract. Never bypass scoped storage with arbitrary filesystem paths or broad storage permissions.
- Validate client paths before lookup. Reject traversal (including encoded forms), null bytes, backslashes, encoded separators, absolute paths and malformed paths.
- Stream files in bounded buffers (target 64 KiB). Never buffer an entire media file.
- New shares default PRIVATE, READ-only, STREAM_ONLY and key-protected. Write/delete are off unless both the persisted SAF write grant and the matching app access rule allow the operation.
- Enforce authorization in the server for every request. UI state is never an access-control boundary.
- Store only salted SHA-256 hashes for scoped keys; use Android Keystore for master-key encryption; compare hashes in constant time. Never log raw keys or credentials from query strings.
- Audit records must redact secrets.
- Always release Ktor, streams, WakeLock, Wi-Fi lock, coroutine jobs and foreground-service resources on stop, failure and destruction.
- LAN HTTP is unencrypted. Do not describe it as secure transport. HTTPS is optional/planned unless the TLS connector is implemented and verified.
- Preserve Android API 26+ compatibility and AndroidIDE / Code On The Go workflow. Avoid tooling that cannot resolve in the user's environment.
- Do not upload user files or introduce cloud dependencies.

## Architecture conventions
Kotlin, Jetpack Compose, Material 3, coroutines and StateFlow. Package root: com.arcane.localstream. Keep UI in ui/, lifecycle in service/, HTTP in server/, SAF in saf/, authorization in security/, persistence in data/. Keep policy logic deterministic and testable. ViewModels expose immutable StateFlow; Composables render state and dispatch actions.

## Design rules
Follow local_stream_design_system.md. Precision Obsidian palette: canvas #111317, lime #CCFF80 for primary/server state, sky #7BD0FF for network endpoints, coral #FFB4AB for errors. Afacad Flux headlines, Instrument Sans UI/body, Source Code Pro telemetry. 4/8 px spacing, 16 px page gutter, restrained dividers, 8–12 px corners. Five main tabs: Server, Shares, Keys, Logs, Settings. Do not redesign without an explicit request.

## Change workflow
1. Inspect source, callers, manifest, Gradle config and mockups before editing.
2. Label features implemented, partial, planned, or mockup-only. Do not infer functionality from a screenshot or roadmap checkbox.
3. Test traversal, policy precedence, auth, write/delete gates, redaction and streaming.
4. Run relevant unit tests and build tasks; report exact commands and real outcomes.
5. Check API-level behavior, foreground-service restrictions, notification permission, lifecycle cleanup and SAF provider edge cases.
6. Update CONTEXT.md, DEPENDENCY.md and ARCHITECTURE.md when facts change.
7. Keep signing keys, secrets, local SDK paths and generated artifacts out of commits.

## Known items to verify
Roadmap bonus B1–B7 are marked pending. Verify insets/IP ordering, write/delete routes and double gates, auto-stop UI wiring, key counters/rate limiting, TLS, hosted UI/analytics parity, and tests. The service has an auto-stop coroutine; do not assume the UI's auto-stop choice is connected. Validate dataSync foreground-service behavior against target SDK 36 and current Android restrictions.

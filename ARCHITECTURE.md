# Architecture — Local Stream

## Overview
A single Android app combines a Jetpack Compose management UI with an embedded Ktor CIO server. Android SAF is the only supported file source. LocalStreamService owns long-running server lifecycle; each HTTP request passes path validation, authentication and policy authorization before SAF content is opened and streamed.

## Component diagram
~~~mermaid
flowchart TB
  User --> UI[Compose UI]
  UI <--> VM[LocalStreamViewModel]
  VM --> Store[LocalStreamStore]
  Store --> Room[(Room DAO / DB)]
  Store --> Prefs[(SharedPreferences JSON fallback)]
  VM --> Service[LocalStreamService]
  Service --> Server[LocalStreamServer / Ktor CIO]
  Server --> Guard[PathGuard]
  Server --> Policy[PolicyEngine]
  Server --> Crypto[KeyCrypto]
  Policy --> Store
  Server --> Indexer[SafIndexer]
  Indexer --> SAF[(Android SAF)]
  Server --> Source[SafStreamSource]
  Source --> SAF
  Server --> Audit[AuditLogEntity]
  Audit --> Store
  Service --> Locks[WakeLock + Wi-Fi lock]
  Service --> Notification[Foreground notification]
  Client[Browser / media player / LAN client] <-->|HTTP| Server
~~~

## Layer responsibilities
- UI: MainActivity, Compose screens, theme and QR presentation.
- Presentation: LocalStreamViewModel maps user actions to service/store operations and exposes StateFlow.
- Service: LocalStreamService starts/stops Ktor, owns foreground notification, auto-stop job and power/network locks.
- HTTP: LocalStreamServer configures Ktor routes, request parsing, CORS/HEAD/Range behavior, auth/policy, SAF stream access and audit.
- Security: PathGuard rejects unsafe relative paths; PolicyEngine resolves inherited access; KeyCrypto manages token hashing and master-key protection.
- SAF adapter: SafIndexer enumerates provider documents; SafStreamSource opens content streams.
- Persistence: LocalStreamStore abstracts Room and SharedPreferences fallback for shares, rules, keys and audit events.

## Request flow
~~~mermaid
sequenceDiagram
  autonumber
  participant C as LAN client
  participant K as Ktor server
  participant G as PathGuard
  participant D as Store
  participant P as PolicyEngine
  participant A as KeyCrypto / auth
  participant S as SAF stream source
  participant L as Audit log
  C->>K: GET stream or download path
  K->>G: Normalize and validate path
  alt Invalid path
    G-->>K: Rejected
    K->>L: Record redacted denial
    K-->>C: Client error
  else Valid path
    G-->>K: Normalized segments
    K->>D: Load share, rules and keys
    K->>P: Resolve effective rule
    P-->>K: Visibility and access policy
    K->>A: Verify required credential
    A-->>K: Auth result
    alt Denied
      K->>L: Record denial without secrets
      K-->>C: 401 / 403
    else Authorized
      K->>S: Open selected SAF document
      S-->>K: InputStream + metadata
      K-->>C: Bounded stream / Range response
      K->>L: Record status and bytes
    end
  end
~~~

## Policy precedence
Effective rule order: exact file/path rule, then nearest ancestor directory rule, then share-root rule. More specific rules override inherited settings. Authorization is performed server-side. Future write/delete endpoints must require both app rule permission and a persisted SAF write grant.

## Persistence
- ShareEntity: tree URI, alias, write-grant status, enabled state and defaults.
- AccessRuleEntity: share-relative path, visibility, read/write/delete, download and key policies.
- ApiKeyEntity: salted token hash, salt, scope, expiry/use limits/count and active flag.
- AuditLogEntity: timestamp, share/client/method/path/status/bytes/outcome.
- LocalStreamStore: Room DAO when generated implementation exists; otherwise SharedPreferences JSON and StateFlows.

## Server lifecycle
~~~mermaid
stateDiagram-v2
  [*] --> Stopped
  Stopped --> Starting: foreground service start
  Starting --> Running: Ktor starts
  Starting --> Error: startup exception
  Running --> Stopped: stop / auto-stop / destroy
  Error --> Stopped: cleanup
~~~
The service exposes ServerStatus as StateFlow, uses an ongoing notification with Stop action, and holds WakeLock/Wi-Fi lock while active. Cleanup must happen on every exit path.

## HTTP contract
The roadmap lists GET /, GET /api/v1/tree, GET /api/v1/meta, GET /stream/{shareId}/{...}, GET /download/{shareId}/{...}, and GET /bundle/{shareId}. The current LocalStreamServer.kt is authoritative for exact implemented routes, parameters and status codes. Do not add upload/delete without SAF mutation support and double-gated authorization.

## Package map
| Package | Responsibility |
|---|---|
| ui/ | Compose screens, ViewModel, QR, theme |
| service/ | Foreground server lifecycle, notification and locks |
| server/ | Ktor routes, HTTP streaming and address discovery |
| saf/ | Path validation, document indexing and stream source |
| security/ | Policy resolution and key cryptography |
| data/ | Entities, DAO, database and store abstraction |

## Invariants
1. SAF tree URI is the authority boundary; never trust arbitrary client filesystem paths.
2. Validate paths before document lookup.
3. Authenticate and authorize before opening a stream.
4. Keep memory bounded and honor HTTP Range behavior.
5. Never expose credentials in logs, URLs, errors or telemetry.
6. New shares are private, read-only, stream-only and key-protected.
7. Any mutation requires both app policy and SAF write permission.
8. Mockups express intended UX; Kotlin and tests prove runtime behavior.

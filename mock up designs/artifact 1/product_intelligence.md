# Product Intelligence: Local Stream

**Researched:** 2026-12-21 · **Refresh:** 30d · **Scope:** Android Local Server · **Confidence:** High

Local Stream turns any Android SAF folder into a fast, permission-controlled HTTP/HTTPS server without root or broad storage permissions.

---

## 1. Your product and industry
- **Product:** Android app hosting a Ktor HTTP/HTTPS file streaming server backed strictly by Storage Access Framework (SAF).
- **Industry:** Local Network Sharing — offline-first mobile file servers and LAN transfer utilities.

## 2. Top competitors
| Competitor | Core Expectation | Wedge / Gap |
| --- | --- | --- |
| LocalSend | `Table stakes` Offline Wi-Fi transfer across devices | `Wedge` Zero client app needed; browser & media player ready |
| SHTTPS | `Table stakes` Local HTTP server with web file access | `Wedge` Fine-grained per-folder/file permission matrix & keys |
| HTTP File Server | `Table stakes` Browser and WebDAV access on LAN | `Wedge` 100% Scoped Storage (SAF), zero broad storage access |
| HTTP FS | `Table stakes` Fast Wi-Fi sharing for phone and TV | `Wedge` Stream-only policy, signed URLs, and live audit logs |

## 3. How it works and key differentiator
- **Core flow:** Pick SAF folder, set per-path visibility/download/key rules, toggle server on, and share LAN IP:Port or QR code.
- **Key differentiator:** Deterministic per-folder/file permission matrix and key-optional auth running over zero-root SAF streaming.

## 4. Target users & key needs
- **Primary users:** Android power users, developers, and media sharers moving files or streaming over Wi-Fi/hotspot.
- **Key needs:** Clear server state and active URL at a glance, safe private-by-default rules, and instant QR sharing.

## 5. Current market trends
- **Category shift:** Users increasingly reject cloud uploads and broad storage permissions in favor of offline-first, scoped-storage LAN tools with explicit security warnings.

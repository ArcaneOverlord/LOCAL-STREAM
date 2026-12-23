# Hosted Local Stream browser

The hosted page is served by the Android app itself at the server's LAN address (for example, `http://192.168.x.x:8080/`). It is not a cloud website and it does not discover shares automatically.

## First use

1. Start Local Stream in the Android app.
2. Open **Shares** and choose **Add folder**. Select a folder in Android's system folder picker.
3. Find the new share card and use **Copy share ID**.
4. Open the server address in a browser on the same reachable network and paste the ID into **Share ID**.
5. Open **Keys** in the app and copy the **Master key (Keystore-backed)**.
6. Paste the master key into **Access key**, then choose **Load Tree**.

New shares are created with **PRIVATE** visibility, **MASTER_KEY** authentication and **STREAM_ONLY** download policy. The key field is therefore not optional for a default share. It is only optional if the share's policy has deliberately been changed to allow unauthenticated access.

## What the page displays

- **Load Tree** requests the visible file/folder listing.
- The listing is paginated: 200 entries per request by default; the server accepts a maximum page size of 500.
- **Load more** requests the next page.
- **Stream** opens a file inline where the browser supports its media type.
- **Download** requests the file as an attachment, subject to the share's download policy.
- **Bundle** requests a plain-text listing of the share; it does not create a ZIP archive.

The SAF scan is deliberately bounded to depth 32, 5,000 entries, 100 GiB of aggregate provider-reported file sizes and 15 seconds. If a limit is reached, the page labels the listing as partial and identifies the limit. Split very large folder trees into smaller shares when needed.

## Network and credential warning

The embedded server currently uses HTTP, not HTTPS. HTTP does not encrypt the access key, file names or media contents in transit. Use it only on a trusted network.

The current browser UI also places the access key in query parameters for tree, stream, download and bundle requests. URLs can be retained in browser history, logs or copied links. Do not reuse this key outside the trusted local environment. Header-based credential handling and TLS remain separate security work.

## Troubleshooting

- **Access denied (401/403):** verify the share ID and master/scoped key; confirm the share is enabled and its policy permits listing.
- **Share not found (404):** copy the ID again from the Android Shares tab.
- **Empty listing:** confirm the selected folder contains files and that the share is enabled.
- **Partial listing:** the SAF scan hit a safety limit; create smaller shares.
- **Page cannot connect:** confirm the server is running, use the LAN address shown in the app, and check that both devices can reach each other on the local network.

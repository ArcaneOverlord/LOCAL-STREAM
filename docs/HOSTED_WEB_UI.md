# Hosted Local Stream browser

The hosted page is served by the Android app itself at the server's LAN address (for example, `http://192.168.x.x:8080/`). It is not a cloud website and it does not discover shares automatically.

## First use

1. Start Local Stream in the Android app.
2. Open **Shares** and choose **Add folder**. Select a folder in Android's system folder picker.
3. Find the new share card and use **Copy share ID**.
4. Open the server address in a browser on the same reachable network and paste the ID into **Share ID**.
5. On the share card, tap **Create 24h key**. The app opens **Keys** and shows a one-time, share-scoped key. Copy that key and give it only to the intended recipient. The Master key also works, but it grants access to every share that uses master-key authentication.
6. Paste the share-scoped key into **Access key**, then choose **Load Tree**.

New shares are created with **PRIVATE** visibility, **MASTER_KEY** authentication and **ALL** download policy. They remain private: a valid access key is still required. Existing shares keep their saved policy; use **Shares → File downloads → Enable** or **Edit root rule → Download → ALL** to allow attachments.

## What the page displays

- **Load Tree** requests the visible file/folder listing.
- The listing is paginated: 200 entries per request by default; the server accepts a maximum page size of 500.
- **Load more** requests the next page.
- **Stream** opens a file inline where the browser supports its media type.
- **Download** requests the file as an attachment, subject to the share's download policy. New shares allow downloads; existing shares can be enabled from their card in the Android app.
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


## Sharing downloads with another person

1. In **Shares**, make sure **File downloads** says **Enabled**. Tap **Enable** if it says stream only.
2. Tap **Create 24h key**. The generated key is scoped to that share and expires after 24 hours; copy it from the Keys screen immediately.
3. Send the recipient the server URL, Share ID and scoped key using a private channel. They enter the Share ID and key in the hosted page, then use **Download** beside a file.
4. Keep the Android server running and ensure the recipient can reach the phone on the same trusted LAN. The current server is LAN-only in normal use; this is not a public cloud link.

Do not send the Master key when a share-scoped key is sufficient. Because the server currently uses HTTP, do not send keys or files over an untrusted network.

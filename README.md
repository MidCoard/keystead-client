# Keystead Client

Keystead Client is the Compose Desktop application for a local-first personal secret vault. It owns local vault files, local encryption and decryption, optional local login, encrypted personal-record synchronization, portable backups, server-assisted reconstruction, and one-off sharing.

Plaintext secrets and the vault data-encryption key (DEK) remain on devices controlled by the user. Keystead Server stores an account's append-only encrypted record stream and short-lived vault-access exchange messages. It never receives the raw DEK, a vault master password, a local-login credential, or biometric data.

## Product model

One server account has one personal encrypted record stream. There are no team vaults, roles, members, invitations, or persistent server device identities.

The main areas have separate prerequisites:

- **Secrets** opens or creates a local `.kvault` and manages its records.
- **Local login** is visible only after a local vault is open. It can add or remove one optional local unlock method for that vault.
- **Account** configures the server URL and owns account creation, sign-in, refresh, and sign-out. It does not require an open vault.
- **Sync** pushes and pulls the signed-in account's encrypted personal records. It requires both an open vault and a server session.
- **Recovery** restores a new local `.kvault` from a portable backup or from a same-account approval on another device.
- **Backup** creates a portable encrypted backup of the open local vault.
- **Share** creates or redeems a one-off encrypted share through the server.
- **Settings** controls language, automatic locking, browser pairing, configuration location, and local vault-file deletion.

A server outage disables only server-backed actions. Local vault unlock, secrets, local login, settings, and portable-backup restore remain local.

## Local vault and local login

A `.kvault` is an encrypted vault, not a JSON export. Its header contains a random DEK wrapped for its configured local unlock methods. Its records are encrypted and authenticated with that DEK.

Every local vault has a master-password unlock method. Local login is an optional convenience unlock method for the same vault:

- On Windows, the local private key can be protected by Windows Hello.
- If biometric-gated storage is unavailable, the local private key can be encrypted with a separate local-login passphrase.
- Only one local-login credential is maintained. It has no computer name, `deviceId`, server registration, proof key, or server-visible public key.
- It is never used for server sign-in or server reconstruction.

Local login is not a defense against a fully compromised, already signed-in desktop session. It is a convenient replacement for typing the vault master password when the operating-system biometric check or local-login passphrase can be satisfied.

## Password health and quick access

In **Secrets**, use the shield beside Filters to see exposed, weak, reused and expiring login passwords. The expiry filter includes expired logins and the next 14 days. Strength and reuse checks run locally. **Got it** remembers the current exposure warning on this device for this vault and record revision. The health list still shows it. A later edit can trigger another warning.

While Keystead is running, press **Option + Command + K** on macOS or **Ctrl + Alt + K** on Windows. Unlock the vault if prompted. You can also open **Filters → Quick access**. Type to search logins and choose a row with the arrow keys. **Enter** copies the password, **Shift + Enter** copies the username, and **Escape** closes the panel. Keystead tries to clear its clipboard item after 30 seconds or on lock.

On Windows, vault master password fields skip the input method editor (IME). They still accept Unicode through direct keyboard input or paste. Other fields keep their normal input methods.

## Browser autofill (Chrome and Edge)

1. Unlock your vault. In **Settings → Browser autofill**, choose **Set up extension**. Choose **Open Chrome** or **Open Edge** in the setup dialog.
2. If the page does not open, copy the corresponding address (`chrome://extensions/` or `edge://extensions/`) into the browser. Turn on Developer mode, choose **Load unpacked**, and select the folder shown in Keystead. Pin Keystead to your toolbar.
3. Choose **Copy pairing code** in Keystead. Paste the code into the toolbar extension to pair automatically. You can also type it and press Enter.
4. Allow HTTPS site access and reload previously open pages. Click the Keystead icon inside a field and choose an account. This replaces existing entries and leaves submission to you. The saved login must match the HTTPS origin, including the subdomain and port.
5. After a supported registration succeeds, click **Save to Keystead** to add the login to the paired, unlocked vault. An existing login with the same origin and username stays unchanged. If the site redirects to another origin or provides no recognizable success message or sign-out control, use **New login** to open a draft instead.
6. If the paired vault locks, choose **Unlock with Touch ID** or **Unlock with Windows Hello** beside the field and approve the system prompt. Set up **Local login** first. Otherwise unlock in Keystead. Never enter the vault passphrase into the web page.

Press **Alt + Down Arrow** (Option + Down Arrow on Mac) in a login field to open the account chooser. A matching username appears first. Use the arrow keys and Enter to choose a login. On a password-change form marked with current and new password fields, autofill targets the current password only. Choose **Update saved password** to edit the matching login in Keystead. Enter the new password there and save after the site accepts the change. The extension leaves the new password on the page.

On a recognized sign-up form, click the Keystead icon in a password field or press **Alt + Down Arrow** to generate a password locally. Adjust the length (8–64, subject to the fields' limits), character types and allowed symbols. Choose **Fill password** to enter the same password in the confirmation field as well. Keystead leaves the username and submission to you. Saved accounts and password updates stay hidden during sign-up.

When you submit a recognized sign-up form with a password you typed or generated, the paired extension holds the login in memory for up to 90 seconds in that tab and origin. Only clicking **Save to Keystead** sends it to the desktop over the encrypted connection. Dismissing the offer, closing the tab or unpairing discards it.

The one-time code contains a loopback port and a random 32-byte pairing key. It expires two minutes after generation or sooner if the vault locks before pairing, the code is replaced, or the desktop app exits. After 30 seconds Keystead clears the clipboard if it still contains the code.

### Remembered browsers

Pair once for each Chrome or Edge profile. The desktop app must be running. After either side restarts, the extension reconnects when requested. Pairing does not unlock the vault. A grant is bound to the vault file path and fingerprint used during pairing.

Each profile holds one grant at a time. The toolbar shows the device ID and checks the connection without opening the vault. **Paired · Connected** means the app responded to an authenticated request. **Paired · Offline** means this browser still holds its pairing but could not reach the paired app. To switch, choose **Unpair**, confirm, then paste a fresh code. When Keystead is reachable the browser also revokes its desktop authorization, even with the vault locked. If the desktop is offline, remove the old device ID from Keystead settings when you return. In **Settings → Browser autofill**, use **Revoke** to remove authorizations you no longer use. Match the short identifier in the extension icon’s tooltip to the desktop list. Revocation closes the local listener and removes the saved authorization. A revoked browser must obtain a new code. Clearing extension storage or removing the extension also requires a new code.

The extension stores the local port, short identifier and a non-extractable AES-GCM CryptoKey in extension-origin IndexedDB. Non-extractable restricts Web Crypto exports and does not guarantee hardware protection of the browser profile. The desktop protects the grant with macOS Keychain, Windows user-scoped DPAPI or Linux Secret Service (requires `/usr/bin/secret-tool`). Pairing fails if protected storage is unavailable. Grant files in `browser-pairings` are empty markers on macOS and Linux and protected blobs on Windows. No vault passphrase or unlock key is saved in the grant. A new random value binds encrypted requests to each listener lifetime.

If you see **Paired · Offline**, open Keystead and find the matching device in **Settings → Browser autofill**. Choose **Retry** to restore a saved pairing after a busy port or denied access. In a macOS Keychain prompt, use your login keychain password (usually your Mac login password). Your vault passphrase is only for Keystead. Check the connection again with **Retry** in the toolbar. You only need a new code if the authorization has been removed or can no longer be recovered.

For the first upgrade from the session-only extension (1.2 or earlier), use **Set up extension** to update files, click **Reload** on the browser’s extensions page, pair once and refresh your login tabs. Later desktop updates refresh older copies of the bundled extension in the managed folder on startup. Choose **Reload extension** in the toolbar popup when prompted, or **Reload** for Keystead on the extensions page. Refresh existing login tabs. Keep the same extension and browser profile to retain the pairing.

## Personal-record synchronization

The server stores one encrypted record event stream per account. Events are append-only during normal synchronization. It does not store a vault header and cannot verify which DEK produced an event.

The client therefore validates every downloaded event locally against the open vault's DEK. Authentic events are imported. Events that fail authentication or do not belong to the open vault are ignored and reported to the user. Deletions are synchronized as authenticated tombstone events.

While the vault is open, signed in and online, Keystead checks for remote changes in the background every two minutes. A link in the status bar opens Sync when downloads or issues need review. Routine comparisons stay silent and preserve your selection policy. Opening Sync refreshes the comparison. Use **Review downloads** to inspect server changes and apply selected versions. Private fields are masked by default. Select local records in the main list to upload them. Uploading is idempotent and sends only the selected current encrypted records; it does not advance a global cursor past unselected records.

Expand a record and choose **Remove server copy** to delete its server history. After confirmation, the server physically removes all stored events for that record ID while leaving the local vault unchanged. This privacy operation is different from a synchronized tombstone: another client that still has the record can upload it again, and the server retains a redacted purge audit event.

Different devices can synchronize the same account only after they possess the same DEK. Server-assisted reconstruction supplies that DEK without revealing it to the server.

## Restore from Keystead Server

Server restore is independent from local login and biometrics.

On each server sign-in, the client creates a new memory-only asymmetric exchange key pair and a random request UUID. It uploads only the UUID and public key. The displayed fingerprint binds both values.

On the new device:

1. Configure the server URL and sign in to the account.
2. Open **Recovery → Keystead Server** and keep the access request available.
3. Compare the request fingerprint with an existing device through an independent channel.

On an existing device with the same account and the correct local vault open:

1. Open **Recovery → Approve another device**.
2. Select the pending request and compare its fingerprint.
3. Approve it. The client encrypts the open vault's DEK to the request's ephemeral public key and uploads the encrypted package. It also pushes the current encrypted record snapshot.

Back on the new device, choose a new `.kvault` location and a new local master password. The client downloads and decrypts the DEK package only in memory, reconstructs the local vault, downloads the encrypted records, validates each record with that DEK, and stores only authentic records. The ephemeral private key is destroyed when the session ends.

The server cannot approve a request, decrypt the DEK package, or reconstruct the vault by itself. If no existing device has the correct DEK and no portable backup exists, the encrypted server records cannot be recovered.

## Portable backup

A portable `.ksbackup` is a password-protected complete backup of one vault. Restore first asks for the backup file and a new `.kvault` target. It never silently overwrites an existing target. The backup password decrypts the backup, and a new local master password protects the restored local vault.

Portable backups contain sensitive encrypted material. Use an independent strong password and keep the backup separately from the computer.

## Build and run

Requirements:

- JDK 25 to run Gradle. Kotlin bytecode is explicitly targeted to JVM 24 because the current Kotlin compiler does not yet expose a JVM 25 target; this avoids the implicit-fallback warning while remaining runnable on JDK 25.
- Keystead Core `0.5.4`, resolved automatically from Maven Central.
- Keystead Server only for connected features.

On macOS/Linux, run `./gradlew test` for tests or replace `test` with `run`.

Run the client:

```powershell
cd D:\IdeaProjects\keystead-client
.\gradlew.bat run --no-daemon
```

For two isolated test windows, set `KEYSTEAD_CLIENT_HOME` to a different directory before starting each process. This changes only client settings, local-login metadata, refresh-token storage, and the default vault path for that process.

Run tests:

```powershell
.\gradlew.bat test --no-daemon
```

On Windows, Keystead defaults to OpenGL to keep the window sharp at fractional
display scales. An explicit `SKIKO_RENDER_API` or `-Dskiko.renderApi` still takes
precedence.

Right-clicking the Windows tray icon opens a native Win32 menu. Windows draws the
localized labels and shows the Quick Access shortcut only when registration
succeeds. Lock is disabled while the vault is locked. `WindowsTrayTest` checks
the native commands, labels and enabled states in both languages. It also checks
the Chinese font fallback used by AWT with the packaged runtime modules.

Run the opt-in two-client end-to-end test against a real server:

```powershell
$env:KEYSTEAD_LIVE_TEST_URL='http://localhost:8080'
.\gradlew.bat test --tests top.focess.keystead.client.LiveTwoClientVaultFlowTest --no-daemon
```

That test creates two independent account sessions and two different local vault files. The first session approves the second session's ephemeral request, and the second session must reconstruct the same DEK and decrypt a synchronized record.

The protobuf runtime is a transitive dependency of Google Tink's key serialization; Keystead does not use protobuf as its client/server protocol. The `sun.misc.Unsafe` warning on newer JDKs comes from that dependency. Removing protobuf without replacing Tink would remove part of the cryptographic implementation, so the supported mitigation is to use the supported JDK and keep Tink/protobuf updated.

### macOS Keychain helper

Local builds compile the helper from source by default. On Apple Silicon the release workflow sets `KEYSTEAD_MAC_HELPER=release` to reuse the exact ad-hoc signed helper from v1.2.1 while its Swift source and embedded plist match. For an offline build, set the variable to the path of that same helper. [The packaging script](scripts/prepare-mac-helper.sh) checks the pinned SHA-256 hashes and signature before replacing the output.

Changing either input builds a new helper and may cause macOS to request Keychain access again. When changing the helper or its build flags, review the pins and use a verified release as the next baseline.

## Security limits

- Compose text fields use managed JVM strings while values are visible, so perfect erasure cannot be guaranteed.
- Clipboard clearing is best effort and cannot control operating-system clipboard history.
- Biometric protection cannot make a compromised live desktop process trustworthy.
- Server availability cannot replace possession of the correct DEK.
- Deleting the last usable local vault and portable backup can permanently lose access to the encrypted server records.

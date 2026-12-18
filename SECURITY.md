# Security Policy

DotGhostBoard for Android is alpha software and hasn't had an independent security review. Don't rely on it for real secrets yet.

Report vulnerabilities privately to **kareem209907@gmail.com**, using synthetic data only. Include the app version, build flavor, phone model, Android version, and steps to reproduce.

## Supported versions

Only the latest release receives security fixes. During the alpha, that's the newest `1.0.0-alpha` build.

## What it protects against

A lost or stolen locked phone, other apps reading stored data, Android and cloud backups, and anyone on the local network.

## What it can't protect against

A compromised OS or root malware, someone watching the password being typed, and data while the app is unlocked. A copied value is visible to whichever app or keyboard Android lets read the clipboard.

## Storage

- A random RootKey is wrapped by the password (Argon2id), the Recovery Key, and optionally a biometric Android Keystore key.
- The database uses SQLCipher, and each Vault record is also encrypted with AES-256-GCM and bound to its ID.
- While locked, new items are sealed to an X25519 public key, so the locked app can add to the queue but can't read it.
- Uninstalling erases the Vault and its keys. Only a `.vault` backup survives that.
- Attempt delays and the 7-day password rule are app policy, not cryptography. Someone able to edit the app's private files could reset them.

## What the keyboard reads

The keyboard doesn't log keystrokes, keep a dictionary, or learn words.

It does read two things, in order to offer saving a password:

- **Password fields:** the field's content. PINs under 8 digits, fields that request private input, and this app's own fields are excluded.
- **The clipboard:** new copied text while it's the active keyboard.

Text that may be a password stays in memory only, and is forgotten if declined, after 5 minutes, or when the screen turns off. It's stored only if the user taps Save. If the keyboard has closed, the question appears as a local notification, which contains the app's name but never the password and is hidden on the lock screen. Password offers are off until you turn them on in Settings, and clipboard capture can be turned off there too.

## Other permissions

- **Camera:** used only while the reminder QR scanner is open. Frames are decoded in memory and never saved.
- **Notifications:** password offers when the keyboard has closed, and token expiry reminders. Neither contains a secret.
- **Start at boot:** reschedules expiry reminders after a restart. Reminder IDs and dates are stored unencrypted in the app's private settings, so the reminders work while the Vault is locked.

## Network

The `offline` build has no network permission, which `scripts/check-offline-permissions.sh` verifies. The `full` build currently behaves the same. From v1.2.0 it gains a network permission for LAN sync, and Android grants that to the whole app, including the keyboard. Anyone who wants a keyboard that can't reach a network should use `offline`.

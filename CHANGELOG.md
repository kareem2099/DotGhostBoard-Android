# Changelog

All notable changes to DotGhostBoard for Android are documented here.

Format based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/).
Versioning follows [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

## [1.0.0-alpha01]

First alpha. Covers the v1.0.0 "Wraith" and v1.1.0 "Banshee" roadmap milestones.

### Added

- **Vault:** secrets in five categories, 3 previous values per secret, expiry dates, a password generator with a strength meter, and import of 2FA backup codes from `.txt` files.
- **Locking:** master password with a 12-character minimum, attempt delays, optional fingerprint unlock through Android Keystore, and auto-lock on screen off, idle, and background.
- **Recovery Kit:** a written-down key that restores access after a forgotten password. It must be confirmed before it replaces the previous kit.
- **Encrypted storage:** SQLCipher database, with each Vault record also encrypted with AES-256-GCM and bound to its ID.
- **Backups:** `.vault` export and import, compatible with DotGhostBoard for Linux, including legacy v1 files.
- **Clipboard history:** encrypted history with pins, search, automatic tags, a retention limit, and sending items to the Vault.
- **Keyboard:** English, Arabic, number, symbol, and developer layouts; long-press alternates; word delete and cursor gestures; a clip strip; Vault search and insert; password generation; and opt-in password save offers.
- **Capture routes:** the keyboard, Share, the Quick Settings tile, and opening the app.
- **Sealed capture:** copies made while locked are sealed to a public key and open after the next unlock.
- **Notifications:** password offers when the keyboard has closed, without the password, and hidden on the lock screen.
- **Token reminders:** for tokens in the phone Vault, and for laptop tokens through a QR code from DotGhostBoard for Linux.
- **Interface:** the Ghost Dark theme from the Linux app, in English and Arabic with right-to-left layout.
- **Build:** `offline` and `full` flavors, an automatic check that `offline` has no network permission, and Gradle dependency verification.

### Security

- Screenshots, screen recording, and the recents preview are blocked in the app and while the keyboard shows private content.
- Vault secrets are typed straight into fields and never put on the clipboard. Inserting one into a field that isn't a password field takes a second tap.
- Secret detector and tags are tested against vectors generated from the Linux code, on both the JVM and Android's regex engine.

### Known limitations

- No independent security review yet.
- Live sync with the Linux app isn't available yet. It's planned for v1.2.0.
- Clipboard clearing after 30 seconds is best effort, because Android may stop the app first.

[Unreleased]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-alpha01...HEAD
[1.0.0-alpha01]: https://github.com/kareem2099/DotGhostBoard-Android/releases/tag/v1.0.0-alpha01

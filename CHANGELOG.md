# Changelog

All notable changes to DotGhostBoard for Android are documented here.

Format based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/).
Versioning follows [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

## [1.0.0-beta01]

Visual redesign and Google Play testing release readiness.

### Changed

- **Visual overhaul:** replaced system emojis across the app shell, History, Vault, Settings, Lock, and Token Reminders screens with custom Ghost Dark vector icons (`GhostIcons`), elevated dark cards, segmented History/Vault tabs, and a 4-segment password strength meter.
- **Token reminders & QR scanner:** redesigned `ReminderActivity` to match the Ghost Dark theme with grouped cards, proper navigation bar, edge-to-edge dark system bars, and recents screenshot blocking; added a status-bar-aware close button and recents screenshot blocking to `ReminderScannerActivity`.
- **Keyboard offer strip:** tightened spacing and label width in `GhostKeyboardView` so Save, Not now, and Never here all fit cleanly on narrow screens without clipping, and aligned the keyboard palette with the updated Ghost Dark theme.
- **UX polish:** added IME Next/Done actions on password and recovery forms, upfront password length helper text, instant copied confirmation on History clip cards, color-coded expiry badges, bottom list padding clear of the FAB, and lifecycle-aware notification status refresh in Settings.

### Fixed

- **Android 13+ themed icon & Quick Settings tile:** added an `evenOdd` cutout `ic_launcher_monochrome` drawable for adaptive monochrome icons and switched `CaptureTileService` to `ic_stat_ghost` so the ghost's eyes remain visible.
- **System bar contrast:** forced dark `SystemBarStyle` in `enableEdgeToEdge` so status and navigation bar icons stay legible when the device is in Light Mode.
- **Play release packaging:** bumped `versionCode` to `2` (`1.0.0-beta01`) and enabled `SYMBOL_TABLE` native debug symbols in release builds.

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

[Unreleased]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-beta01...HEAD
[1.0.0-beta01]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-alpha01...v1.0.0-beta01
[1.0.0-alpha01]: https://github.com/kareem2099/DotGhostBoard-Android/releases/tag/v1.0.0-alpha01

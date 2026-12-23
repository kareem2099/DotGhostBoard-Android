# Changelog

All notable changes to DotGhostBoard for Android are documented here.

Format based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/).
Versioning follows [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

### Added

- **Saved images, like Gboard's clipboard.** Turn on "Save copied images" in Settings, and
  images you copy are kept for the keyboard's 🖼 Images panel. Tap one to insert it into the
  app you're typing in, or, where the app doesn't take images, to copy it for pasting. Hold
  one to pin or delete it. You can also add images from the photo picker, which needs no
  access to your photo library.
  - Each image and its thumbnail are sealed to the capture key, like text copied while
    locked: an image can be saved while the app is locked, but opened only once unlocked.
  - The newest 50 images are kept (150 MB at most), plus any you pin. Images over 10 MB,
    copies an app marks as sensitive, and images from password and private fields are
    never kept. Repeats of the same image are kept once.
  - An inserted image is decrypted to a temporary file that only the receiving app may
    read, and removed after 10 minutes.
  - Saved images stay on the phone and aren't part of backups. Screenshots skip the panel.

## [1.0.0-beta04]

More languages, and a keyboard that stays out of your way.

### Added

- Russian (ЙЦУКЕН), French (AZERTY) and German (QWERTZ) keyboards. Hold a letter for its
  accented forms: é è ê on E, ç on C, ß on S, ё on Е, ъ on Ь.
- Choose your keyboard languages in Settings. The language key switches between the ones you
  choose, and goes away if you choose only one. English and Arabic are on by default.

### Changed

- The globe key next to the spacebar is gone, and the spacebar takes its place. It was easy
  to hit by mistake. Hold the spacebar to switch to another keyboard.
- The keyboard is listed once in Android's settings and keyboard menu, not once for Arabic
  and once for English. Switch between them with the keyboard's own language key.

### Fixed

- Importing 2FA accounts from a file failed with "couldn't read the file" on Android 10, 11
  and 12.

## [1.0.0-beta03]

A faster keyboard for fast typists.

### Changed

- **Faster keyboard for fast typists.** The key grid handles every touch itself: a tap in the gap between two keys types the closer one, a finger that slides a little still types its key, and a second finger can come down before the first lifts, with the keys typed in the order they were pressed (holding Shift while tapping a letter gives a capital). A preview bubble shows the pressed letter, except in password and private fields.
- The keyboard no longer rebuilds its clip row or re-applies its window flags after every key, which made fast typing stutter.
- Dragging the spacebar to move the cursor starts after a slightly longer drag (18dp), so a quick tap on space isn't mistaken for a drag.

## [1.0.0-beta02]

Offline Disaster Recovery Architecture — survives lost/stolen phones and accidental uninstalls with zero network permissions.

### Added

- **Built-in authenticator (2FA codes).** A new **2FA** tab shows each account's live code with a countdown ring; it turns red in the last 5 seconds and shows the next code. Tap a code to copy it; it is cleared from the clipboard after 30 seconds. Same format and behavior as DotGhostBoard for Linux 2.2.0.
  - **Add accounts** by scanning a site's QR code with the camera (frames are read in memory only), or by typing the secret key. Time-based, counter-based and **Steam Guard** accounts; SHA-1/256/512, 6–10 digits, any period.
  - **Move from other apps:** Google Authenticator transfer QR codes (all codes of a multi-code export), Aegis exports (plain or password-protected), 2FAS backups (plain or encrypted), Bitwarden JSON, Steam Desktop Authenticator `.maFile`, and text files of `otpauth://` links. Every source ends on a review list, and accounts already here are skipped.
  - **Encrypted export** of every account in Aegis's encrypted format, readable by Aegis, 2FAS and DotGhostBoard for Linux.
  - **Favorites:** pin accounts to the top of the 2FA tab.
  - **2FA coverage check:** a banner lists sites with a saved password but no 2FA, and each card shows whether the site's password and backup codes are in the Vault.
  - **Master password before secrets leave the app:** sending to a computer, exporting, or showing an account's QR code asks for the master password again (not again for 2 minutes; three wrong passwords lock the app).
- **Codes in the keyboard.** The keyboard's Vault panel types a 2FA account's current code, never its setup link, straight into the field without the clipboard. In fields that look like a sign-in code field, 2FA accounts are listed first.
- **QR bridge with DotGhostBoard for Linux, no network.** **2FA → Scan QR** reads the codes the computer shows under **Send to phone**, then asks for the 10-character transfer code. **2FA → ⋯ → Send to computer** shows the transfer code, then QR codes the computer's webcam reads. Transfers are encrypted with the transfer code (scrypt + AES-256-GCM), which is never inside the QR codes, and expire after 10 minutes. The app still has no internet permission.
- **Dual-unlock Disaster Recovery `.vault` (`DGBR` v1):** envelope-encrypted backup reusing the device's authenticated `KeySlots` (Master Password + Recovery Kit) with a per-file HKDF salt (`HKDF(RootKey, file_salt)`). Writes in milliseconds with zero cached passwords, and decrypts on any fresh device with **either** the Master Password **or** the Recovery Kit, while preserving 100% backward compatibility with Linux `.vault` v1 & v2 (`DGBV`).
- **Auto-Backup Mirror Folder (Android SAF):** select any folder on the phone, a USB-C flash drive, SD card, or Syncthing directory once via `OpenDocumentTree`; DotGhostBoard automatically maintains an encrypted `dotghostboard-auto.vault` mirror whenever Vault secrets or pinned clips change — with zero network or legacy storage permissions.
- **Pinned Clipboard History in backups:** optionally include pinned clips alongside Vault secrets in Disaster Recovery `.vault` exports and auto-mirrors.
- **Restore on First Launch (`RestoreBackupScreen`):** restore a `.vault` backup (from phone, USB drive, or DotGhostBoard Linux) straight from the initial Setup screen using a passphrase, Master Password, Recovery Key, or scanned Recovery QR.
- **Printable Emergency Recovery Sheet (PDF + QR) & QR Scanner:** generate an ink-friendly A4 PDF containing the numbered 9-group Recovery Key and high-EC `DGBK1:` QR code (`EmergencyKitPdf`), and scan it in memory (`RecoveryScannerActivity`) to recover a forgotten password or restore a backup.
- **Shamir's Secret Sharing (`2-of-3 Guardian Shards` over `GF(256)`):** split the 160-bit Recovery Key mathematically into 3 independent QR pages (`DGBS1:1..3`). Any single shard reveals zero bits; any 2 shards reconstruct the Recovery Key locally in memory to unlock a forgotten Vault or `DGBR` backup.
- **Rolling Snapshot & Cryptographic Integrity Verification:** preserves `dotghostboard-prev.vault` before updating `dotghostboard-auto.vault`, displays a short `SHA-256` verification fingerprint, and provides an in-memory **Verify integrity** check authenticating the full AES-256-GCM payload from the mirror folder.
- **Anti-theft Auto-Wipe (opt-in):** optional setting to erase the local Vault and keys after 10 consecutive wrong password attempts while leaving external `.vault` backups untouched.
- **Local Security & Intrusion Audit Log:** privacy-safe timestamped ring buffer of unlocks, failed intrusion attempts (with unseen-failure alert banner), key rotations, and backup sync/verify events.
- **Backup Health status banner:** real-time status indicator in Settings (Auto-backup synced, up to date, unsaved changes, USB/folder unavailable, or never backed up).

### Changed

- 2FA accounts live in their own tab and no longer appear in the Vault list.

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

[Unreleased]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-beta04...HEAD
[1.0.0-beta04]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-beta03...v1.0.0-beta04
[1.0.0-beta03]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-beta02...v1.0.0-beta03
[1.0.0-beta02]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-beta01...v1.0.0-beta02
[1.0.0-beta01]: https://github.com/kareem2099/DotGhostBoard-Android/compare/v1.0.0-alpha01...v1.0.0-beta01
[1.0.0-alpha01]: https://github.com/kareem2099/DotGhostBoard-Android/releases/tag/v1.0.0-alpha01

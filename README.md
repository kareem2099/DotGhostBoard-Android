# 👻 DotGhostBoard for Android

> **Clipboard, Vault & 2FA** for Android, with a privacy keyboard. Encrypted and offline. Part of the [**DotSuite**](https://dotsuite.dev/en) toolkit, and the companion to [DotGhostBoard for Linux](https://dotsuite.dev/en/product/dotghostboard). **[Product page](https://dotsuite.dev/en/product/dotghostboard-android)**

[![Ecosystem - DotSuite](https://img.shields.io/badge/Ecosystem-DotSuite-00b4d8?style=flat-square&labelColor=333333)](https://dotsuite.dev/en)
![Version](https://img.shields.io/badge/version-1.0.0--beta04-238636?style=flat-square&labelColor=0f0f0f)
![Status](https://img.shields.io/badge/status-beta-00b4d8?style=flat-square&labelColor=0f0f0f)
![Kotlin](https://img.shields.io/badge/Kotlin-2.3-238636?style=flat-square&labelColor=0f0f0f)
![Android](https://img.shields.io/badge/Android-10%2B-238636?style=flat-square&labelColor=0f0f0f)
![Offline](https://img.shields.io/badge/offline%20build-no%20network%20permission-238636?style=flat-square&labelColor=0f0f0f)
![License](https://img.shields.io/badge/license-Apache--2.0-238636?style=flat-square&labelColor=0f0f0f)

> [!WARNING]
> **Beta software.** The app works end to end and is preparing for Google Play testing, but it hasn't had an independent security review yet. Keep a `.vault` backup for real secrets. See [SECURITY.md](SECURITY.md).

---

## Contents

- [What it is](#what-it-is)
- [Screenshots](#screenshots)
- [Features](#features)
- [How your data is protected](#how-your-data-is-protected)
- [Permissions](#permissions)
- [Working with the Linux app](#working-with-the-linux-app)
- [Install](#install)
- [Build from source](#build-from-source)
- [Tests](#tests)
- [Project structure](#project-structure)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)

---

## What it is

DotGhostBoard keeps what you copy, and the passwords and tokens you choose to keep, in an encrypted store on your phone. There's no account, no server, and no analytics. The `offline` build has no network permission at all, so it can't send anything anywhere.

It has three parts:

- **History:** text you copy, encrypted at rest, with search, pins, and automatic tags.
- **Vault:** passwords, API tokens, keys, and notes, each encrypted individually.
- **Keyboard:** an optional input method that captures copies, fills secrets without the clipboard, and offers to save passwords you type. Nothing is saved without your answer.

The interface follows the Linux app's dark Ghost theme, in English and Arabic with full right-to-left layout.

### Screenshots

Taken from the automated UI tests, with made-up data.

| History | Vault item | Add a secret |
|---|---|---|
| <img src="docs/assets/history.png" width="260" alt="Clipboard history with pinned and tagged items"> | <img src="docs/assets/vault-detail.png" width="260" alt="A Vault item with its value masked"> | <img src="docs/assets/vault-editor.png" width="260" alt="Adding a secret with categories and the password generator"> |

| Setup | Settings | Arabic |
|---|---|---|
| <img src="docs/assets/setup.png" width="260" alt="Creating the Vault password"> | <img src="docs/assets/settings.png" width="260" alt="Security, keyboard and capture settings"> | <img src="docs/assets/history-arabic.png" width="260" alt="History in Arabic with right-to-left layout"> |

**Keyboard**

| English, with clips | Arabic |
|---|---|
| <img src="docs/assets/keyboard-english.png" width="380" alt="English keyboard with the clip strip"> | <img src="docs/assets/keyboard-arabic.png" width="380" alt="Arabic keyboard"> |

| Vault search | Password offer |
|---|---|
| <img src="docs/assets/keyboard-vault.png" width="380" alt="Searching the Vault from the keyboard"> | <img src="docs/assets/keyboard-offer.png" width="380" alt="Save password question above the symbols page"> |

---

## Features

### 🔐 Vault

- Add, edit, delete, and search secrets, grouped as Generic, Password, API Token, Private Key, or Secure Note.
- The last 3 previous values of each secret are kept and can be revealed or copied.
- Optional expiry dates, with expired and days-left labels.
- Password generator with length, character-group choices, and a strength meter.
- Values stay masked until tapped. Copies are marked sensitive, and the app tries to clear them after 30 seconds.
- Import 2FA backup codes from a `.txt` file. Detected codes are shown for review before saving.
- **`.vault` backups** that open on both Android and Linux: export with your own passphrase, import with duplicate detection.

### 🔑 2FA authenticator

- A **2FA** tab with each account's live code, a countdown ring, and the next code in the last 5 seconds. Tap to copy; the copy is cleared after 30 seconds.
- Add accounts by scanning a site's QR code or typing the key. Time-based, counter-based and **Steam Guard** accounts.
- Import from Google Authenticator transfer QR codes, Aegis, 2FAS (plain or encrypted), Bitwarden, Steam `.maFile`, and text files of `otpauth://` links. Everything is reviewed before saving, and duplicates are skipped.
- Encrypted export in Aegis's format, favorites pinned to the top, and a coverage check for sites with a saved password but no 2FA.
- Exporting, sending to a computer, or showing an account's QR code asks for your master password again.

### 📋 Clipboard history

- Encrypted history with pins, search, and automatic `#link`, `#email`, `#ip`, `#path`, `#hash`, `#json`, and `#code` tags, using the same rules as the Linux app.
- Send any item to the Vault in one step.
- Choose how many items to keep. Clearing history also compacts the database so old pages don't linger.
- Text the secret detector flags never enters history. You're asked whether to save it to the Vault instead.

### ⌨️ Keyboard

- English and Arabic layouts, numbers, symbols, and a developer page with Esc, Tab, arrow, Home, and End keys.
- Long-press letters for numbers, symbols, and Arabic letter forms.
- Swipe on Delete to remove a word, and drag on the space bar to move the cursor.
- A strip above the keys with recent clips. Tap one to paste it.
- **Vault from the keyboard:** search and insert a secret straight into the field, without the clipboard. Matches for the current app are listed first. Inserting a secret into a field that isn't a password field takes a second tap.
- **2FA codes:** a 2FA account types its current code, never its setup link. In fields that look like a sign-in code field, 2FA accounts are listed first.
- **Generate:** in a password field, creates a strong password, types it, and saves it to the Vault.
- **Password offers (off by default):** in password fields, offers to save what you typed. If the keyboard has closed, the question appears as a notification that never shows the password. You can choose "Never here" per app.
- No dictionary, no learning, and no keystroke log. Password and private fields get no key-press highlights, and numeric password pads are shuffled.
- The language follows Android's input method menu, and the 🌐 key opens that menu instead of switching away.

### 📥 Capture without the keyboard

Android only lets the active keyboard or the app on screen read the clipboard. When DotGhostBoard isn't your keyboard, you can still capture with:

- **Share** from any app.
- The **Save clipboard** Quick Settings tile.
- **Opening the app**, which checks the current clipboard.

### 🔒 Locking

- A master password of at least 12 characters, with optional fingerprint unlock.
- Locks when the screen turns off, after 5 minutes without touch, and after 1 minute in the background.
- Your password is still required after a restart and every 7 days.
- A **Recovery Kit**, a key you write down, restores access if you forget the password. You must prove you wrote it down before it's accepted.
- Copies made while locked are sealed and appear after the next unlock.
- Screenshots, screen recording, and the recents preview are blocked.

### ⏰ Token reminders

- Notifications 24 hours before an API token in your Vault expires, and when it does.
- **Laptop reminders:** scan the reminder QR that DotGhostBoard for Linux shows for a token, and your phone reminds you before it expires.

---

## How your data is protected

```mermaid
flowchart TD
    P["Master password"] -->|Argon2id, 64 MiB| PK["Password key"]
    R["Recovery Key"] -->|HKDF| RK["Recovery key"]
    B["Fingerprint"] -->|Android Keystore| BK["Biometric key"]
    PK -->|unwraps| ROOT["RootKey, random 256-bit"]
    RK -->|unwraps| ROOT
    BK -->|unwraps| ROOT
    ROOT -->|HKDF| DB["Database key: SQLCipher"]
    ROOT -->|HKDF| VK["Vault key: AES-256-GCM per record"]
    ROOT -->|HKDF| CK["Capture key: X25519 sealed queue"]
```

- **One random RootKey** protects everything. The password, Recovery Key, and fingerprint each only unlock it.
- **The database** is encrypted with SQLCipher, and every Vault record is additionally encrypted with AES-256-GCM and bound to its own ID.
- **Fingerprint unlock** uses a Keystore key that needs a strong biometric for each use and is destroyed when a new fingerprint is added.
- **Captures while locked** are sealed to a public key. The locked app can add to the queue but can't read it.
- **Backups** use the same `.vault` format as the Linux app: AES-256-GCM with Argon2id.
- **Uninstalling erases everything**, including the Recovery Kit's ability to help. Only a `.vault` backup survives.

Full details, including what the app can't protect against, are in [SECURITY.md](SECURITY.md).

---

## Permissions

| Permission | Used for |
|---|---|
| Biometric | Optional fingerprint unlock. |
| Notifications | Password offers when the keyboard has closed, and token reminders. Neither contains a secret. |
| Camera | Only while scanning a QR code: a 2FA account, a transfer from the Linux app, a recovery sheet, or a laptop reminder. Frames are decoded in memory and never saved. |
| Run at startup | Rescheduling token reminders after a restart. |
| **Internet** | **None.** The `offline` build has no network permission, checked on every build by `scripts/check-offline-permissions.sh`. |

---

## Working with the Linux app

| Feature | How |
|---|---|
| Vault backups | Export `.vault` on either side and import on the other. |
| Token reminders | On Linux, choose **Remind me on my phone** for a token, then scan the QR on Android. |
| 2FA accounts | On Linux, **2FA → ⋯ → Send to phone**, then **Scan QR** on Android and type the transfer code. The other way, **2FA → ⋯ → Send to computer** on Android and **Receive from phone** on Linux, which uses the webcam. No network; encrypted with the transfer code ([format](https://github.com/kareem2099/DotGhostBoard/blob/main/docs/mobile/qr-bridge.md)). |
| Same detection rules | The secret detector and tags are checked against vectors generated from the Linux code. |

Live sync between the two is planned for v1.2.0.

---

## Install

Signed releases will be published on GitHub, then on F-Droid and Google Play. Until then, build from source.

---

## Build from source

**Requirements:** JDK 21 and the Android SDK, with platform 36.

```bash
git clone https://github.com/kareem2099/DotGhostBoard-Android.git
```

```bash
cd DotGhostBoard-Android
```

```bash
./gradlew assembleOfflineRelease
```

| Flavor | Network |
|---|---|
| `offline` | No network permission. |
| `full` | Same as `offline` today. Gains a network permission for LAN sync in v1.2.0. |

To install a debug build on a connected phone:

```bash
./gradlew installOfflineDebug
```

Release signing reads credentials from outside the checkout. See [docs/play-offline-release.md](docs/play-offline-release.md).

Dependencies are verified against `gradle/verification-metadata.xml`. After changing a dependency, regenerate it with `./gradlew --write-verification-metadata sha256` followed by the build tasks.

---

## Tests

Unit tests run on any computer:

```bash
./gradlew :core:crypto:test :core:clipboard:test :feature:keyboard:testDebugUnitTest :feature:vault:testDebugUnitTest
```

Device tests run each test in its own process, because some phones freeze background test processes. They use separate test apps, so an installed copy keeps its data, and they drive the screen for a few minutes:

```bash
bash scripts/run-device-tests.sh
```

Biometric prompts, the real file picker, auto-lock, and clipboard clearing need a person to test.

---

## Project structure

| Module | Purpose |
|---|---|
| `:core:crypto` | Key hierarchy, Recovery Key, sealed box, record encryption, and `.vault` import/export. Plain JVM. |
| `:core:clipboard` | Secret detector, tagger, and capture rules, kept in step with the Linux app through shared vectors. Plain JVM. |
| `:core:data` | SQLCipher storage, Keystore biometrics, unlock sessions, and the capture queue. |
| `:core:ui` | The Ghost Dark theme and shared components. |
| `:feature:lock` | Setup, unlock, recovery, and Recovery Kit screens. |
| `:feature:vault` | Vault, password generator, settings, and backup screens. |
| `:feature:history` | Clipboard history screen. |
| `:feature:keyboard` | The keyboard, its clip strip, Vault panel, and password offers. |
| `:app` | Application, auto-lock, Share and Quick Settings capture, reminders, and navigation. |

**Shared test vectors:** `core/crypto/src/test/resources/vectors/` and `core/clipboard/src/test/resources/vectors/` are copies of `tests/vectors/` from the Linux repository, generated by its `scripts/generate_test_vectors.py`. Never edit them by hand. Change the generator, then copy the result here, so a format difference fails tests on both sides.

---

## Roadmap

| Version | Codename | Status | Goal |
|---|---|---|---|
| v1.0.0 | Wraith | 🧪 Alpha | Vault, biometrics, Recovery Kit, `.vault` backups |
| v1.1.0 | Banshee | 🧪 Alpha | Keyboard, history, sealed capture, password offers |
| v1.2.0 | Tether | Planned | QR pairing and LAN sync with the Linux app |
| v1.3.0 | Seal | Planned | Passkey 2FA, security review, store release |
| v2.x | — | Planned | Optional zero-knowledge relay, Vault sync, Autofill |

Design notes are in the Linux repository: [desktop changes for Android](https://github.com/kareem2099/DotGhostBoard/blob/main/docs/mobile/desktop-changes.md) and the [QR bridge format](https://github.com/kareem2099/DotGhostBoard/blob/main/docs/mobile/qr-bridge.md).

---

## Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first, and report security issues privately as described in [SECURITY.md](SECURITY.md).

---

## License

Apache 2.0. See [LICENSE](LICENSE).

---

## Part of DotSuite

DotGhostBoard is one tool in **[DotSuite](https://dotsuite.dev/en)**, a collection of private, lightweight productivity tools.

> DotEnv · DotCommand · DotSense · DotFetch · DotShare · DotScramble · **DotGhostBoard**

🌐 [Product page](https://dotsuite.dev/en/product/dotghostboard-android) · [DotGhostBoard for Linux](https://dotsuite.dev/en/product/dotghostboard) · [Privacy policy](https://dotsuite.dev/en/dotghostboard/privacy) · [Terms](https://dotsuite.dev/en/dotghostboard/terms)

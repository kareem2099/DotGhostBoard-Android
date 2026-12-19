# Google Play submission for DotGhostBoard Offline

Package `dev.dotsuite.ghostboard`. Current release target: `1.0.0-beta01` (`versionCode = 2`).
Use the Android App Bundle produced by `:app:bundleOfflineRelease` (`app/build/outputs/bundle/offlineRelease/app-offline-release.aab`). Verify the upload signature with `jarsigner -verify` and compare its signer certificate with the public upload certificate registered for this app. Increment `versionCode` for each subsequent upload.

For full English & Arabic store descriptions, release notes, graphics paths, and the Play Console checklist, see [play-store-listing.md](play-store-listing.md).

## Upload credentials

Gradle reads the private upload configuration from `~/.config/dotghostboard-play/upload.properties` or the file named by `DGB_UPLOAD_PROPERTIES`. The configuration names a keystore relative to the properties file and specifies its alias and passwords. Back up the entire private directory in encrypted storage. The PEM certificate is public. Only the signed AAB and, if requested during Play App Signing setup, the public certificate go to Play Console.

## App content for this offline build

| Play Console field | Draft answer |
|---|---|
| Privacy policy | https://dotsuite.dev/en/dotghostboard/privacy |
| Data collected or shared | No. Clipboard, keyboard input, QR frames, recovery codes and reminders are processed on the device. There is no network permission, ads or analytics SDK. An encrypted backup is exported only to a user-selected destination. |
| Account creation | No app account. A local master password protects the on-device Vault. |
| Ads | No. |
| App access for reviewers | Create a local Vault, choose a password and confirm the recovery kit as shown. Unlock with that password. Enable the optional IME in Android settings to review the keyboard. In Vault settings enable password offers to review that feature. No external credentials or subscription are required. |

Open the policy URL in a signed-out browser after deploying the website. Confirm its contents and the declaration against the final offline build in Play Console before submitting. Store listing, content rating and audience answers belong to the publisher.

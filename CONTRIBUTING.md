# Contributing to DotGhostBoard for Android

Thank you for helping. Bug reports, ideas, and pull requests all make DotGhostBoard better.

This project follows the [Code of Conduct](CODE_OF_CONDUCT.md). By participating, you agree to uphold it.

---

## Report a bug

Open an issue with the bug template, and include:

- The app version, from Settings → About.
- Your phone model and Android version.
- Whether the DotGhostBoard keyboard was active.
- Steps to reproduce, and what you expected.

Never include real passwords, tokens, clipboard history, Recovery Keys, or `.vault` files. Use made-up values.

**Security issues** go privately to the address in [SECURITY.md](SECURITY.md), not to public issues.

---

## Suggest a feature

Open an issue with the feature template. Check the roadmap in the [README](README.md#roadmap) first, since it may already be planned.

---

## Development setup

Requirements: JDK 21 and the Android SDK with platform 36.

```bash
git clone https://github.com/kareem2099/DotGhostBoard-Android.git
```

```bash
cd DotGhostBoard-Android
```

```bash
./gradlew :core:crypto:test :core:clipboard:test :feature:keyboard:testDebugUnitTest :feature:vault:testDebugUnitTest
```

Run device tests with `bash scripts/run-device-tests.sh` before changing storage, locking, the keyboard, or screens.

---

## Rules that keep the app safe

- **No network code in shared modules.** The `offline` flavor must keep passing `scripts/check-offline-permissions.sh`.
- **No secrets in logs, notifications, or saved UI state.** Use plain `remember`, not `rememberSaveable`, for anything secret.
- **Never put a Vault secret on the clipboard** when it can be typed into the field instead.
- **Formats shared with the Linux app** change there first. Regenerate the vectors with the Linux repository's `scripts/generate_test_vectors.py`, then copy them here unchanged.
- **New dependencies** need a reason in the pull request, and updated `gradle/verification-metadata.xml`.
- **Every user-visible string** goes in both `values/strings.xml` and `values-ar/strings.xml`.

---

## Pull requests

1. Branch from `main`, for example `fix/keyboard-delete-repeat` or `feat/vault-search`.
2. Keep each pull request to one change, with tests for it.
3. Make sure unit tests, lint, and `assembleOfflineRelease` pass.
4. Describe what changed, why, and how you tested it, including the phone you used.

Commit messages use the form `type(scope): summary`, for example `fix(keyboard): stop delete repeat on release`.

---

## Code style

Kotlin official style, as set in `gradle.properties`. Match the surrounding code, and keep security rules in small, pure functions that unit tests can cover, as in `KeyboardSecurity` and `CapturePolicy`.

#!/usr/bin/env bash
# Fails if a built offline APK can reach the network.
set -euo pipefail

release_dir=app/build/outputs/apk/offline/release
# The APK is unsigned in CI, and signed when local upload credentials exist.
apk="${1:-$(ls "$release_dir"/app-offline-release*.apk 2>/dev/null | head -1)}"
[[ -n "$apk" ]] || { echo "ERROR: no offline release APK in $release_dir. Build assembleOfflineRelease first." >&2; exit 1; }
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME or ANDROID_SDK_ROOT}}"
aapt2="$(find "$sdk/build-tools" -name aapt2 -type f | sort -V | tail -1)"

permissions="$("$aapt2" dump permissions "$apk")"
echo "$permissions"

if grep -qE 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|CHANGE_NETWORK_STATE)' <<<"$permissions"; then
    echo "ERROR: the offline APK requests a network permission." >&2
    exit 1
fi
echo "OK: the offline APK has no network permission."

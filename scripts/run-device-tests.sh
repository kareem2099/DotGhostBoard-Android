#!/usr/bin/env bash
# Runs every device test in its own process. Some phones, such as OnePlus, freeze a background
# test process after about 25 seconds, which stalls a normal Gradle connected test run.
set -uo pipefail

failures=0

run_tests() {
    local runner="$1" class="$2" file="$3"
    local name output
    for name in $(grep -A1 '@Test' "$file" | grep -oE 'fun [A-Za-z0-9]+' | awk '{print $2}'); do
        adb shell input keyevent KEYCODE_WAKEUP
        output="$(adb shell am instrument -w -r -e class "$class#$name" "$runner" 2>&1)"
        if grep -q '^OK (1 test)' <<<"$output"; then
            echo "ok    $name"
        else
            failures=$((failures + 1))
            echo "FAIL  $name"
            grep -E 'stack=|Caused by' <<<"$output" | head -5
        fi
    done
}

./gradlew :core:data:installDebugAndroidTest installOfflineBenchmark installOfflineBenchmarkAndroidTest --console=plain || exit 1

adb shell pm grant dev.dotsuite.ghostboard.benchmark android.permission.POST_NOTIFICATIONS || true

data_test=dev.dotsuite.ghostboard.core.data.test
app_test=dev.dotsuite.ghostboard.benchmark.test
app_source=app/src/androidTest/kotlin/dev/dotsuite/ghostboard

run_tests "$data_test/androidx.test.runner.AndroidJUnitRunner" \
    dev.dotsuite.ghostboard.core.data.LockManagerTest \
    core/data/src/androidTest/kotlin/dev/dotsuite/ghostboard/core/data/LockManagerTest.kt
for class in AppFlowTest KeyboardViewTest CryptoDeviceTest; do
    run_tests "$app_test/androidx.test.runner.AndroidJUnitRunner" "dev.dotsuite.ghostboard.$class" "$app_source/$class.kt"
done

adb uninstall "$data_test" >/dev/null
adb uninstall "$app_test" >/dev/null
adb uninstall dev.dotsuite.ghostboard.benchmark >/dev/null

echo "Failures: $failures"
exit "$((failures > 0))"

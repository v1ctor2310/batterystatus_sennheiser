#!/usr/bin/env bash
# Run on a freshly provisioned API 35 emulator after assembleDebug and assembleDebugAndroidTest.
set -euo pipefail
cd "$(dirname "$0")/.."
serial=${1:?Usage: scripts/test-device.sh emulator-SERIAL}
adb_target=(adb -s "$serial")
if [[ "$("${adb_target[@]}" shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ]]; then
    echo "This smoke test needs a disposable Android emulator." >&2
    exit 1
fi
if [[ "$("${adb_target[@]}" shell getprop ro.build.version.sdk | tr -d '\r')" != 35 ]]; then
    echo "Use an API 35 emulator for these permission-dialog checks." >&2
    exit 1
fi
for package in dev.senbattery dev.senbattery.test; do
    if "${adb_target[@]}" shell pm path "$package" | grep -q '^package:'; then
        echo "Use a fresh emulator without $package installed." >&2
        exit 1
    fi
done
bluetooth=$("${adb_target[@]}" shell settings get global bluetooth_on | tr -d '\r')
installed=()
cleanup() {
    for package in "${installed[@]}"; do "${adb_target[@]}" uninstall "$package" >/dev/null || true; done
    if [[ "$bluetooth" == 1 ]]; then "${adb_target[@]}" shell svc bluetooth enable; fi
}
trap cleanup EXIT
"${adb_target[@]}" install app/build/outputs/apk/debug/app-debug.apk
installed+=(dev.senbattery)
"${adb_target[@]}" install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
installed+=(dev.senbattery.test)
"${adb_target[@]}" shell input keyevent KEYCODE_WAKEUP
"${adb_target[@]}" shell wm dismiss-keyguard
run_scenario() {
    local result
    result=$("${adb_target[@]}" shell am instrument -w -e scenario "$1" dev.senbattery.test/dev.senbattery.smoke.DeviceSmoke)
    echo "$result"
    grep -qx "PASS $1" <<<"$result"
}
run_scenario permissions
"${adb_target[@]}" shell pm grant dev.senbattery android.permission.BLUETOOTH_CONNECT
"${adb_target[@]}" shell pm grant dev.senbattery android.permission.POST_NOTIFICATIONS
"${adb_target[@]}" shell appwidget grantbind --package dev.senbattery
"${adb_target[@]}" shell svc bluetooth disable
run_scenario components

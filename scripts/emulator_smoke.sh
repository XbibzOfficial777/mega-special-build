#!/usr/bin/env bash
# Real-device smoke test of the MEGA special build on a KVM emulator (GitHub Actions).
#
# Phases:
#   1. Install + launch the app normally -> login screen must stay alive, logcat clean.
#   2. Seed a fake multi account store via run-as, start MultiAccountSmokeActivity
#      (debug-only host of the liquid glass overlay) -> bubble renders, no crash.
#   3. Drag the bubble across the screen (input swipe) -> no crash, screenshot.
#   4. Panel auto-expands -> screenshot the glass panel, no crash.
#   5. Back -> collapse to bubble -> no crash.
#   6. Monkey stress (400 events) on the main app -> no FATAL EXCEPTION.
#
# Every screenshot/logcat ends up in smoke-artifacts/ (uploaded by the workflow).
set -uo pipefail

APK="${1:?usage: emulator_smoke.sh <apk-path>}"
PKG="mega.privacy.android.app"
OUT="$PWD/smoke-artifacts"
mkdir -p "$OUT"

summary() { echo "== $1 ==" | tee -a "$OUT/summary.txt"; }
fail() {
  echo "SMOKE_FAIL: $1" | tee -a "$OUT/summary.txt"
  adb logcat -d > "$OUT/logcat-fail.txt" 2>/dev/null || true
  exit 1
}
alive() { [ -n "$(adb shell pidof "$PKG" 2>/dev/null | tr -d '\r\n ')" ]; }
crash_check() {
  local file="$1" phase="$2"
  if grep -q "FATAL EXCEPTION" "$file"; then
    grep -A 40 "FATAL EXCEPTION" "$file" > "$OUT/crash-$phase.txt"
    fail "FATAL EXCEPTION during phase: $phase (see crash-$phase.txt)"
  fi
}
logcat_dump() {
  adb logcat -d > "$1" 2>/dev/null || true
}

summary "device: $(adb shell getprop ro.build.version.sdk | tr -d '\r') / $(adb shell getprop ro.product.model | tr -d '\r')"

summary "PHASE 1: install + normal launch (login screen)"
adb install -r -t "$APK" > "$OUT/install.txt" 2>&1 || fail "adb install (see install.txt)"
grep -E "Success|Installed" "$OUT/install.txt" >/dev/null || fail "install did not report success"
adb logcat -c
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 35
alive || fail "app process died after normal launch"
logcat_dump "$OUT/logcat-1-launch.txt"
crash_check "$OUT/logcat-1-launch.txt" "1-launch"
adb exec-out screencap -p > "$OUT/shot-1-login.png"
summary "PHASE 1 OK: process alive, login screen captured"

summary "PHASE 2: seed fake account store + start smoke host (glass bubble)"
adb push "$PWD/scripts/seed-multiaccounts.json" /data/local/tmp/seed-multiaccounts.json > /dev/null || fail "push seed"
adb shell run-as "$PKG" mkdir -p files || fail "run-as mkdir"
adb shell run-as "$PKG" cp /data/local/tmp/seed-multiaccounts.json files/multiaccounts.json || fail "seed store"
adb shell am force-stop "$PKG"
sleep 2
adb logcat -c
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 10
adb shell am start -n "$PKG/mega.privacy.android.app.MultiAccountSmokeActivity" || fail "am start smoke activity"
sleep 4
alive || fail "app died while rendering glass bubble"
logcat_dump "$OUT/logcat-2-bubble.txt"
crash_check "$OUT/logcat-2-bubble.txt" "2-bubble"
adb exec-out screencap -p > "$OUT/shot-2-bubble.png"
summary "PHASE 2 OK: glass bubble rendered"

summary "PHASE 3: drag the bubble (right -> left, downward)"
adb shell input swipe 930 740 150 1100 400 || true
sleep 3
alive || fail "app died while dragging the bubble"
logcat_dump "$OUT/logcat-3-drag.txt"
crash_check "$OUT/logcat-3-drag.txt" "3-drag"
adb exec-out screencap -p > "$OUT/shot-3-bubble-dragged.png"
summary "PHASE 3 OK: bubble dragged"

summary "PHASE 4: panel auto-expands (glass panel + backdrop)"
sleep 4
alive || fail "app died while showing glass panel"
logcat_dump "$OUT/logcat-4-panel.txt"
crash_check "$OUT/logcat-4-panel.txt" "4-panel"
adb exec-out screencap -p > "$OUT/shot-4-panel.png"
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
adb pull /sdcard/ui.xml "$OUT/ui-dump-panel.xml" > /dev/null 2>&1 || true
summary "PHASE 4 OK: glass panel rendered"

summary "PHASE 5: back -> collapse to bubble"
adb shell input keyevent 4 || true
sleep 4
alive || fail "app died while collapsing panel"
logcat_dump "$OUT/logcat-5-collapse.txt"
crash_check "$OUT/logcat-5-collapse.txt" "5-collapse"
adb exec-out screencap -p > "$OUT/shot-5-collapsed.png"
summary "PHASE 5 OK: collapsed back to bubble"

summary "PHASE 6: monkey stress on the main app"
adb shell am force-stop "$PKG"
sleep 2
adb logcat -c
adb shell monkey -p "$PKG" --throttle 60 --pct-syskeys 0 -v 400 > "$OUT/monkey.txt" 2>&1 || true
sleep 5
logcat_dump "$OUT/logcat-6-monkey.txt"
crash_check "$OUT/logcat-6-monkey.txt" "6-monkey"
summary "PHASE 6 OK: monkey finished without FATAL EXCEPTION"

echo "SMOKE_ALL_OK" | tee -a "$OUT/summary.txt"
exit 0

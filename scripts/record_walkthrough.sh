#!/usr/bin/env bash
# Runs on the CI Android emulator (see .github/workflows/feature-walkthrough.yml).
# 1. Installs the debug app and the UI walkthrough test.
# 2. Records the screen in 170 s segments while the walkthrough test drives every feature.
# 3. Pulls the recording and the caption timeline, then builds out/walkthrough.mp4 with subtitles.
set -euo pipefail

PKG=com.vk.interiornotes
TEST_PKG=com.vk.interiornotes.test
OUT=out
mkdir -p "$OUT"
rm -f "$OUT"/seg*.mp4 "$OUT"/timeline.tsv "$OUT"/segments.txt "$OUT"/instrument.log

adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
adb shell input keyevent 82 || true          # wake and unlock
adb shell svc power stayon true || true      # keep the screen on while recording
adb shell settings put system screen_off_timeout 1800000 || true
adb shell settings put secure anr_show_background 0 || true
adb shell settings put global hide_error_dialogs 1 || true

adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm clear "$PKG" >/dev/null

# Segment recorder: adb screenrecord stops itself every 170 s (its limit is 180 s), so keep restarting it.
# Each segment's start time is logged so captions can be placed on the final video.
: > "$OUT/segments.txt"
(
  i=0
  while true; do
    echo "$i $(date +%s%3N)" >> "$OUT/segments.txt"
    adb shell screenrecord --time-limit 170 --bit-rate 6000000 "/sdcard/seg$i.mp4" || true
    i=$((i + 1))
  done
) &
REC_LOOP=$!
sleep 4

set +e
adb shell am instrument -w -r -e class com.vk.interiornotes.WalkthroughTest \
  "$TEST_PKG/androidx.test.runner.AndroidJUnitRunner" 2>&1 | tee "$OUT/instrument.log"
set -e

# Stop recording cleanly so the last segment is finalised.
sleep 2
kill "$REC_LOOP" 2>/dev/null || true
adb shell pkill -INT screenrecord 2>/dev/null || adb shell killall -INT screenrecord 2>/dev/null || true
wait "$REC_LOOP" 2>/dev/null || true
sleep 5

for i in $(cut -d' ' -f1 "$OUT/segments.txt"); do
  adb pull "/sdcard/seg$i.mp4" "$OUT/" >/dev/null 2>&1 || true
done
adb shell rm -f /sdcard/seg*.mp4 || true

# Caption timeline and diagnostics (screenshots + UI trees) written by the test inside the app's
# private storage. Debug builds allow reading it with run-as.
adb shell run-as "$PKG" cat files/walkthrough_timeline.tsv > "$OUT/timeline.tsv" || true
for f in $(adb shell run-as "$PKG" ls files 2>/dev/null | tr -d '\r' | grep -E '^(start|fail_).*\.(png|xml|txt)$' || true); do
  adb shell run-as "$PKG" cat "files/$f" > "$OUT/$f" || true
done

python3 scripts/build_walkthrough.py "$OUT"

if grep -qE "FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed" "$OUT/instrument.log"; then
  echo "Some walkthrough sections failed. The video was still built; see $OUT/instrument.log"
  exit 1
fi

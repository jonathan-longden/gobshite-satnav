#!/usr/bin/env bash
# Install Limit Watch on the emulator, accept the notice, press Start and "drive" a real road.
#   drive-smoke.sh APK ROUTE_FILE
set -u
APK=$1; ROUTE=${2:-}; APP=io.github.jonathanlongden.limitwatch
mkdir -p smoke
adb install -r "$APK" || exit 1
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $APP android.permission.$p 2>/dev/null; done
adb shell settings put global hide_error_dialogs 1
adb logcat -c
tap() { # tap the first element whose text matches
  for _ in 1 2 3 4 5 6; do
    timeout 25 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; timeout 20 adb pull /sdcard/ui.xml smoke/ui.xml >/dev/null 2>&1
    b=$(grep -oE "text=\"$1\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" smoke/ui.xml | head -1 | grep -oE '[0-9]+' | tail -4 | tr '\n' ' ')
    if [ -n "$b" ]; then set -- $b; adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); echo "tapped"; return 0; fi
    sleep 4
  done; echo "could not find $1"; return 1
}
if [ -n "$ROUTE" ] && [ -s "$ROUTE" ]; then read lo la kn < <(grep -v '^#' "$ROUTE" | head -1); adb emu geo fix $lo $la 50 8 0; fi
# Frames for the Play foreground-service demo video (start, drive, go home, notification).
mkdir -p smoke/frames
shot() { timeout 30 adb exec-out screencap -p > "smoke/frames/$(printf %03d $1).png" 2>/dev/null; }
adb shell am start -n $APP/.MainActivity >/dev/null; sleep 6
timeout 60 adb exec-out screencap -p > smoke/1-notice.png
tap "I understand" || exit 1
sleep 3; timeout 60 adb exec-out screencap -p > smoke/1b-before-start.png
# Demo video for Google's foreground-service review: Start, driving, home screen, notification.
adb shell screenrecord --time-limit 110 --bit-rate 4000000 /sdcard/demo.mp4 >/dev/null 2>&1 &
REC=$!; sleep 2
tap "START" || exit 1
sleep 4; timeout 60 adb exec-out screencap -p > smoke/1c-after-start.png
echo "service after START: $(adb shell dumpsys activity services $APP | grep -c DriveService)"
n=0
if [ -n "$ROUTE" ] && [ -s "$ROUTE" ]; then
  while read -u 3 lo la kn; do
    adb emu geo fix $lo $la 50 8 $kn >/dev/null
    n=$((n+1)); sleep 1
    if [ $n -eq 30 ] || [ $n -eq 60 ]; then timeout 60 adb exec-out screencap -p > smoke/2-driving-$n.png; fi
    if [ $((n % 3)) -eq 0 ] && [ $n -le 105 ]; then shot $n; fi
    if [ $n -eq 63 ]; then adb shell input keyevent KEYCODE_HOME; fi
    if [ $n -eq 75 ]; then adb shell cmd statusbar expand-notifications; fi
    if [ $n -eq 87 ]; then cp smoke/frames/087.png smoke/5-background-notification.png 2>/dev/null; adb shell cmd statusbar collapse; fi
  done 3< <(grep -v '^#' "$ROUTE"; grep -v '^#' "$ROUTE" | tac)
fi
echo "service after going home: $(adb shell dumpsys activity services $APP | grep -c DriveService)"
wait $REC 2>/dev/null; sleep 2; timeout 120 adb pull /sdcard/demo.mp4 smoke/demo.mp4 >/dev/null 2>&1 && echo "demo video: $(stat -c %s smoke/demo.mp4) bytes"
adb shell am start -n $APP/.MainActivity >/dev/null; sleep 4
timeout 25 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; timeout 20 adb pull /sdcard/ui.xml smoke/ui.xml >/dev/null 2>&1
timeout 60 adb exec-out screencap -p > smoke/3-end.png
echo "--- text on screen"; grep -oE 'text="[^"]+"' smoke/ui.xml | sort -u
# The drive must actually show a speed limit: no data means no limits and no camera warnings.
if [ -n "$ROUTE" ] && [ -s "$ROUTE" ]; then
  grep -q 'Downloading speed limits' smoke/ui.xml && { timeout 60 adb logcat -d > smoke/logcat.txt; echo "NO SPEED LIMIT DATA: still downloading at the end of the drive"; exit 1; }
  grep -qE 'text="(20|30|40|50|60|70)"' smoke/ui.xml || { timeout 60 adb logcat -d > smoke/logcat.txt; echo "NO SPEED LIMIT SHOWN at the end of the drive"; exit 1; }
fi
tap "⚙" && sleep 3 && timeout 60 adb exec-out screencap -p > smoke/4-settings.png
timeout 60 adb logcat -d > smoke/logcat.txt
if grep -A25 "FATAL EXCEPTION" smoke/logcat.txt | grep -q "$APP"; then echo "CRASHED"; grep -A25 "FATAL EXCEPTION" smoke/logcat.txt; exit 1; fi
adb shell pidof $APP >/dev/null || { echo "not running"; exit 1; }
# Camera sign reading: read the test pictures that ship with the app.
adb logcat -c
adb shell am force-stop $APP
adb shell am start -n $APP/.MainActivity --ez lw_sign_selftest true >/dev/null
for _ in $(seq 1 30); do sleep 2; adb logcat -d -s LW_SIGN_TEST:I | grep -q " done" && break; done
adb logcat -d -s LW_SIGN_TEST:I LimitWatchSign:* | tee smoke/sign-test.txt
grep -q "a_sign30_near.jpg -> 30" smoke/sign-test.txt || { echo "SIGN TEST FAILED: near 30 not read"; exit 1; }
grep -q "d_bus30_noring.jpg -> none" smoke/sign-test.txt || { echo "SIGN TEST FAILED: read a 30 with no red ring"; exit 1; }
echo "SIGN TEST PASSED"
echo "SMOKE TEST PASSED"

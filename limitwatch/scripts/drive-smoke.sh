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
# Screen recording for the Play foreground-service declaration (start, drive, go home, notification).
adb shell screenrecord --time-limit 170 --size 720x1600 /sdcard/demo.mp4 >/dev/null 2>&1 &
REC=$!
adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 6
timeout 60 adb exec-out screencap -p > smoke/1-notice.png
tap "I understand" || exit 1
sleep 3; tap "Start" || exit 1
n=0
if [ -n "$ROUTE" ] && [ -s "$ROUTE" ]; then
  grep -v '^#' "$ROUTE" | while read lo la kn; do
    adb emu geo fix $lo $la 50 8 $kn >/dev/null
    n=$((n+1)); sleep 1
    if [ $n -eq 30 ] || [ $n -eq 60 ]; then timeout 60 adb exec-out screencap -p > smoke/2-driving-$n.png; fi
    if [ $n -eq 62 ]; then adb shell input keyevent KEYCODE_HOME; fi
    if [ $n -eq 75 ]; then adb shell cmd statusbar expand-notifications; fi
    if [ $n -eq 85 ]; then timeout 60 adb exec-out screencap -p > smoke/5-background-notification.png; adb shell cmd statusbar collapse; fi
    if [ $n -eq 92 ]; then adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null; fi
    if [ $n -eq 100 ]; then adb shell pkill -INT screenrecord; fi
  done
fi
adb shell pkill -INT screenrecord 2>/dev/null; sleep 3; wait $REC 2>/dev/null
timeout 60 adb pull /sdcard/demo.mp4 smoke/limit-watch-demo.mp4 >/dev/null 2>&1 || echo "no demo video"
adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 3
timeout 25 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; timeout 20 adb pull /sdcard/ui.xml smoke/ui.xml >/dev/null 2>&1
timeout 60 adb exec-out screencap -p > smoke/3-end.png
echo "--- text on screen"; grep -oE 'text="[^"]+"' smoke/ui.xml | sort -u
tap "⚙" && sleep 3 && timeout 60 adb exec-out screencap -p > smoke/4-settings.png
timeout 60 adb logcat -d > smoke/logcat.txt
if grep -A25 "FATAL EXCEPTION" smoke/logcat.txt | grep -q "$APP"; then echo "CRASHED"; grep -A25 "FATAL EXCEPTION" smoke/logcat.txt; exit 1; fi
adb shell pidof $APP >/dev/null || { echo "not running"; exit 1; }
echo "SMOKE TEST PASSED"

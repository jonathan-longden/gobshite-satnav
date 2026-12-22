#!/bin/bash
# Mouthy Maps on an emulated phone: start, tap around, and record where it lags.
set -u
APK=$1; APP=io.github.jonathanlongden.mouthymaps
mkdir -p smoke
adb wait-for-device
adb install -r "$APK" >/dev/null || { echo "install failed"; exit 1; }
adb shell pm grant $APP android.permission.ACCESS_FINE_LOCATION
adb shell pm grant $APP android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell pm grant $APP android.permission.RECORD_AUDIO
adb emu geo fix -1.1505 52.9548 >/dev/null
adb logcat -c
adb shell am start -n $APP/com.gobshite.satnav.MainActivity >/dev/null
for i in 1 2 3 4 5 6; do adb emu geo fix -1.1505 52.9548 >/dev/null; sleep 5; done
PID=$(adb shell pidof $APP | tr -d '\r')
echo "pid=$PID"
dump() { timeout 25 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; timeout 20 adb exec-out cat /sdcard/ui.xml 2>/dev/null; }
shot() { timeout 30 adb exec-out screencap -p > "smoke/$1.png" 2>/dev/null; }
# Close the emulator's own "isn't responding" boxes (it's slow on CI machines).
dismiss() {
  for k in 1 2 3; do
    local x; x=$(dump | python3 -c "
import sys,re
s=sys.stdin.read()
if \"isn't responding\" not in s and 'isn&apos;t responding' not in s: sys.exit()
for m in re.finditer(r'<node [^>]*>', s):
    n=m.group(0)
    if re.search(r' text=\"Wait\"',n):
        b=list(map(int,re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',n).groups())); print((b[0]+b[2])//2,(b[1]+b[3])//2); break
")
    [ -z "$x" ] && return 0
    echo "(closed an emulator 'not responding' box)"; adb shell input tap $x; sleep 3
  done
}
# tap an element by text or content-desc; report how long until the expected text shows
tapwait() {
  local what=$1 expect=$2 name=$3
  dismiss
  local x; x=$(dump | python3 -c "
import sys,re
s=sys.stdin.read(); w=sys.argv[1]
for m in re.finditer(r'<node [^>]*>', s):
    n=m.group(0)
    t=re.search(r' text=\"([^\"]*)\"',n).group(1); d=re.search(r'content-desc=\"([^\"]*)\"',n).group(1)
    if t==w or d==w or (len(w)>6 and (w in t)):
        b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',n).groups(); b=list(map(int,b))
        print((b[0]+b[2])//2,(b[1]+b[3])//2); break
" "$what")
  if [ -z "$x" ]; then echo "TAP $name: could not find '$what'"; shot "missing-$name"; return 1; fi
  local t0=$(date +%s.%N)
  adb shell input tap $x
  for k in $(seq 1 30); do
    if dump | grep -q "$expect"; then
      echo "TAP $name: '$expect' showed after $(python3 -c "print(round($(date +%s.%N)-$t0,1))")s (includes ~1-2s to read the screen)"
      shot "$name"; return 0
    fi
  done
  echo "TAP $name: '$expect' never showed"; shot "stuck-$name"
}
sleep 20; dismiss
shot 0-start
# Press and hold on the map to set a destination.
adb shell input swipe 540 900 540 900 1500; sleep 8; shot 0-longpress
adb shell input keyevent KEYCODE_BACK; sleep 2
# Talk button: should hand the mic to the phone's recogniser and then go back to listening for "Mouthy".
tapwait 'Say "Mouthy"' 'Listening' talk || true
sleep 12; shot 0-talk
adb logcat -d | grep MM-VOICE | tail -8
tapwait "Report" "What's ahead" report-open
tapwait "Animal on road" "Animal on road reported" report-send
sleep 3
adb shell top -b -n 1 -H -p $PID | head -25 > smoke/cpu-idle.txt
tapwait "Menu" "Mouth" menu
tapwait "Voice" "Mouthy" voice
adb shell top -b -n 1 -H -p $PID | head -25 > smoke/cpu-voice.txt
adb shell input keyevent KEYCODE_BACK; sleep 2
tapwait "Comedy settings" "Clean" comedy
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2
tapwait "Where to?" "ostcode" search
adb shell top -b -n 1 -H -p $PID | head -25 > smoke/cpu-end.txt
echo "=== Round 2: with both voice packs downloaded and jokes being prepared ==="
adb shell input keyevent KEYCODE_BACK; sleep 2
tapwait "Menu" "Mouth" menu2
tapwait "Voice" "VOICE STYLE" voice2
tapwait "Natural everything" "Natural everything" natural
echo "waiting for downloads..."; sleep 200
adb shell input keyevent KEYCODE_BACK; sleep 2
tapwait "Voice" "VOICE STYLE" voice3
adb shell input keyevent KEYCODE_BACK; sleep 2
tapwait "Comedy settings" "Clean" comedy2
adb shell input keyevent KEYCODE_BACK; sleep 2
tapwait "Speed settings" "Over-limit warnings" speed2
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2
tapwait "Where to?" "ostcode" search2
shot 9-map
echo "=== Round 3: pick the Yorkshire voice, then drive ==="
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2
shot 9b-before-menu
tapwait "Menu" "Mouth" menu3
tapwait "Voice" "VOICE STYLE" voice4
for k in 1 2 3 4 5; do adb shell input swipe 540 1700 540 700 300; sleep 1; done
tapwait "Yorkshire lad" "Yorkshire lad" pick-yorkshire
echo "waiting for the voice pack..."; sleep 150
shot 10-yorkshire
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2
# Drive north up Mansfield Road at ~30 mph so the map speaks.
lat=52.9548
for i in $(seq 1 60); do lat=$(python3 -c "print(round($lat+0.00012,6))"); adb emu geo fix -1.1505 $lat >/dev/null; sleep 1; done
shot 11-driving
echo "--- voice log ---"; adb logcat -d | grep MM-VOICE | tail -40
adb shell dumpsys gfxinfo $APP | grep -E "Total frames|Janky|percentile|Slow UI|Slow bitmap|Frame deadline" > smoke/gfx.txt
adb logcat -d > smoke/logcat.txt
echo "--- stalls ---"; grep -A12 "MM-STALL" smoke/logcat.txt | head -120
echo "--- skipped frames ---"; grep -c "Skipped" smoke/logcat.txt; grep "Skipped" smoke/logcat.txt | head -10
echo "--- frames ---"; cat smoke/gfx.txt
echo "--- busiest threads while jokes prepare ---"; cat smoke/cpu-prerender.txt
grep -E "FATAL|AndroidRuntime" smoke/logcat.txt | head -10
exit 0

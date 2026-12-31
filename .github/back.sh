#!/usr/bin/env bash
# Back closes what is open, not Nodo (24 Dec 2026, after Abaco's). An app built for Android 16 is
# never sent onBackPressed there. Settings and a knot's detail, on the cover and
# the main screen: Back closes it with Nodo still up; Back again leaves Nodo. Debug build (its --es
# hooks), Android 16.
set +e
PKG=com.cerniera.nodo; FAIL=0
out=back.txt; : > $out
note() { echo "::notice::back $*" | tee -a $out; }
fail() { echo "::error::back $*" | tee -a $out; FAIL=1; }
# The emulator can drop off adb for a moment after android16.sh turns it: the examples were then never put in (31 Dec 2026)
for t in $(seq 1 30); do [ "$(adb get-state 2>/dev/null)" = device ] && adb shell true 2>/dev/null </dev/null && break; sleep 2; done
adb install -r "${1:-$(find a16-apk -name '*.apk' | head -1)}" >/dev/null
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS; adb shell appops set $PKG SCHEDULE_EXACT_ALARM allow
adb shell am start -W -n $PKG/.MainActivity --es seed examples >/dev/null </dev/null; sleep 6
adb shell settings put global hide_error_dialogs 1
V="Android $(adb shell getprop ro.build.version.release | tr -d '\r')"
up() { adb shell dumpsys activity activities </dev/null | grep -E "topResumedActivity|ResumedActivity:" | grep -q "$PKG"; }
look() { for t in 1 2 3 4 5 6; do adb shell rm -f /sdcard/ui.xml </dev/null; timeout 30 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 </dev/null
  x=$(adb shell cat /sdcard/ui.xml 2>/dev/null </dev/null); [ -n "$x" ] && { echo "$x"; return; }; sleep 1; done; }
shown() { look | grep -qF "$1"; }
opened() { for t in 1 2 3 4 5; do shown "$1" && return 0; sleep 2; done; return 1; }
back() { adb shell input keyevent KEYCODE_BACK </dev/null; sleep 2; }
open() { adb shell am force-stop $PKG </dev/null; adb shell am start -W -n $PKG/.MainActivity --es open $1 >/dev/null </dev/null; sleep 6; }
for screen in "cover 823x1920 320" "main 1503x1568 280"; do
  set -- $screen; adb shell wm density $3; adb shell wm size $2; sleep 3
  for s in "settings|How it works" "next|WEIGHT"; do
    name=${s%%|*}; word=${s##*|}; open $name
    opened "$word" || { adb exec-out screencap -p > back-$1-$name.png; fail "$V $1 $name: didn't open"; continue; }
    back; adb exec-out screencap -p > back-$1-$name.png </dev/null
    if ! up; then fail "$V $1 $name: Back closed Nodo"; continue; fi
    if shown "$word"; then fail "$V $1 $name: Back left it open"; continue; fi
    back; if up; then fail "$V $1 $name: a second Back didn't leave Nodo"; else note "$V $1 $name: Back closes the sheet, Back again leaves Nodo"; fi
  done
done
adb shell am force-stop $PKG; adb shell wm size reset; adb shell wm density reset
adb logcat -d | grep -A2 "FATAL EXCEPTION" | grep -q "Process: $PKG" && fail "$V: crashed"
cat "$out" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
exit $FAIL

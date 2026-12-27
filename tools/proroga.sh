#!/usr/bin/env bash
# Proroga (27 Dec 2026): the third button on a knot's notification is the Later that fits. A knot
# arrives by day and in the evening, at home, out, and with no home set; the button is read from
# what Nodo offered, then pressed in the shade, and the knot is checked to have gone where it said.
# Run by emulator_test.sh on the cover, upright. A line starting ::error:: fails the run.
PKG=com.cerniera.nodo
source tools/emu.sh
out=proroga.txt; : > $out
note() { echo "$1" | tee -a $out; }
# The emulator's clock put near an hour of the day, by its time zone
hour() { local h=$((10#$(date -u +%H) - $1)); [ $h -gt 12 ] && h=$((h - 24)); [ $h -lt -14 ] && h=$((h + 24)); local tz=Etc/GMT; [ $h -ne 0 ] && tz=$(printf 'Etc/GMT%+d' $h); adb shell cmd alarm set-timezone $tz; sleep 1; note "clock: $(adb shell date '+%H:%M %Z')"; }
home() { adb shell am broadcast -a com.cerniera.nodo.CUE -p $PKG --es home "$1" >/dev/null; sleep 1; }
field() { adb shell run-as $PKG cat shared_prefs/nodo.xml | python3 -c "
import sys, re, json, html
m = re.search(r'name=\"knots\">(.*?)</string>', sys.stdin.read(), re.S)
print(*[k.get('$2', '-') for k in (json.loads(html.unescape(m.group(1))) if m else []) if k['text'] == '$1'])"; }
# case NAME WORDS WANT [press]
arrive() {
  adb shell cmd statusbar collapse; adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed none; sleep 3
  adb shell am start -n $PKG/.MainActivity --es add "'when I am home, $2'"; sleep 2; adb shell input keyevent KEYCODE_HOME; sleep 1
  adb logcat -c; adb shell am broadcast -a com.cerniera.nodo.CUE -p $PKG --es place home >/dev/null; sleep 3
  local got=$(adb logcat -d -s Nodo:I | grep -o 'offers .*' | tail -1 | tr -d '\r'); got=${got#offers }
  [ "$got" = "$3" ] && note "$1: the third button is \"$got\"" || note "::error::$1: the third button is \"$got\", wanted \"$3\""
  adb shell cmd statusbar expand-notifications; sleep 2; shot "proroga-$1"
}
adb shell wm density 320; adb shell wm size 823x1920; sleep 3
for p in ACCESS_COARSE_LOCATION ACCESS_FINE_LOCATION ACCESS_BACKGROUND_LOCATION; do adb shell pm grant $PKG android.permission.$p; done
adb shell cmd location set-location-enabled true; adb shell svc wifi enable; sleep 5
adb shell am start -n $PKG/.MainActivity; sleep 3
here=$(adb shell cmd wifi status | grep -o 'SSID: "[^"]*"' | head -1 | cut -d'"' -f2); note "the emulator's Wi-Fi: ${here:-none}"

hour 14
home none;      arrive day-nohome "post the parcel" "1 hour"
home Elsewhere; arrive day-out "post the parcel" "When home"
tap_text "When home"; sleep 3
[ "$(field 'Post the parcel' cue)" = home ] && note "Pressed: the knot waits for home" || note "::error::pressing When home left the knot with cue '$(field 'Post the parcel' cue)'"
adb shell dumpsys notification --noredact | sed -n '/Notification List/,/^  [A-Z].*:$/p' | grep -q "Post the parcel" && note "::error::its notification stayed" || note "Pressed: its notification went"
[ -n "$here" ] && { home "$here"; arrive day-home "post the parcel" "1 hour"; }

hour 21
home none;      arrive night-nohome "lock the shed" "Tomorrow 09:00"
tap_text "Tomorrow 09:00"; sleep 3
due=$(field 'Lock the shed' due); want=$(adb shell date -d "@$((${due:-0} / 1000))" +%H:%M | tr -d '\r'); days=$(( $(adb shell date -d "@$((${due:-0} / 1000))" +%j | tr -d '\r' | sed 's/^0*//') - $(adb shell date +%j | tr -d '\r' | sed 's/^0*//') ))
[ "$want" = 09:00 ] && [ $days -ne 0 ] && note "Pressed: the knot moved to tomorrow, $want" || note "::error::pressing Tomorrow 09:00 put the knot at $want, $days day(s) on"
home Elsewhere; arrive night-out "lock the shed" "When home"

# Inside Nodo, Later offers it too: first when you're out, in every shape
adb shell cmd statusbar collapse; hour 14
for s in cover:320:823x1920 cover-turned:320:1920x823 main:280:1503x1568 main-turned:280:1568x1503; do
  IFS=: read -r name den size <<< "$s"; adb shell wm density $den; adb shell wm size $size; sleep 3
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed examples; sleep 3
  adb shell am start -n $PKG/.MainActivity --es open next; sleep 3; shot "proroga-later-$name"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  first=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -oE 'text="(When home|\+15 min)"' | head -1)
  [ "$first" = 'text="When home"' ] && note "Later, $name: When home comes first" || note "::error::Later, $name: first is ${first:-nothing}"
done
adb shell wm density 320; adb shell wm size 823x1920; sleep 2
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open settings; sleep 4
for i in 1 2; do adb shell input swipe 540 1500 540 700 300; sleep 1; done; shot proroga-settings

home none; adb shell cmd alarm set-timezone UTC; adb shell am force-stop $PKG
for p in ACCESS_BACKGROUND_LOCATION ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm revoke $PKG android.permission.$p; done
adb shell am start -n $PKG/.MainActivity --es seed none; sleep 2; adb shell am force-stop $PKG
adb shell wm size reset; adb shell wm density reset
if crashed; then note "::error::Nodo crashed"; adb logcat -d | grep -A20 "FATAL EXCEPTION" | head -30; fi
! grep -q "::error::" $out

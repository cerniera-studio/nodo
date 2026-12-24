#!/usr/bin/env bash
# Windows (adaptive quality, 19 Nov 2026; Sveglia's tools/windows.sh is the template). Pop-up
# windows, resizing and continuity on the main screen's shape (859 x 896 dp). Writes windows.txt;
# a line starting ::error:: fails the run.
#
# 1. The thread in a pop-up window, wide then narrow: the main screen's shape, then the cover's
#    (laid out from the window, not the fold).
# 2. A knot's words being edited (not yet Done) survive a turn.
# 3. A knot being tied keeps its words across a turn, and its line stays in view above the keyboard.
#
# Pop-up windows need freeform support, which the emulator only reads at boot: this reboots it,
# so it runs last.
PKG=com.cerniera.nodo
out=windows.txt; : > $out
note() { echo "::notice::$*" | tee -a $out; }
fail() { echo "::error::$*" | tee -a $out; }
warn() { echo "::warning::$*" | tee -a $out; }
shot() { adb exec-out screencap -p > "shot-win-$1.png"; }

# As emulator_test.sh does, so this also runs by itself: the notifications prompt would cover Nodo
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG SCHEDULE_EXACT_ALARM allow
adb shell settings put global enable_freeform_support 1
adb shell settings put global force_resizable_activities 1
adb reboot
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done
sleep 20
adb shell input keyevent 82
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
for a in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $a 0; done
adb logcat -c

# The main screen, upright
adb shell wm density 280; adb shell wm size 1503x1568; sleep 3

task() {  # "<id> <mode>" of the task whose affinity is exactly $1
  adb shell dumpsys activity activities | python3 -c "
import sys, re
for line in sys.stdin:
    m = re.search(r'\* Task\{\S+ #(\d+) .*?A=\d+:(\S+) .*?mode=(\S+)', line)
    if m and m.group(2) == '$1': print(m.group(1), m.group(3)); break"
}
shape() {  # the thread's shape, from the recorded layout
  for try in 1 2 3 4 5 6 7 8; do
    s=$(adb shell run-as $PKG cat files/layout.json 2>/dev/null | python3 -c "import sys,json;print(json.load(sys.stdin)['shape'])" 2>/dev/null)
    [ -n "$s" ] && break; sleep 1
  done
  echo "$s"
}
# ---- 1. The thread in a pop-up window, wide then narrow
# (The emulator can refuse the first one after its restart)
for go in 1 2 3; do
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -W --windowingMode 5 -n $PKG/.MainActivity --es seed examples >/dev/null; sleep 5
  set -- $(task $PKG); id=$1; mode=$2
  [ "$mode" = freeform ] && break; sleep 5
done
echo "task: $id $mode" | tee -a $out
if [ "$mode" != freeform ]; then
  warn "Pop-up window: the emulator would not open one (mode ${mode:-none}); check 1 skipped"
else
  adb shell run-as $PKG rm -f files/layout.json
  adb shell am task resize "$id" 0 0 1503 1568; sleep 4; shot thread-popup-wide
  s=$(shape); [ "$s" = MAIN_P ] && note "Thread in a wide pop-up window: the main screen's shape" || fail "Thread in a wide pop-up window: ${s:-no layout}, expected MAIN_P"
  adb shell run-as $PKG rm -f files/layout.json
  adb shell am task resize "$id" 0 0 740 1568; sleep 4; shot thread-popup-narrow
  s=$(shape); [ "$s" = COVER_P ] && note "Thread in a narrow pop-up window: the cover's shape" || fail "Thread in a narrow pop-up window: ${s:-no layout}, expected COVER_P (laid out from the fold?)"
fi
adb shell am force-stop $PKG; sleep 2

# ---- For the two typing checks: a screen that rests
# Until 24 Dec 2026 both skipped themselves or failed for no fault of Nodo's (main's run 153 among
# them). The launcher rebuilds its taskbar several times a second at this size and restarts the
# keyboard each time, so typing was lost and the screen reader never got a still screen to read. Off
# it goes, and places and words come from the app's own record (layout.json), as in Alla lettera's
# test. A check that can't be made fails; it is never skipped.
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher; sleep 6
# What is in front, when Nodo is not
front() { adb shell dumpsys activity activities | grep -E "ResumedActivity|\* Task\{" | head -6; adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp"; }
adb shell settings put secure show_ime_with_hard_keyboard 1

# ---- 2. A knot's words, mid-edit, across a turn (full screen)
what() {  # screen's rotation, text to wait for (or none): "<text>|<l> <t> <r> <b>" of the open knot's field
  local w=""
  for try in $(seq 1 12); do
    w=$(adb shell run-as $PKG cat files/layout.json 2>/dev/null | python3 -c "import sys,json;d=json.load(sys.stdin);w=d['what'];print(w['text']+'|'+' '.join(map(str,w['box'])) if d['rotation']==$1 else '')" 2>/dev/null)
    [ -n "$w" ] && { [ -z "$2" ] || [ "${w%%|*}" = "$2" ]; } && break; sleep 1
  done
  echo "$w"
}
edit_turn() {
  local f saved now typed="" after
  for go in 1 2 3; do
    adb shell am force-stop $PKG; adb shell settings put system user_rotation 0; sleep 2
    adb shell run-as $PKG rm -f files/layout.json
    adb shell am start -W --windowingMode 1 -n $PKG/.MainActivity --es seed examples --es open next >/dev/null; sleep 5
    f=$(what 0); saved=${f%%|*}
    [ -n "$f" ] || { echo "editing, try $go: the detail didn't open" | tee -a $out; front; continue; }
    set -- ${f#*|}
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); sleep 3
    adb shell input keyevent KEYCODE_MOVE_END
    adb shell input text "%sedited"; sleep 4
    now=$(what 0); now=${now%%|*}
    # The keyboard can garble what adb types and the cursor can land mid-word, so what the field
    # holds now is the reference for after the turn; it only has to be more than was saved
    [ ${#now} -gt ${#saved} ] && { typed=$now; break; }
    echo "editing, try $go: the words never landed ('$now')" | tee -a $out
  done
  shot edit-upright
  [ -n "$typed" ] || { fail "Editing a knot: could not begin, nothing was typed"; return; }
  adb shell run-as $PKG rm -f files/layout.json
  adb shell settings put system user_rotation 1; sleep 4
  after=$(what 1 "$typed"); after=${after%%|*}; shot edit-turned
  # (The old bug put the saved words back)
  if [ "$after" = "$typed" ]; then note "Editing a knot: the words being typed survived the turn ('$after')"
  else fail "Editing a knot: the words being typed were lost on the turn ('$typed' became '${after:-no field}')"; fi
  adb shell settings put system user_rotation 0; sleep 3
}
for t in $(seq 1 ${TIMES:-1}); do edit_turn; done
adb shell am force-stop $PKG; sleep 2

# ---- 3. A knot being tied, across a turn (full screen), with the keyboard up
line() {  # wanted shape, words it must hold (or none): "ok|<words>" once the line rests above the keyboard, else "<what is wrong>|<words>"
  local r=""
  for try in $(seq 1 20); do
    r=$(adb shell run-as $PKG cat files/layout.json 2>/dev/null | python3 -c "
import sys, json
want, words = sys.argv[1:3]
try: d = json.load(sys.stdin)
except Exception: print('nothing recorded|'); sys.exit()
l = d.get('line')
if not l: print('no line is being typed|'); sys.exit()
(x0, y0, x1, y1), (vw, vh), keys, bad = l['box'], d['view'], l['keys'], []
if d['shape'] != want: bad.append(f\"the thread is {d['shape']}, not {want}\")
if len(l['text']) < 10 or (words and l['text'] != words): bad.append('the words are not all there')
if not keys: bad.append(f'the keyboard is away (line at {(x0 + x1) // 2} {(y0 + y1) // 2})')
if x0 < 0 or y0 < 0 or x1 > vw or y1 > vh - keys: bad.append(f'the line {l[\"box\"]} is not in view above the keyboard ({keys} of {vh})')
print(('; '.join(bad) or 'ok') + '|' + l['text'])" "$1" "$2")
    case "$r" in
      ok*) break ;;
      # The emulator's keyboard can stay away after a change of screen: touch the line, as a hand would
      *"keyboard is away"*) [ $((try % 5)) = 4 ] && adb shell input tap $(echo "$r" | sed 's/.*(line at \([0-9]* [0-9]*\)).*/\1/') ;;
    esac
    sleep 1
  done
  echo "$r"
}
tie_turn() {
  local r end before
  for go in 1 2 3; do
    adb shell am force-stop $PKG; adb shell settings put system user_rotation 0; sleep 2
    adb shell run-as $PKG rm -f files/layout.json
    adb shell am start -W --windowingMode 1 -n $PKG/.MainActivity --es seed examples >/dev/null; sleep 5
    end=$(adb shell run-as $PKG cat files/layout.json 2>/dev/null | python3 -c "import sys,json;b=json.load(sys.stdin)['parts']['end'];print((b[0]+b[2])//2,(b[1]+b[3])//2)" 2>/dev/null)
    [ -n "$end" ] || { r="no loose end recorded|"; front; continue; }
    set -- $end
    # On the main screen upright the thread runs across: pull the loose end back along it
    adb shell input swipe $1 $2 $(( $1 - 360 )) $2 900; sleep 3
    adb shell input text "Pay%sthe%sgas%sbill"
    r=$(line MAIN_P ""); [ "${r%%|*}" = ok ] && break
    echo "tying, try $go: ${r%%|*}" | tee -a $out
  done
  shot tie-upright
  [ "${r%%|*}" = ok ] || { fail "Tying a knot: could not begin (${r%%|*})"; return; }
  # The emulator's keyboard can garble what adb types ('tPay he gas bill', 29 Nov 2026), so the
  # words the line held before the turn are the reference, not the words the test meant to type
  sleep 2; before=$(line MAIN_P ""); before=${before#*|}
  adb shell run-as $PKG rm -f files/layout.json
  adb shell settings put system user_rotation 1; sleep 3
  r=$(line MAIN_L "$before"); shot tie-turned
  if [ "${r%%|*}" = ok ]; then note "Tying a knot: the line kept its words ('$before') and stayed above the keyboard after the turn"
  else fail "Tying a knot, after the turn: ${r%%|*} ('$before' before, '${r#*|}' after)"; fi
  adb shell settings put system user_rotation 0; sleep 3
}
for t in $(seq 1 ${TIMES:-1}); do tie_turn; done
adb shell am force-stop $PKG
adb shell wm size reset; adb shell wm density reset

adb logcat -d > app-log-windows.txt
if grep -A2 "FATAL EXCEPTION" app-log-windows.txt | grep -q "Process: $PKG"; then fail "Nodo crashed in the windows test"; grep -A20 "FATAL EXCEPTION" app-log-windows.txt | head -40; fi
grep -q "^::error::" $out && exit 1
exit 0

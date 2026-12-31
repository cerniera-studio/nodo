#!/usr/bin/env bash
# Run by the emulator job: an empty thread, the example thread in all four shapes, tying a knot
# from the loose end, dragging one across the crease, settings, and a real reminder coming due.
# Fails if the app crashed or the reminder never arrived.
set -x
PKG=com.cerniera.nodo
source tools/emu.sh
note() { echo "$1" | tee -a walk.txt; }

adb install -r Nodo.apk
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG SCHEDULE_EXACT_ALARM allow
adb logcat -c

# An empty thread: only the loose end and how to use it
adb shell am start -n $PKG/.MainActivity; sleep 6; shot empty
adb shell am force-stop $PKG

# Two hands on one thread (24 Dec 2026): first, as losing a knot is the worst Nodo can do
bash tools/hold.sh || exit 1

# The example thread, in the four shapes (each with its detail open)
adb shell am start -n $PKG/.MainActivity --es seed examples; sleep 5; shot home
bash tools/shapes.sh

# Back on the cover, upright, at the Fold's size: find the loose end, the next knot and now from the recorded layout
adb shell wm density 320; adb shell wm size 823x1920; sleep 3
adb shell am force-stop $PKG; adb shell run-as $PKG rm -f files/layout.json
adb shell am start -n $PKG/.MainActivity; sleep 5
pos() { adb shell run-as $PKG cat files/layout.json | python3 -c "import sys,json;b=json.load(sys.stdin)['parts']['$1'];print((b[0]+b[2])//2,(b[1]+b[3])//2)"; }
read EX EY < <(pos end); read NX NY < <(pos next); read OX OY < <(pos now)
note "loose end $EX,$EY · next knot $NX,$NY · now $OX,$OY"

# Pull the loose end up the thread: a knot forms, then type what to remember
adb shell input swipe $EX $EY $EX $((EY - 360)) 900; sleep 2; shot tie-open
adb shell input text "Friday%s9%scall%sthe%sbank"; sleep 1; shot tie-typed
adb shell input keyevent KEYCODE_ENTER; sleep 3; shot tied
adb shell run-as $PKG cat shared_prefs/nodo.xml | grep -q "Call the bank" && note "Tied: 'Call the bank' saved" || note "::error::the tied knot was not saved"

# Drag the next knot up across the crease (now): it is done
adb shell input swipe $NX $NY $NX $((OY - 140)) 900; sleep 3; shot dragged-done
adb shell run-as $PKG cat shared_prefs/nodo.xml > prefs.txt
python3 - <<'PY' | tee -a walk.txt
import re, json, html
x = open("prefs.txt").read()
m = re.search(r'name="knots">(.*?)</string>', x, re.S)
k = json.loads(html.unescape(m.group(1))) if m else []
c = [i for i in k if i["text"] == "Book a haircut"]
print("Dragged across the crease: done" if c and "done" in c[0] else "::error::the dragged knot was not marked done")
PY

# Tap a knot: its detail
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open next; sleep 4; shot detail
# Ricorrenza: repeats typed in the words, kept, and shown in the detail (the chips, the day row, the line)
for words in "pay rent on the 1st of every month" "gym every tue and thu at 7am"; do
  adb shell am start -n $PKG/.MainActivity --es add "'$words'"; sleep 3
done
adb shell run-as $PKG cat shared_prefs/nodo.xml > prefs-repeat.txt
python3 - <<'PY' | tee -a walk.txt > repeat-ids.txt
import re, json, html
x = open("prefs-repeat.txt").read()
m = re.search(r'name="knots">(.*?)</string>', x, re.S)
k = json.loads(html.unescape(m.group(1))) if m else []
for text, want in (("Pay rent", "monthly:1"), ("Gym", "days:24")):
    c = [i for i in k if i["text"] == text]
    got = c[0].get("repeat") if c else None
    print(f"Repeat kept: {text} {want} id={c[0]['id']}" if got == want else f"::error::{text}: repeat {got!r}, wanted {want}")
PY
for name in Pay Gym; do
  id=$(grep "Repeat kept: $name" repeat-ids.txt | grep -o 'id=[0-9]*' | cut -d= -f2)
  [ -n "$id" ] || continue
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ei knot $id; sleep 4; shot repeat-$(echo $name | tr A-Z a-z)
done
# The widget at every size it can be given, from a 2x2 on the cover to the whole main screen,
# with a full thread and with a single knot. Each is drawn at its true size and shown whole.
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open widget; sleep 4; shot widget
for seed in examples one; do
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed $seed; sleep 3
  for size in cover-2x2:170x170 cover-4x2:380x180 cover-4x4:380x380 cover-tall:180x420 cover-full:390x760 main-4x2:420x200 main-half:400x780 main-wide:820x300 main-full:820x780; do
    adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open widget --es size ${size#*:}; sleep 3
    adb exec-out screencap -p > "shot-widget-$seed-${size%%:*}.png"
  done
done
# The family's size matrix (Kit Grammar, 22 Nov 2026), empty and with the examples, and the picker's preview
for seed in none examples; do
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es seed $seed --es matrix $seed >/dev/null; sleep 4
  for sz in 192x164 255x164 255x267 255x361 128x267 177x226 177x300 177x480 385x226 385x480 560x300 300x120 110x110 72x360 96x380 130x420 72x200 340x170 248x184 260x260 430x536; do
    adb exec-out run-as $PKG cat files/matrix-$seed-$sz.png > "shot-matrix-$seed-$sz.png" 2>/dev/null
  done
done
adb exec-out run-as $PKG cat files/preview_nodo.png > shot-preview-nodo.png 2>/dev/null
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es seed one >/dev/null; sleep 3
# Every finish (Fold Widgets' ten, from the Kit) at 4x2 on the cover, over the banded ground
for fin in VETRO CRISTALLO GOCCIA SMOKE MEMBRANE ROSSO AVORIO CARBONIO CERAMICA VISCONTI PAPER; do
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open widget --es size 380x180 --es finish $fin; sleep 3
  adb exec-out screencap -p > "shot-finish-$fin.png"
done
# Goccia beside Cristallo and Vetro, on a made-up home screen over four wallpapers, each widget
# reading the slice truly behind it
for wall in tools/walls/*.jpg; do
  n=$(basename "$wall" .jpg); adb push "$wall" /data/local/tmp/$n.jpg >/dev/null; adb shell "cat /data/local/tmp/$n.jpg | run-as $PKG sh -c 'cat > files/$n.jpg'"
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open scene --es wall /data/data/$PKG/files/$n.jpg --es finishes GOCCIA,CRISTALLO,VETRO; sleep 4
  adb exec-out screencap -p > "shot-scene-$n.png"
done
# Fold Widgets' four corners, at 4x2
for r in 0 14 24 32; do
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open widget --es size 380x180 --es finish CARBONIO --es radius $r; sleep 3
  adb exec-out screencap -p > "shot-corners-$r.png"
done
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open widget --es finish VETRO --es radius 24; sleep 2
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed examples; sleep 3
# Settings, from the name
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open settings; sleep 4; shot settings
adb shell input swipe 540 1700 540 500 300; sleep 1; shot settings-lower
adb shell am force-stop $PKG

# A real reminder: a knot due in a minute arrives as a notification with Done and Later
# (Home, not force-stop: Android cancels a force-stopped app's alarms)
adb shell am start -n $PKG/.MainActivity --es add "'in 1 min test knot from the emulator'"; sleep 3
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys alarm | grep -B1 -A4 "com.cerniera.nodo" | head -30 | tee -a walk.txt
sleep 75
adb shell cmd statusbar expand-notifications; sleep 2; shot notification
adb shell dumpsys notification --noredact > notes.txt
grep -q "Test knot from the emulator" notes.txt && note "Reminder arrived as a notification" || note "::error::the reminder did not arrive"

# Before Android asks for location all the time, Nodo says what for
adb shell cmd statusbar collapse; sleep 1
for s in cover:320:823x1920 cover-turned:320:1920x823 main:280:1503x1568; do
  IFS=: read -r name den size <<< "$s"; adb shell wm density $den; adb shell wm size $size; sleep 3
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open notice; sleep 4; shot notice-$name
done
adb shell wm density 320; adb shell wm size 823x1920; sleep 3

# What Nodo shares, it shares with the family alone: the adb shell stands in for any other app
for path in apps next; do
  adb shell content query --uri content://com.cerniera.nodo.cues/$path 2>&1 | tee refused-$path.txt | grep -q "shared with Cerniera's apps only" && note "A stranger asking for /$path is refused" || note "::error::a stranger asking for /$path was not refused: $(head -c 200 refused-$path.txt)"
done
# With no Fold Taskbar on the phone, "when I open Settings" is only words: nothing could untie it
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es add "'next time I open Settings check the wifi'"; sleep 3
thread() { adb shell run-as $PKG cat shared_prefs/nodo.xml | python3 -c "
import sys, re, json, html
m = re.search(r'name=\"knots\">(.*?)</string>', sys.stdin.read(), re.S)
for k in json.loads(html.unescape(m.group(1))) if m else []: print(k['id'], k.get('cue', '-'), k['text'], sep='|')"; }
thread | grep -q "|-|Next time I open Settings check the wifi" && note "Without Fold Taskbar, an app's knot is plain words" || note "::error::without Fold Taskbar: $(thread | grep -i wifi)"
adb shell am start -n $PKG/.MainActivity --es add "'when I unfold, test the hinge'"; sleep 3
thread | grep -q "|-|When I unfold, test the hinge" && note "Without Fold Taskbar, an unfold is plain words too" || note "::error::without Fold Taskbar: $(thread | grep -i hinge)"
# With it, the knot waits, and the bar's word (through the provider, which checks who is calling) unties it
FT=com.fergusonconsultancy.foldtaskbar
# Work that needs both apps shares a branch name: off main, Fold Taskbar's newest build of the same branch is used if there is one
if [ -z "$FT_URL" ] && [ "${GITHUB_REF_NAME:-main}" != main ]; then
  FT_URL=$(curl -sSf "https://api.github.com/repos/cerniera-studio/fold-taskbar/releases?per_page=30" | python3 -c "
import sys, json
for r in json.load(sys.stdin):
    if r['name'].endswith('($GITHUB_REF_NAME)'):
        for a in r['assets']:
            if a['name'] == 'FoldTaskbar.apk': print(a['browser_download_url']); sys.exit()")
fi
note "Fold Taskbar beside: ${FT_URL:-latest}"
if curl -sSfL -o FoldTaskbar.apk "${FT_URL:-https://github.com/cerniera-studio/fold-taskbar/releases/latest/download/FoldTaskbar.apk}"; then
  adb shell wm density 280; adb shell wm size 1503x1568; sleep 3   # the bar shows on the main screen
  adb install -r -g FoldTaskbar.apk >/dev/null
  adb shell appops set $FT SYSTEM_ALERT_WINDOW allow
  adb shell settings put secure enabled_accessibility_services $FT/$FT.TaskbarService; adb shell settings put secure accessibility_enabled 1; sleep 8
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es add "'next time I open Settings check the router'"; sleep 3
  thread | grep -q "|app:com.android.settings|Settings|Check the router" && note "With Fold Taskbar, the knot waits for the app" || note "::error::with Fold Taskbar: $(thread | grep -i router)"
  adb shell input keyevent KEYCODE_HOME; sleep 3; adb logcat -c
  adb shell am start -a android.settings.SETTINGS; sleep 8
  thread | grep -q "|-|Check the router" && note "Opening it untied the knot, by way of the provider" || note "::error::opening Settings did not untie its knot: $(thread | grep -i router)"
  adb logcat -d | grep -iE "Nodo's knots are shared|moment app" | head -5 | sed 's/^/  /' >> walk.txt

  # Spiegato (31 Dec 2026): a knot that waits for the next unfold. The emulator folds by changing size,
  # as the Fold's display does; the bar's note of when it was folded is put back 40 minutes, not waited for
  fold() { adb shell wm density 320; adb shell wm size 823x1920; sleep 5; }
  unfold() { adb shell wm density 280; adb shell wm size 1503x1568; sleep 8; }
  bar() { adb shell run-as $FT cat shared_prefs/fold_taskbar_log.xml | tr -d '\r' | sed 's/&#10;/\n/g' | grep -iE "nodo|started" | tail -6; }
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es add "'when I unfold, book the train'"; sleep 3
  thread | grep -q "|unfold|Book the train" && note "Spiegato: the knot waits for the next unfold" || note "::error::Spiegato: $(thread | grep -i train)"
  adb shell input keyevent KEYCODE_HOME; sleep 3
  fold; unfold
  thread | grep -q "|unfold|Book the train" && note "Spiegato: folded for seconds, it goes on waiting" || note "::error::Spiegato: a short fold untied it: $(thread | grep -i train)"
  adb logcat -d -s Nodo:I | grep -q "unfolded after 0 min" && note "Spiegato: Nodo heard that short unfold" || note "::error::Spiegato: Nodo never heard the short unfold: $(bar)"
  fold
  adb shell run-as $FT cat shared_prefs/fold_taskbar_health.xml > health.xml
  if grep -q folded_since health.xml; then
    adb shell settings delete secure enabled_accessibility_services; adb shell am force-stop $FT; sleep 2
    python3 -c "
import re; s=open('health.xml').read()
open('health.xml','w').write(re.sub(r'(name=\"folded_since\" value=\")(\d+)', lambda m: m[1]+str(int(m[2])-40*60000), s))"
    adb push health.xml /data/local/tmp/health.xml >/dev/null; adb shell chmod 644 /data/local/tmp/health.xml
    adb shell "cat /data/local/tmp/health.xml | run-as $FT sh -c 'cat > shared_prefs/fold_taskbar_health.xml'"
    adb shell settings put secure enabled_accessibility_services $FT/$FT.TaskbarService; adb shell settings put secure accessibility_enabled 1; sleep 8
    unfold; shot spiegato-arrives
    thread | grep -q "|-|Book the train" && note "Spiegato: opened after 40 min folded, it came due (the bar restarted meanwhile)" || note "::error::Spiegato: a long fold did not untie it: $(thread | grep -i train) $(bar)"
    adb shell dumpsys notification --noredact | grep -q "You've unfolded" && note "Spiegato: and said so" || note "::error::Spiegato: no notification"
  else note "::error::Spiegato: the bar did not note the fold"; fi
  # Next unfold among a knot's Later choices, in the four shapes, lit while it waits
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed none; sleep 3
  adb shell am start -n $PKG/.MainActivity --es add "'book the train'"; sleep 3
  for s in main-turned:280:1568x1503 main:280:1503x1568 cover-turned:320:1920x823 cover:320:823x1920; do
    IFS=: read -r name den size <<< "$s"; adb shell wm density $den; adb shell wm size $size; sleep 3
    adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open next; sleep 4; shot spiegato-later-$name
  done
  # The screen's reader can come back empty while the thread is moving: asked again until the choice takes
  for t in 1 2 3 4 5 6; do tap_text "Next unfold"; sleep 2; thread | grep -q "|unfold|Book the train" && break; done; shot spiegato-chosen
  thread | grep -q "|unfold|Book the train" && note "Spiegato: Later, Next unfold sets it" || note "::error::Spiegato: the chip did not set it: $(thread | grep -i train)"
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open settings; sleep 4
  adb shell input swipe 540 1500 540 900 800; sleep 1; shot spiegato-settings
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed examples; sleep 3
  adb shell settings delete secure enabled_accessibility_services; adb shell pm uninstall $FT >/dev/null
  adb shell wm density 320; adb shell wm size 823x1920; sleep 3
else note "::error::Fold Taskbar's release could not be fetched"; fi
adb shell input keyevent KEYCODE_HOME

# Fluido: a knot that waits for home, then the moment (as Wi-Fi reaching home would send it)
adb shell cmd statusbar collapse; sleep 1
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es add "'when I am home, water the plants'"; sleep 4; shot waiting-home
adb shell am start -n $PKG/.MainActivity --es open next; sleep 3; shot waiting-home-detail
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell am broadcast -a com.cerniera.nodo.CUE -p $PKG --es place home; sleep 4
adb shell dumpsys notification --noredact > notes-home.txt
grep -q "Water the plants" notes-home.txt && note "Home knot untied by the moment" || note "::error::the home knot was not untied"
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity; sleep 4; shot after-home
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open settings; sleep 4
for i in 1 2; do adb shell input swipe 540 1700 540 500 300; sleep 1; done; shot settings-moments
adb shell cmd statusbar collapse
adb shell wm size reset; adb shell wm density reset

# Tenuta (18 Dec 2026): weight decides what happens after a knot is ignored. The clock is put at
# midday, so the night rule never hides a return; "age" makes the records older rather than waiting.
h=$((10#$(date -u +%H) - 12)); tz=Etc/GMT; [ $h -ne 0 ] && tz=$(printf 'Etc/GMT%+d' $h)
adb shell cmd alarm set-timezone $tz; note "Tenuta: time zone $(adb shell getprop persist.sys.timezone), $(adb shell date +%H:%M)"
adb shell wm density 320; adb shell wm size 823x1920; sleep 3
shade() { adb shell cmd statusbar expand-notifications; sleep 2; }
sweep() { shade; tap_text "Clear all"; sleep 2; adb shell cmd statusbar collapse; sleep 1; }
posted() { adb shell dumpsys notification --noredact | sed -n '/Notification List/,/^  [A-Z].*:$/p'; }
came() { adb logcat -d -s Nodo:I | grep "came back" | tail -1 | grep -o '[0-9]* knot(s) came back'; }
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed none; sleep 3
adb shell am start -n $PKG/.MainActivity --es add "'in 1 min light one'" --ei weight 1; sleep 1
adb shell am start -n $PKG/.MainActivity --es add "'in 1 min firm one'" --ei weight 2; sleep 1
adb shell am start -n $PKG/.MainActivity --es add "'in 1 min tight one'" --ei weight 3; sleep 1
adb shell am start -n $PKG/.MainActivity --es add "'in 1 min tight two'" --ei weight 3; sleep 1
adb shell input keyevent KEYCODE_HOME; sleep 90
shade; shot tenuta-first; adb shell cmd statusbar collapse
adb logcat -d -s Nodo:I | grep -c "notifying" | sed 's/^/  Tenuta: knots that spoke when due (with the two before): /' >> walk.txt
sweep
posted | grep -q "ight one" && note "::error::Tenuta: the first notifications were not cleared" || note "Tenuta: the four swiped away"
adb logcat -c
adb shell am start -n $PKG/.MainActivity --ei age 16; sleep 2; adb shell input keyevent KEYCODE_HOME; sleep 8
got=$(came); [ "$got" = "3 knot(s) came back" ] && note "Tenuta: after 15 min, Firm and both Tight came back together" || note "::error::Tenuta: first return was '$got', wanted 3 knots"
posted > notes-tenuta.txt
grep -q "3 knots still tied" notes-tenuta.txt && note "Tenuta: one summary, 3 knots still tied" || note "::error::Tenuta: no shared summary"
grep -q "Light one" notes-tenuta.txt && note "::error::Tenuta: Light came back" || note "Tenuta: Light stayed quiet"
shade; shot tenuta-return; adb shell cmd statusbar collapse; sweep
adb logcat -c
adb shell am start -n $PKG/.MainActivity --ei age 31; sleep 2; adb shell input keyevent KEYCODE_HOME; sleep 8
got=$(came); [ "$got" = "2 knot(s) came back" ] && note "Tenuta: after 30 more, only the Tight two" || note "::error::Tenuta: second return was '$got', wanted 2 knots"
# One tied off in Nodo: its notification goes and it stays gone
adb shell am start -n $PKG/.MainActivity --ei knot 3; sleep 3; shot tenuta-tight
adb shell input swipe 540 1500 540 700 300; sleep 1; tap_text "Done"; sleep 2
adb logcat -c
adb shell am start -n $PKG/.MainActivity --ei age 61; sleep 2; adb shell input keyevent KEYCODE_HOME; sleep 8
got=$(came); [ "$got" = "1 knot(s) came back" ] && note "Tenuta: one tied off, the other still returns" || note "::error::Tenuta: third return was '$got', wanted 1 knot"
posted | grep -q "Tight one" && note "::error::Tenuta: a finished knot is still in the shade" || note "Tenuta: the finished knot left the shade"
sweep

# Knots that came due while the phone was off: alarms lost, then the restart
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed none; sleep 3
adb shell am start -n $PKG/.MainActivity --es add "'in 1 min missed one'"; sleep 1
adb shell am start -n $PKG/.MainActivity --es add "'in 1 min missed two'"; sleep 1
adb shell am force-stop $PKG; sleep 75
adb root; sleep 3; adb wait-for-device
adb shell am broadcast -a android.intent.action.BOOT_COMPLETED --include-stopped-packages -p $PKG; sleep 5
posted | grep -q "2 knots came due while the phone was off" && note "Tenuta: missed knots arrived together after the restart" || note "::error::Tenuta: the missed knots did not arrive"
shade; shot tenuta-missed; adb shell cmd statusbar collapse; sweep
adb unroot; sleep 3; adb wait-for-device

# How a knot looks as it comes back: the example thread, never returned and returned four times, in every shape
for s in cover:320:823x1920 cover-turned:320:1920x823 main:280:1503x1568 main-turned:280:1568x1503; do
  IFS=: read -r name den size <<< "$s"
  adb shell wm density $den; adb shell wm size $size; sleep 3
  for r in 0 4; do
    adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed examples --ei age 1 --ei returns $r; sleep 4; shot tenuta-$name-$r
  done
  adb shell am start -n $PKG/.MainActivity --ei knot 1; sleep 3; shot tenuta-$name-detail
done
adb shell cmd alarm set-timezone UTC
adb shell wm size reset; adb shell wm density reset
# The launcher has been through every shape: start it afresh, or it may hang at the pin dialog
adb shell am force-stop com.google.android.apps.nexuslauncher; sleep 2; adb shell input keyevent HOME; sleep 10; tap_text "Wait"; sleep 2

# Following Fold Widgets' look: install its latest release beside Nodo, and see Nodo's settings read it
FW_URL=https://github.com/cerniera-studio/fold-widgets/releases/latest/download/FoldWidgets.apk
[ -n "$FW_TAG" ] && FW_URL=https://github.com/cerniera-studio/fold-widgets/releases/download/$FW_TAG/FoldWidgets.apk
note "Fold Widgets beside: ${FW_TAG:-latest}"
if ls fw-branch/*.apk >/dev/null 2>&1; then cp fw-branch/*.apk fw.apk; note "Fold Widgets beside: a branch build"; else curl -sfL -o fw.apk "$FW_URL"; fi
if [ -s fw.apk ] && adb install -r fw.apk >/dev/null 2>&1; then
  adb logcat -c
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es open settings; sleep 4
  adb shell input swipe 540 1700 540 300 300; sleep 1; shot follow
  # Since 26 Nov the Kit's Family reads the look and logs it under "Cerniera"
  line=$(adb logcat -d -s Nodo:I Cerniera:I | grep "look" | tail -1)
  case "$line" in
    *"(host)"*|*"from Fold Widgets"*) note "Follows Fold Widgets: ${line#*: }" ;;
    *) note "::error::Nodo did not follow Fold Widgets' look (${line#*look: })" ;;
  esac

  # Where the widget sits, from Fold Widgets' live mode: switch it on, put Nodo's widget on the home
  # screen through the launcher's own dialog, and see Nodo take its seat from what live mode saw
  FW=com.fergusonconsultancy.foldwidgets
  adb shell settings put secure enabled_accessibility_services $FW/$FW.LiveService
  adb shell settings put secure accessibility_enabled 1
  # Both may see the wallpaper image, as on the phone, so live mode can also line it up and measure its tint
  adb shell appops set --uid $FW MANAGE_EXTERNAL_STORAGE allow
  adb shell input keyevent HOME; sleep 2
  adb shell am start -n $PKG/.MainActivity --es open pin; sleep 3
  adb shell uiautomator dump /sdcard/pin.xml >/dev/null 2>&1; adb pull /sdcard/pin.xml pin.xml >/dev/null 2>&1
  shot pin-dialog; cp pin.xml pin-dialog.xml 2>/dev/null
  # The launcher's button: "Add to home screen", "Add" or "Add automatically", whichever it shows
  b=$(tr '>' '\n' < pin.xml | grep -i 'text="add' | grep -o 'bounds="[^"]*"' | tail -1)
  if [ -n "$b" ]; then
    read -r x1 y1 x2 y2 <<< "$(echo "$b" | grep -o '[0-9]*' | tr '\n' ' ')"; adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 )); sleep 3
  fi
  adb logcat -c
  # The launcher puts it on the first page with room, usually the second: go there and rest
  read -r sw sh <<< "$(adb shell wm size | tail -1 | grep -o '[0-9]*x[0-9]*' | tr 'x' ' ')"
  adb shell input keyevent HOME; sleep 2
  adb shell input swipe $(( sw * 85 / 100 )) $(( sh / 2 )) $(( sw * 15 / 100 )) $(( sh / 2 )) 250; sleep 8
  # Once more, now live mode is surely running: back a page and forward again, then rest
  adb shell input swipe $(( sw * 15 / 100 )) $(( sh / 2 )) $(( sw * 85 / 100 )) $(( sh / 2 )) 250; sleep 2
  adb shell input swipe $(( sw * 85 / 100 )) $(( sh / 2 )) $(( sw * 15 / 100 )) $(( sh / 2 )) 250; sleep 8
  shot home-live
  adb shell uiautomator dump /sdcard/home.xml >/dev/null 2>&1; adb pull /sdcard/home.xml home.xml >/dev/null 2>&1
  grep -q 'com.cerniera.nodo:id/root' home.xml && note "Nodo's widget is on the page the launcher shows" || note "Nodo's widget is not on the page shown"
  timeout 20 adb shell "run-as $FW cat shared_prefs/fold_widgets.xml" < /dev/null 2>/dev/null | grep -E 'live_note|follower_seats' | sed 's/^ */  Fold Widgets: /' >> walk.txt
  live=$(adb shell dumpsys accessibility | grep -c LiveService)
  adb logcat -d -s FoldWidgets:I | tail -8 | sed 's/^/  /' >> walk.txt
  seat=$(adb logcat -d -s Nodo:I Cerniera:I | grep "seats" | tail -1)
  case "$seat" in
    *"placed by Fold Widgets"*) note "Seat from live mode: ${seat#*seats: }" ;;
    *) note "::error::Nodo's widget was not placed by live mode (pin dialog: ${b:-not found}, live mode in accessibility: $live)" ;;
  esac
  adb shell settings delete secure enabled_accessibility_services >/dev/null 2>&1
  adb shell pm uninstall $FW >/dev/null 2>&1
fi

adb logcat -d > app-log.txt
if crashed; then echo "::error::Nodo crashed"; grep -A20 "FATAL EXCEPTION" app-log.txt | head -40; exit 1; fi
grep "::error::" walk.txt shapes.txt && exit 1
echo "No crash"

# Pop-up windows, resizing and continuity (19 Nov 2026). It reboots the emulator to turn pop-up
# windows on, so it runs last, with its own log and crash check.
bash tools/windows.sh || exit 1

# Alla lettera (22 Dec 2026): times as they're written, typed a letter at a time with the keyboard
# up, in every shape. After the restart, when the emulator's keyboard is at its steadiest.
bash tools/lettera.sh || exit 1

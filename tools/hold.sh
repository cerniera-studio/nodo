#!/usr/bin/env bash
# Two hands on one thread: while one knot is held under the finger, home is reached and another
# unties itself. Letting go must keep both: the held knot's new time, and the untied knot at now.
# (Before 24 Dec 2026 letting go saved the older thread over it, and the knot went back to waiting.)
# Run by emulator_test.sh on the cover, upright. A line starting ::error:: fails the run.
PKG=com.cerniera.nodo
source tools/emu.sh
out=hold.txt; : > $out
note() { echo "$1" | tee -a $out; }
adb shell wm density 320; adb shell wm size 823x1920; sleep 3
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es seed examples; sleep 5
adb shell am start -n $PKG/.MainActivity --es add "'when I am home, water the tomatoes'"; sleep 3
adb shell am force-stop $PKG; adb shell run-as $PKG rm -f files/layout.json
adb shell am start -n $PKG/.MainActivity; sleep 5
adb shell run-as $PKG cat shared_prefs/nodo.xml > hold-before.xml
read X Y < <(adb shell run-as $PKG cat files/layout.json | python3 -c "import sys,json;b=json.load(sys.stdin)['parts']['next'];print((b[0]+b[2])//2,(b[1]+b[3])//2)")
note "held knot at $X,$Y"
adb logcat -c
adb shell "input motionevent DOWN $X $Y; for i in 1 2 3 4 5 6; do input motionevent MOVE $X \$(($Y + i * 40)); done"
adb shell am broadcast -a com.cerniera.nodo.CUE -p $PKG --es place home >/dev/null; sleep 3
shot hold-held
adb shell run-as $PKG cat shared_prefs/nodo.xml > hold-during.xml
adb shell input motionevent UP $X $((Y + 240)); sleep 3
shot hold-after
adb shell run-as $PKG cat shared_prefs/nodo.xml > hold-after.xml
adb logcat -d -s Nodo:I | grep "moment home" | sed 's/^/  /' >> $out
python3 - <<'PY' | tee -a $out
import re, json, html
def thread(f):
    m = re.search(r'name="knots">(.*?)</string>', open(f).read(), re.S)
    return {k["text"]: k for k in json.loads(html.unescape(m.group(1)))} if m else {}
a, b, c = thread("hold-before.xml"), thread("hold-during.xml"), thread("hold-after.xml")
home = next((t for t in a if "tomatoes" in t), None)
hand = "Book a haircut"
bad = []
if not home or a[home].get("cue") != "home": bad.append("the home knot was not waiting to begin with")
elif b.get(home, {}).get("cue"): bad.append("the home knot did not untie while the other was held, so this proves nothing")
elif home not in c: bad.append("the home knot is gone")
elif c[home].get("cue") or c[home]["due"] != b[home]["due"]: bad.append("letting go put the home knot back to waiting")
if b.get(hand, {}).get("due") != a.get(hand, {}).get("due"): bad.append("the held knot was let go early, so this proves nothing")
if c.get(hand, {}).get("due") == a.get(hand, {}).get("due"): bad.append("the held knot did not move")
if set(a) != set(c): bad.append(f"knots changed: {set(a) ^ set(c)}")
print("::error::Two hands: " + "; ".join(bad) if bad else "::notice::Two hands: the held knot moved and the home knot stayed untied")
PY
adb shell am force-stop $PKG; adb shell cmd statusbar collapse
adb shell wm size reset; adb shell wm density reset
! grep -q "::error::" $out

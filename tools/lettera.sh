#!/usr/bin/env bash
# Alla lettera: in each of the four shapes, words typed into a new knot with the keyboard up. Checks
# from files/layout.json that the time said beside the knot is the one meant, and that now, the knot
# and the line are all on the glass above the keyboard; then that what was said is what is tied.
# Writes lettera.txt; a line starting ::error:: fails the run. Expects the clock to be near midday.
PKG=com.cerniera.nodo
source tools/emu.sh
out=lettera.txt; : > $out
layout() { adb shell run-as $PKG cat files/layout.json 2>/dev/null; }
check() {  # name, words left, time expected (a bar between alternatives)
  layout > layout-now.json
  python3 - "$@" <<'PY' | tee -a lettera.txt
import sys, json
name, want = sys.argv[1], sys.argv[2]
try: d = json.load(open("layout-now.json"))
except Exception: print(f"::error::{name}: no layout recorded"); sys.exit()
line, parts, bad = d.get("line"), d["parts"], []
if not line: print(f"::error::{name}: no line is being typed"); sys.exit()
if want not in line["said"]: bad.append(f"said '{line['said']}', wanted '{want}'")
if not line["read"]: bad.append("nothing was understood")
if not line["keys"]: bad.append("the keyboard never came, so this proves little")
vw, vh = d["view"]; top = line["box"][1]
if line["box"][3] > vh - line["keys"] or line["box"][0] < 0 or line["box"][2] > vw: bad.append(f"the line {line['box']} is not above the keyboard ({line['keys']} of {vh})")
for k in ("now", "worded"):
    if k not in parts: bad.append(f"{k} is not on the thread"); continue
    l, t, r, b = parts[k]
    if l < 0 or t < d["insets"][1] or r > vw or b > top: bad.append(f"{k} at {parts[k]} is off the glass or under the line (top {top})")
print(("::error::" if bad else "::notice::") + f"{name}: " + ("; ".join(bad) if bad else f"'{line['text']}' reads {line['said']}, knot and line in view"))
PY
}
fortnight=$(adb shell date -d @$(( $(adb shell date +%s) + 1209600 )) "+%b" | tr -d '\r')
type_in() { adb shell am force-stop $PKG; adb shell run-as $PKG rm -f files/layout.json; adb shell am start -n $PKG/.MainActivity --es seed examples "${@:2}" --es type "'$1'" >/dev/null; sleep 9; }

for s in cover:320:823x1920 cover-turned:320:1920x823 main:280:1503x1568 main-turned:280:1568x1503; do
  IFS=: read -r name den size <<< "$s"
  adb shell wm density $den; adb shell wm size $size; sleep 3
  i=0
  for pair in "bins out tonight at 10|Today 22:00" "call the bank tomorrow 3|Tomorrow 15:00" "half 3 ring Sam|Today 15:30" "quarter to 9 taxi|Today 20:45" "renew the pass in a fortnight|$fortnight"; do
    i=$((i + 1)); type_in "${pair%%|*}"; shot lettera-$name-$i; check "$name: ${pair%%|*}" "${pair##*|}"
  done
  # Nothing understood: the knot stays where it was tied, with only an outline
  type_in "water the plants"; shot lettera-$name-plain
  # In a knot's detail: only the line shows, and the knot slides there too
  type_in " tomorrow 3" --es open next; shot lettera-$name-detail; check "$name, detail: tomorrow 3" "Tomorrow 15:00"
  adb shell input keyevent KEYCODE_ENTER; sleep 3; shot lettera-$name-detail-tied
done

# What was said is what is tied
adb shell wm density 320; adb shell wm size 823x1920; sleep 3
type_in "bins out tonight at 10"; adb shell input keyevent KEYCODE_ENTER; sleep 2; shot lettera-tied
adb shell run-as $PKG cat shared_prefs/nodo.xml > prefs-lettera.txt
TZH=$(adb shell date +%z | tr -d '\r') python3 - <<'PY' | tee -a lettera.txt
import re, json, html, os, datetime
x = open("prefs-lettera.txt").read(); m = re.search(r'name="knots">(.*?)</string>', x, re.S)
k = [i for i in (json.loads(html.unescape(m.group(1))) if m else []) if i["text"] == "Bins out"]
o = os.environ["TZH"]; tz = datetime.timezone((1 if o[0] == "+" else -1) * datetime.timedelta(hours=int(o[1:3]), minutes=int(o[3:])))
at = datetime.datetime.fromtimestamp(k[0]["due"] / 1000, tz).strftime("%H:%M") if k else None
print("::notice::Tied as said: 'Bins out' at 22:00" if at == "22:00" else f"::error::'Bins out' was tied at {at}, wanted 22:00")
PY
adb shell am force-stop $PKG

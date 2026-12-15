"""Turns build failures into GitHub error annotations (max 10 per step, so the most useful go first)."""
import glob, re, xml.etree.ElementTree as ET

items = []
def add(msg):
    msg = msg.strip()
    if msg and msg not in items:
        items.append(msg)

for f in sorted(glob.glob("app/build/test-results/**/*.xml", recursive=True) + glob.glob("app/build/outputs/androidTest-results/**/*.xml", recursive=True)):
    try:
        root = ET.parse(f).getroot()
    except ET.ParseError:
        continue
    for tc in root.iter("testcase"):
        for fail in list(tc.findall("failure")) + list(tc.findall("error")):
            body = (fail.text or "")
            frames = [l.strip() for l in body.splitlines() if "com.smhsignalpro" in l][:4]
            add(f"TEST {tc.get('classname')}.{tc.get('name')}: {(fail.get('message') or body.splitlines()[0] if body else '')[:700]} | " + " | ".join(frames))

for log in sorted(glob.glob("build-*.log")):
    lines = open(log, errors="replace").read().splitlines()
    for i, l in enumerate(lines):
        if l.startswith("e: ") or l.startswith("ERROR: R8") or re.search(r"\.kt:\d+:\d+ .*error", l, re.I) or "AAPT: error" in l:
            add(f"[{log}] {l}")
        elif l.startswith("* What went wrong"):
            add(f"[{log}] " + " ".join(x.strip() for x in lines[i + 1:i + 4]))

try:
    txt = open("app/build/reports/lint-results.txt", errors="replace").read()
    for m in re.finditer(r"^(\S+:\d+: Error: .*)$", txt, re.M):
        add("LINT " + m.group(1))
except FileNotFoundError:
    pass

for m in items[:9]:
    print("::error::" + m.replace("%", "%25").replace("\r", "").replace("\n", "%0A")[:1500])
if len(items) > 9:
    rest = " || ".join(x[:200] for x in items[9:40])
    print("::error::+%d more: %s" % (len(items) - 9, rest.replace("%", "%25").replace("\n", " ")[:3000]))
print(f"{len(items)} problem(s)")

# Summary notice: test counts and the mirror tests' own report lines.
tot = fails = skipped = 0
skipped_names = []
notes = []
evals = []
for f in sorted(glob.glob("app/build/test-results/**/*.xml", recursive=True) + glob.glob("app/build/outputs/androidTest-results/**/*.xml", recursive=True)):
    try:
        root = ET.parse(f).getroot()
    except ET.ParseError:
        continue
    for tc in root.iter("testcase"):
        tot += 1
        fails += bool(tc.findall("failure") or tc.findall("error"))
        if tc.findall("skipped"):
            skipped += 1; skipped_names.append(tc.get("name"))
    for out in root.iter("system-out"):
        notes += [l.strip() for l in (out.text or "").splitlines() if "MIRROR OK" in l or "coin screen" in l.lower()]
        evals += [l.strip() for l in (out.text or "").splitlines() if l.startswith("EVAL") or l.startswith("GARCH case") or l.startswith("Hurst ") or l.startswith("HMM ") or l.startswith("meta OOS")]
if tot:
    print("::notice::%d tests, %d failed, %d skipped%s. %s" % (tot, fails, skipped, (" (" + ", ".join(skipped_names) + ")") if skipped_names else "", " | ".join(dict.fromkeys(notes))))
if evals:
    # several notices of up to ~3800 characters each, so long evaluations are not cut off
    chunk = ""
    for e in dict.fromkeys(evals):
        if len(chunk) + len(e) + 3 > 3800:
            print("::notice::" + chunk); chunk = ""
        chunk += (" | " if chunk else "") + e
    if chunk:
        print("::notice::" + chunk)

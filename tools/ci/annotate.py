"""Turns build failures into GitHub error annotations so they are visible on the run page."""
import glob, re, xml.etree.ElementTree as ET

seen = set()
def err(msg):
    msg = msg.strip().replace("\n", "%0A")[:900]
    if msg and msg not in seen:
        seen.add(msg)
        print("::error::" + msg)

for log in glob.glob("build-*.log"):
    lines = open(log, errors="replace").read().splitlines()
    for i, l in enumerate(lines):
        if re.match(r"^e: ", l) or "FAILED" in l and "> Task" in l or l.startswith("* What went wrong") or "Lint found" in l \
                or re.search(r"(error|Error):", l) and ("ERROR:" in l or ".kt:" in l or "AAPT" in l or "R8" in l or "Missing class" in l):
            err(f"[{log}] " + "\n".join(lines[i:i + (4 if l.startswith("* What") else 1)]))
        if "Missing class" in l or "Execution failed for task" in l:
            err(f"[{log}] " + "\n".join(lines[i:i + 6]))

for f in glob.glob("app/build/test-results/**/*.xml", recursive=True) + glob.glob("app/build/outputs/androidTest-results/**/*.xml", recursive=True):
    try:
        root = ET.parse(f).getroot()
    except ET.ParseError:
        continue
    for tc in root.iter("testcase"):
        for fail in list(tc.findall("failure")) + list(tc.findall("error")):
            err(f"TEST {tc.get('classname')}.{tc.get('name')}: {(fail.get('message') or '')[:300]}\n{(fail.text or '')[:500]}")

try:
    txt = open("app/build/reports/lint-results.txt", errors="replace").read()
    for m in re.finditer(r"^(\S+:\d+: (?:Error|Warning): .*)$", txt, re.M):
        err("LINT " + m.group(1))
except FileNotFoundError:
    pass
print(f"{len(seen)} problem(s) reported")

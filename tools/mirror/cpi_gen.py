"""Runs the ORIGINAL fetch_cpi() from server.py on synthetic BLS bodies and
writes app/src/test/resources/cpi_mirror.json for the Kotlin Parse.cpi mirror test."""
import json, os, random, sys
sys.path.insert(0, os.path.dirname(__file__))
import server

def series(sid, start, months, base, rng, holes=(), m13=True):
    data, v, y, m = [], base, start, 1
    for i in range(months):
        v *= 1 + rng.uniform(-0.004, 0.009)
        val = "-" if i in holes else "%.3f" % v
        data.append({"year": str(y), "period": "M%02d" % m, "value": val})
        if m == 12 and m13:
            data.append({"year": str(y), "period": "M13", "value": "999.9"})
        m += 1
        if m == 13:
            y, m = y + 1, 1
    data.reverse()
    return {"seriesID": sid, "data": data}

cases = []
for seed in range(40):
    rng = random.Random(seed)
    months = rng.randint(14, 36)
    holes = set(rng.sample(range(months), rng.randint(0, 3))) if seed % 3 else set()
    if seed % 7 == 0:
        holes.add(months - 1)  # latest month missing
    if seed % 6 == 5:
        holes.discard(months - 1); holes.add(months - 2)  # previous month missing -> prev_yoy None
    sa_holes = {months - 1, months - 2} if seed % 4 == 1 else set(sorted(holes)[:1])
    body = {"status": "REQUEST_SUCCEEDED", "Results": {"series": [
        series("CUUR0000SA0", 2023, months, rng.uniform(290, 330), rng, holes),
        series("CUSR0000SA0", 2023, months, rng.uniform(290, 330), rng, sa_holes, m13=False),
    ]}}
    raw = json.dumps(body)
    server.http = lambda *a, **k: (200, raw)
    try:
        out = server.fetch_cpi()
        out.pop("fetched_at"); out.pop("source")
        cases.append({"body": raw, "expected": out})
    except (StopIteration, RuntimeError):
        cases.append({"body": raw, "error": True})
for raw in ['{"status":"REQUEST_NOT_PROCESSED","message":["daily threshold reached"]}',
            '{"status":"REQUEST_SUCCEEDED","Results":{"series":[{"seriesID":"CUUR0000SA0","data":[]}]}}']:
    server.http = lambda *a, **k: (200, raw)
    try:
        server.fetch_cpi(); raise SystemExit("expected failure")
    except RuntimeError:
        cases.append({"body": raw, "error": True})

dst = os.path.join(os.path.dirname(__file__), "../../app/src/test/resources/cpi_mirror.json")
with open(dst, "w") as f:
    json.dump(cases, f, separators=(",", ":"))
print("cases", len(cases))

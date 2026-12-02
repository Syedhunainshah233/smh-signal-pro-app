"""Loads the real Pro chart page in headless Chrome with a fake Android bridge and
exercises data, live updates, indicators, price lines, markers and every drawing tool.
Fails on any JavaScript error. Writes tools/chart-test/out/*.png screenshots."""
import json, math, os, random, sys
from playwright.sync_api import sync_playwright

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
PAGE = "file://" + os.path.join(ROOT, "app/src/main/assets/chart/index.html")
OUT = os.path.join(os.path.dirname(__file__), "out"); os.makedirs(OUT, exist_ok=True)

random.seed(4)
t0 = 1764547200000; p = 97000.0; rows = []
for i in range(1500):
    o = p; p *= math.exp(random.gauss(0.0001, 0.004))
    rows.append({"t": t0 + i * 900000, "o": o, "h": max(o, p) * (1 + random.random() * .002), "l": min(o, p) * (1 - random.random() * .002), "c": p, "v": random.random() * 500})
data = json.dumps({"candles": rows, "barSec": 900})

BRIDGE = """window.__events = {ready: 0, drawings: [], done: 0, cross: 0};
window.Android = { onReady(){ __events.ready++ }, onDrawings(j){ __events.drawings.push(JSON.parse(j)) }, onToolDone(){ __events.done++ }, onCrosshair(p){ __events.cross++ } };"""

errors = []
with sync_playwright() as pw:
    exe = os.environ.get("CHROME") or "/usr/bin/google-chrome"
    b = pw.chromium.launch(executable_path=exe if os.path.exists(exe) else None, args=["--no-sandbox"])
    pg = b.new_page(viewport={"width": 412, "height": 640}, device_scale_factor=2, has_touch=True)
    pg.on("pageerror", lambda e: errors.append(str(e)))
    pg.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)
    pg.add_init_script(BRIDGE)
    # Start with a 0-size page like an Android WebView before layout, then grow it.
    pg.set_viewport_size({"width": 1, "height": 1})
    pg.goto(PAGE)
    pg.wait_for_function("window.__events.ready === 1 && window.SMH")
    pg.set_viewport_size({"width": 412, "height": 640})
    pg.wait_for_timeout(200)
    pg.evaluate("d => SMH.setData(d)", data)
    pg.evaluate("""() => { SMH.setLines(JSON.stringify([{price: 97500, color:'#2EE59D', title:'TP #1'},{price:96500,color:'#FF6B7A',title:'SL #1'},{price:97000,color:'#4C8DFF',title:'LONG #1',width:2},{price:98000,color:'#2EE59D',title:'Signal UP TP',dashed:true}]));
      SMH.setMarkers(JSON.stringify([{t: %d, up:true, below:true, color:'#4C8DFF', text:'Buy'},{t: %d, up:false, below:false, color:'#2EE59D', text:'TP +12.40'}])); }""" % (rows[-40]["t"], rows[-10]["t"]))
    last = dict(rows[-1]); last["c"] *= 1.001; last["h"] = max(last["h"], last["c"])
    pg.evaluate("c => SMH.update(c)", json.dumps(last))
    nxt = dict(last); nxt["t"] += 900000; nxt["o"] = nxt["c"]
    pg.evaluate("c => SMH.update(c)", json.dumps(nxt))
    pg.wait_for_timeout(300)
    pg.screenshot(path=os.path.join(OUT, "1-chart.png"))

    def drag(x1, y1, x2, y2):
        pg.mouse.move(x1, y1); pg.mouse.down(); pg.mouse.move((x1 + x2) / 2, (y1 + y2) / 2, steps=4); pg.mouse.move(x2, y2, steps=4); pg.mouse.up()

    for tool, a in [("trend", (60, 380, 300, 180)), ("ray", (80, 300, 200, 250)), ("rect", (150, 200, 260, 300)), ("fib", (100, 420, 320, 120))]:
        pg.evaluate(f"SMH.setTool('{tool}')"); drag(*a)
    pg.evaluate("SMH.setTool('hline')"); pg.mouse.click(200, 330)
    pg.wait_for_timeout(300)
    n = pg.evaluate("SMH.count()")
    assert n == 5, f"expected 5 drawings, got {n}"
    ev = pg.evaluate("window.__events")
    assert ev["done"] == 5, ev
    saved = ev["drawings"][-1]
    assert [d["type"] for d in saved] == ["trend", "ray", "rect", "fib", "hline"], saved
    pg.screenshot(path=os.path.join(OUT, "2-drawings.png"))

    # a tiny drag must not create a drawing
    pg.evaluate("SMH.setTool('trend')"); drag(200, 200, 203, 202); pg.evaluate("SMH.setTool('none')")
    assert pg.evaluate("SMH.count()") == 5

    # erase the horizontal line by tapping on it
    pg.evaluate("SMH.setTool('erase')"); pg.mouse.click(250, 330); pg.evaluate("SMH.setTool('none')")
    assert pg.evaluate("SMH.count()") == 4, pg.evaluate("SMH.count()")

    # drawings survive a reload (round trip through the bridge JSON)
    pg.evaluate("j => SMH.setDrawings(j)", json.dumps(saved)); assert pg.evaluate("SMH.count()") == 5
    pg.evaluate("SMH.setDrawings('not json')"); assert pg.evaluate("SMH.count()") == 0
    pg.evaluate("j => SMH.setDrawings(j)", json.dumps(saved))

    # indicators off/on and timeframe change (new data set)
    pg.evaluate("SMH.setIndicators({ema:false,vwap:false,volume:false})")
    pg.evaluate("SMH.setIndicators({ema:true,vwap:true,volume:true})")
    small = json.dumps({"candles": [{"t": t0 + i * 3600000, "o": 1.2, "h": 1.25, "l": 1.15, "c": 1.2 + i * 1e-4, "v": 10} for i in range(300)], "barSec": 3600})
    pg.evaluate("d => SMH.setData(d)", small)
    pg.evaluate("SMH.setData(JSON.stringify({candles: [], barSec: 900}))")
    pg.evaluate("d => SMH.setData(d)", data)
    pg.evaluate("SMH.clearDrawings()"); assert pg.evaluate("SMH.count()") == 0
    pg.mouse.move(200, 250); pg.mouse.move(220, 260)
    assert pg.evaluate("window.__events.cross") > 0
    pg.screenshot(path=os.path.join(OUT, "3-final.png"))
    url = pg.evaluate("SMH.snapshot()")
    assert url.startswith("data:image/png;base64,") and len(url) > 5000, url[:40]
    b.close()

if errors:
    print("JS errors:", errors); sys.exit(1)
print("CHART BROWSER OK: data, live updates, lines, markers, 5 drawing tools, erase, save/load, indicators - no JavaScript errors")

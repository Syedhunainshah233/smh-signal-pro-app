#!/usr/bin/env python3
"""
Crypto Signal Engine - local server (Python standard library only, nothing to install)

Run:    python server.py
Open:   http://localhost:8000

Routes:
  /            -> index.html (the engine)
  /api/cpi     -> US CPI data from BLS, cached 6 hours
  /api/proxy   -> Binance / Fear&Greed APIs (avoids browser CORS limits)

Optional: with a free BLS key:  BLS_KEY=xxxx python server.py
"""
import datetime
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
PORT = int(os.environ.get("PORT", "8000"))
BLS_KEY = os.environ.get("BLS_KEY", "")
ALLOWED = {"api.binance.com", "data-api.binance.vision", "fapi.binance.com", "api.alternative.me"}
UA = {"User-Agent": "Mozilla/5.0 (crypto-signal-engine)", "Accept": "application/json"}
CACHE = {}


def http(url, data=None, headers=None, timeout=20):
    h = dict(UA)
    h.update(headers or {})
    req = urllib.request.Request(url, data=data, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def cached(key, ttl, fn):
    now = time.time()
    hit = CACHE.get(key)
    if hit and now - hit[0] < ttl:
        return hit[1]
    val = fn()
    CACHE[key] = (now, val)
    return val


# ---------------- CPI (US Bureau of Labor Statistics) ----------------
def fetch_cpi():
    year = datetime.date.today().year
    payload = {"seriesid": ["CUUR0000SA0", "CUSR0000SA0"],
               "startyear": str(year - 2), "endyear": str(year)}
    if BLS_KEY:
        payload["registrationkey"] = BLS_KEY
    status, raw = http("https://api.bls.gov/publicAPI/v2/timeseries/data/",
                       json.dumps(payload).encode(), {"Content-Type": "application/json"})
    j = json.loads(raw)
    if j.get("status") != "REQUEST_SUCCEEDED":
        raise RuntimeError("; ".join(j.get("message") or ["BLS returned no data (HTTP %s)" % status]))

    def table(series_id):
        out = {}
        for s in j["Results"]["series"]:
            if s["seriesID"] != series_id:
                continue
            for d in s["data"]:
                if not d["period"].startswith("M") or d["period"] == "M13":
                    continue
                try:
                    out[(int(d["year"]), int(d["period"][1:]))] = float(d["value"])
                except ValueError:
                    pass  # "-" means missing data
        return out

    nsa, sa = table("CUUR0000SA0"), table("CUSR0000SA0")
    if not nsa:
        raise RuntimeError("CPI series came back empty")

    def prev(ym):
        y, m = ym
        return (y - 1, 12) if m == 1 else (y, m - 1)

    def yoy(ym):
        a, b = nsa.get(ym), nsa.get((ym[0] - 1, ym[1]))
        return None if a is None or b is None else (a / b - 1) * 100

    months = sorted(nsa.keys(), reverse=True)
    latest = next(m for m in months if yoy(m) is not None)
    p = prev(latest)
    mom = None
    if sa.get(latest) and sa.get(p):
        mom = (sa[latest] / sa[p] - 1) * 100
    hist = []
    ym = latest
    for _ in range(12):
        v = yoy(ym)
        if v is not None:
            hist.append({"date": "%d-%02d" % ym, "yoy": round(v, 2)})
        ym = prev(ym)
    return {
        "source": "BLS CPI-U (All items, US city average)",
        "latest": {"date": "%d-%02d" % latest, "index": nsa[latest],
                   "yoy": round(yoy(latest), 2), "mom": None if mom is None else round(mom, 3)},
        "prev_yoy": None if yoy(p) is None else round(yoy(p), 2),
        "history": hist[::-1],
        "fetched_at": int(time.time()),
    }


# ---------------- Proxy ----------------
def proxy(url):
    u = urllib.parse.urlparse(url)
    if u.scheme != "https" or u.hostname not in ALLOWED:
        return 403, json.dumps({"error": "host not allowed: %s" % u.hostname}).encode()
    ttl = 30 if "klines" in u.path else 10
    if "alternative.me" in u.hostname:
        ttl = 300

    def go():
        st, body = http(url)
        # api.binance.com is blocked in some regions/ISPs -> try the public data mirror
        if st != 200 and u.hostname == "api.binance.com":
            alt = url.replace("https://api.binance.com", "https://data-api.binance.vision", 1)
            st2, body2 = http(alt)
            if st2 == 200:
                return st2, body2
        return st, body

    try:
        st, body = cached(url, ttl, go)
    except Exception as e:  # network error
        CACHE.pop(url, None)
        return 502, json.dumps({"error": str(e)}).encode()
    if st != 200:
        CACHE.pop(url, None)
    return st, body


class Handler(SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=HERE, **kw)

    def send_json(self, status, body):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = urllib.parse.urlparse(self.path)
        if path.path == "/api/cpi":
            try:
                data = cached("cpi", 6 * 3600, fetch_cpi)
                return self.send_json(200, json.dumps(data).encode())
            except Exception as e:
                CACHE.pop("cpi", None)
                return self.send_json(502, json.dumps({"error": str(e)}).encode())
        if path.path == "/api/proxy":
            url = urllib.parse.parse_qs(path.query).get("url", [""])[0]
            st, body = proxy(url)
            return self.send_json(st, body)
        if path.path in ("/", ""):
            self.path = "/index.html"
        if self.path not in ("/index.html",):
            return self.send_error(404)
        return super().do_GET()

    def log_message(self, fmt, *args):
        pass  # keep the terminal quiet


if __name__ == "__main__":
    print("Crypto Signal Engine running at:  http://localhost:%d" % PORT)
    print("Press Ctrl+C to stop")
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()

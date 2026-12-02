/* SMH Pro chart: pure helpers (no DOM). Unit-tested in tools/chart-test/test.js. */
(function (root) {
  "use strict";

  /** EMA seeded with the first value, identical to the engine's Js.ema. */
  function ema(values, n) {
    var out = [];
    if (!values.length) return out;
    var k = 2 / (n + 1), e = values[0];
    out.push(e);
    for (var i = 1; i < values.length; i++) { e = values[i] * k + e * (1 - k); out.push(e); }
    return out;
  }

  /** Rolling VWAP over `win` candles, identical to the engine's Indicators.vwapArr. */
  function vwap(candles, win) {
    var out = [], pv = 0, vv = 0, q = [];
    for (var i = 0; i < candles.length; i++) {
      var r = candles[i], tp = (r.h + r.l + r.c) / 3;
      pv += tp * r.v; vv += r.v; q.push([tp * r.v, r.v]);
      if (q.length > win) { var x = q.shift(); pv -= x[0]; vv -= x[1]; }
      out.push(vv !== 0 && !isNaN(vv) ? pv / vv : r.c);
    }
    return out;
  }

  var FIB = [0, 0.236, 0.382, 0.5, 0.618, 0.786, 1];

  /** Fibonacci retracement prices from p1 (start) to p2 (end). */
  function fibLevels(p1, p2) {
    return FIB.map(function (f) { return { f: f, price: p2 - (p2 - p1) * f }; });
  }

  /** Time <-> logical index for evenly spaced bars (crypto trades 24/7). */
  function timeToLogical(t, t0, barSec) { return (t - t0) / barSec; }
  function logicalToTime(l, t0, barSec) { return Math.round(t0 + l * barSec); }

  /** Distance from point (px,py) to segment (ax,ay)-(bx,by); `ray` extends past b. */
  function distToSegment(px, py, ax, ay, bx, by, ray) {
    var dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
    var t = len === 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / len;
    t = ray ? Math.max(0, t) : Math.max(0, Math.min(1, t));
    var cx = ax + t * dx, cy = ay + t * dy;
    return Math.sqrt((px - cx) * (px - cx) + (py - cy) * (py - cy));
  }

  /** Point where the ray a->b leaves the box [0,w]x[0,h]. */
  function rayEnd(ax, ay, bx, by, w, h) {
    var dx = bx - ax, dy = by - ay;
    if (dx === 0 && dy === 0) return [bx, by];
    var ts = [];
    if (dx > 0) ts.push((w - ax) / dx); else if (dx < 0) ts.push(-ax / dx);
    if (dy > 0) ts.push((h - ay) / dy); else if (dy < 0) ts.push(-ay / dy);
    var t = Math.max(1, Math.min.apply(null, ts.filter(function (v) { return v > 0; }).concat([1e6])));
    return [ax + dx * t, ay + dy * t];
  }

  /** Validates drawings loaded from storage; drops anything malformed. */
  function sanitize(list) {
    var ok = [], types = { trend: 1, ray: 1, hline: 1, rect: 1, fib: 1 };
    if (!Array.isArray(list)) return ok;
    for (var i = 0; i < list.length && ok.length < 200; i++) {
      var d = list[i];
      if (!d || !types[d.type] || !d.p1 || !isFinite(d.p1.t) || !isFinite(d.p1.p)) continue;
      if (d.type !== "hline" && (!d.p2 || !isFinite(d.p2.t) || !isFinite(d.p2.p))) continue;
      ok.push({ id: String(d.id || ("d" + i)), type: d.type, p1: { t: +d.p1.t, p: +d.p1.p }, p2: d.p2 ? { t: +d.p2.t, p: +d.p2.p } : null });
    }
    return ok;
  }

  var api = { ema: ema, vwap: vwap, fibLevels: fibLevels, FIB: FIB, timeToLogical: timeToLogical, logicalToTime: logicalToTime, distToSegment: distToSegment, rayEnd: rayEnd, sanitize: sanitize };
  root.SMHCore = api;
  if (typeof module !== "undefined" && module.exports) module.exports = api;
})(typeof window !== "undefined" ? window : this);

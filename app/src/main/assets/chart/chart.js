/* SMH Pro chart: TradingView Lightweight Charts + our own drawing layer. */
(function () {
  "use strict";
  var LWC = window.LightweightCharts, C = window.SMHCore;
  var bridge = window.Android || { onReady: function () {}, onDrawings: function () {}, onToolDone: function () {}, onCrosshair: function () {} };

  var UP = "#2EE59D", DOWN = "#FF6B7A", BLUE = "#4C8DFF", VIOLET = "#A98BFF", CYAN = "#3DD6F5", GOLD = "#FFC55C";
  var box = document.getElementById("chart");
  var layer = document.getElementById("draw");
  var ctx = layer.getContext("2d");

  var chart = LWC.createChart(box, {
    width: Math.max(1, box.clientWidth), height: Math.max(1, box.clientHeight),
    layout: { background: { type: "solid", color: "#04060B" }, textColor: "#8A97B0", fontSize: 11, attributionLogo: true },
    grid: { vertLines: { color: "#0E1626" }, horzLines: { color: "#0E1626" } },
    crosshair: { mode: LWC.CrosshairMode.Normal, vertLine: { color: "#3A4A6B", labelBackgroundColor: "#13254A" }, horzLine: { color: "#3A4A6B", labelBackgroundColor: "#13254A" } },
    rightPriceScale: { borderColor: "#1A2540", scaleMargins: { top: 0.08, bottom: 0.22 } },
    timeScale: { borderColor: "#1A2540", timeVisible: true, secondsVisible: false, rightOffset: 8, barSpacing: 8 },
    kineticScroll: { touch: true, mouse: false },
    // Vertical finger moves scroll the app page; horizontal moves pan the chart, pinch zooms.
    handleScroll: { mouseWheel: true, pressedMouseMove: true, horzTouchDrag: true, vertTouchDrag: false },
    handleScale: { pinch: true, axisPressedMouseMove: true },
  });
  var candles = chart.addSeries(LWC.CandlestickSeries, { upColor: UP, downColor: DOWN, borderUpColor: UP, borderDownColor: DOWN, wickUpColor: UP, wickDownColor: DOWN, priceLineColor: GOLD });
  var volume = chart.addSeries(LWC.HistogramSeries, { priceScaleId: "vol", priceFormat: { type: "volume" }, lastValueVisible: false, priceLineVisible: false });
  chart.priceScale("vol").applyOptions({ scaleMargins: { top: 0.82, bottom: 0 } });
  var ema20 = chart.addSeries(LWC.LineSeries, { color: BLUE, lineWidth: 2, lastValueVisible: false, priceLineVisible: false, crosshairMarkerVisible: false });
  var ema50 = chart.addSeries(LWC.LineSeries, { color: VIOLET, lineWidth: 2, lastValueVisible: false, priceLineVisible: false, crosshairMarkerVisible: false });
  var vwapS = chart.addSeries(LWC.LineSeries, { color: CYAN, lineWidth: 1, lineStyle: 2, lastValueVisible: false, priceLineVisible: false, crosshairMarkerVisible: false });
  var markers = LWC.createSeriesMarkers(candles, []);

  var data = [], barSec = 900, t0 = 0, priceLines = [], show = { ema: true, vwap: true, volume: true };
  var drawings = [], tool = "none", draft = null, scheduled = false;

  /** Redraw the drawing layer once on the next frame (no busy loop, so touch stays smooth). */
  function invalidate() {
    if (scheduled) return;
    scheduled = true;
    requestAnimationFrame(function () { scheduled = false; render(); });
  }

  function precisionFor(p) { return p >= 1000 ? 2 : p >= 1 ? 3 : p >= 0.01 ? 5 : 8; }

  function bar(r) { return { time: r.t, open: r.o, high: r.h, low: r.l, close: r.c }; }
  function vol(r) { return { time: r.t, value: r.v, color: r.c >= r.o ? "rgba(46,229,157,0.35)" : "rgba(255,107,122,0.35)" }; }

  function refreshIndicators() {
    var closes = data.map(function (r) { return r.c; });
    var e20 = C.ema(closes, 20), e50 = C.ema(closes, 50), vw = C.vwap(data, Math.min(data.length, 96));
    ema20.setData(show.ema ? data.map(function (r, i) { return { time: r.t, value: e20[i] }; }) : []);
    ema50.setData(show.ema ? data.map(function (r, i) { return { time: r.t, value: e50[i] }; }) : []);
    vwapS.setData(show.vwap ? data.map(function (r, i) { return { time: r.t, value: vw[i] }; }) : []);
    volume.setData(show.volume ? data.map(vol) : []);
  }

  // ------------------------------------------------------------ drawing layer
  function xOf(t) { var c = chart.timeScale().logicalToCoordinate(C.timeToLogical(t, t0, barSec)); return c === null ? null : c; }
  function yOf(p) { var c = candles.priceToCoordinate(p); return c === null ? null : c; }
  function ptOf(x, y) {
    var l = chart.timeScale().coordinateToLogical(x), p = candles.coordinateToPrice(y);
    if (l === null || p === null) return null;
    return { t: C.logicalToTime(l, t0, barSec), p: p };
  }

  function resizeLayer() {
    var dpr = window.devicePixelRatio || 1;
    // Do not rely on autoSize alone: older Android WebViews lay out late. Size the chart ourselves.
    var w = box.clientWidth, h = box.clientHeight;
    if (w > 0 && h > 0) chart.resize(w, h);
    layer.width = Math.round(box.clientWidth * dpr);
    layer.height = Math.round(box.clientHeight * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    invalidate();
  }

  function plotWidth() { return box.clientWidth - chart.priceScale("right").width(); }

  function label(text, x, y, color) {
    ctx.font = "11px sans-serif";
    var w = ctx.measureText(text).width + 8;
    ctx.fillStyle = color; ctx.globalAlpha = 0.9; ctx.fillRect(x, y - 9, w, 18); ctx.globalAlpha = 1;
    ctx.fillStyle = "#04060B"; ctx.fillText(text, x + 4, y + 4);
  }

  function drawOne(d, preview) {
    var w = plotWidth(), h = box.clientHeight;
    var x1 = xOf(d.p1.t), y1 = yOf(d.p1.p);
    if (y1 === null) return;
    var color = d.type === "fib" ? GOLD : BLUE;
    ctx.strokeStyle = color; ctx.lineWidth = 2; ctx.setLineDash(preview ? [6, 4] : []);
    if (d.type === "hline") {
      ctx.beginPath(); ctx.moveTo(0, y1); ctx.lineTo(w, y1); ctx.stroke();
      label(d.p1.p.toFixed(precisionFor(d.p1.p)), 4, y1, color);
      return;
    }
    if (!d.p2 || x1 === null) return;
    var x2 = xOf(d.p2.t), y2 = yOf(d.p2.p);
    if (x2 === null || y2 === null) return;
    if (d.type === "trend" || d.type === "ray") {
      var e = d.type === "ray" ? C.rayEnd(x1, y1, x2, y2, w, h) : [x2, y2];
      ctx.beginPath(); ctx.moveTo(x1, y1); ctx.lineTo(e[0], e[1]); ctx.stroke();
      ctx.fillStyle = color;
      [[x1, y1], [x2, y2]].forEach(function (p) { ctx.beginPath(); ctx.arc(p[0], p[1], 4, 0, Math.PI * 2); ctx.fill(); });
    } else if (d.type === "rect") {
      ctx.fillStyle = "rgba(76,141,255,0.12)";
      ctx.fillRect(Math.min(x1, x2), Math.min(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1));
      ctx.strokeRect(Math.min(x1, x2), Math.min(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1));
    } else if (d.type === "fib") {
      var left = Math.min(x1, x2);
      C.fibLevels(d.p1.p, d.p2.p).forEach(function (lv) {
        var y = yOf(lv.price);
        if (y === null) return;
        ctx.globalAlpha = lv.f === 0 || lv.f === 1 ? 1 : 0.7;
        ctx.beginPath(); ctx.moveTo(left, y); ctx.lineTo(w, y); ctx.stroke();
        ctx.globalAlpha = 1;
        ctx.font = "10px sans-serif"; ctx.fillStyle = GOLD;
        ctx.fillText(lv.f.toFixed(3) + "  " + lv.price.toFixed(precisionFor(lv.price)), left + 4, y - 3);
      });
    }
  }

  function render() {
    // Android lays the WebView out after the script runs, so keep the layer the chart's size.
    var dpr = window.devicePixelRatio || 1;
    if (layer.width !== Math.round(box.clientWidth * dpr) || layer.height !== Math.round(box.clientHeight * dpr)) resizeLayer();
    ctx.clearRect(0, 0, box.clientWidth, box.clientHeight);
    if (!data.length || (!drawings.length && !draft)) return;
    drawings.forEach(function (d) { drawOne(d, false); });
    if (draft) drawOne(draft, true);
  }


  function nearest(x, y) {
    var best = null, bestD = 26;
    drawings.forEach(function (d) {
      var x1 = xOf(d.p1.t), y1 = yOf(d.p1.p), dist = Infinity;
      if (y1 === null) return;
      if (d.type === "hline") dist = Math.abs(y - y1);
      else if (d.p2) {
        var x2 = xOf(d.p2.t), y2 = yOf(d.p2.p);
        if (x1 === null || x2 === null || y2 === null) return;
        if (d.type === "rect") dist = (x >= Math.min(x1, x2) && x <= Math.max(x1, x2) && y >= Math.min(y1, y2) && y <= Math.max(y1, y2)) ? 0 : Infinity;
        else if (d.type === "fib") dist = Math.min.apply(null, C.fibLevels(d.p1.p, d.p2.p).map(function (lv) { var yy = yOf(lv.price); return yy === null || x < Math.min(x1, x2) ? Infinity : Math.abs(y - yy); }));
        else dist = C.distToSegment(x, y, x1, y1, x2, y2, d.type === "ray");
      }
      if (dist < bestD) { bestD = dist; best = d; }
    });
    return best;
  }

  function save() { bridge.onDrawings(JSON.stringify(drawings)); }

  function pos(ev) { var r = layer.getBoundingClientRect(); return [ev.clientX - r.left, ev.clientY - r.top]; }

  layer.addEventListener("pointerdown", function (ev) {
    if (tool === "none") return;
    ev.preventDefault();
    var xy = pos(ev);
    if (tool === "erase") {
      var hit = nearest(xy[0], xy[1]);
      if (hit) { drawings = drawings.filter(function (d) { return d !== hit; }); save(); invalidate(); }
      return;
    }
    var p = ptOf(xy[0], xy[1]);
    if (!p) return;
    if (tool === "hline") {
      drawings.push({ id: "d" + Date.now(), type: "hline", p1: p, p2: null });
      save(); setTool("none"); bridge.onToolDone(); invalidate();
      return;
    }
    draft = { id: "d" + Date.now(), type: tool, p1: p, p2: p, sx: xy[0], sy: xy[1] };
    layer.setPointerCapture(ev.pointerId);
  });
  layer.addEventListener("pointermove", function (ev) {
    if (!draft) return;
    var xy = pos(ev), p = ptOf(xy[0], xy[1]);
    if (p) { draft.p2 = p; invalidate(); }
  });
  function finish(ev) {
    if (!draft) return;
    var xy = pos(ev);
    if (Math.abs(xy[0] - draft.sx) + Math.abs(xy[1] - draft.sy) > 12) {
      drawings.push({ id: draft.id, type: draft.type, p1: draft.p1, p2: draft.p2 });
      save(); setTool("none"); bridge.onToolDone();
    }
    draft = null; invalidate();
  }
  layer.addEventListener("pointerup", finish);
  layer.addEventListener("pointercancel", function () { draft = null; invalidate(); });

  function setTool(t) {
    tool = t;
    layer.style.pointerEvents = t === "none" ? "none" : "auto";
    document.body.className = t === "none" ? "" : "drawing";
  }

  chart.timeScale().subscribeVisibleLogicalRangeChange(function () { invalidate(); });

  window.addEventListener("resize", resizeLayer);
  if (window.ResizeObserver) new ResizeObserver(resizeLayer).observe(box);
  // The price scale can rescale on new candles; keep drawings aligned (cheap when there are none).
  setInterval(function () { if (drawings.length) invalidate(); }, 1000);
  window.addEventListener("load", resizeLayer);

  // ------------------------------------------------------------ API for Kotlin
  window.SMH = {
    setData: function (json) {
      var o = typeof json === "string" ? JSON.parse(json) : json;
      data = o.candles.map(function (r) { return { t: Math.floor(r.t / 1000), o: r.o, h: r.h, l: r.l, c: r.c, v: r.v }; });
      barSec = o.barSec; t0 = data.length ? data[0].t : 0;
      var last = data.length ? data[data.length - 1].c : 1, pr = precisionFor(last);
      candles.applyOptions({ priceFormat: { type: "price", precision: pr, minMove: Math.pow(10, -pr) } });
      candles.setData(data.map(bar));
      refreshIndicators();
      chart.timeScale().setVisibleLogicalRange({ from: Math.max(0, data.length - 90), to: data.length + 6 });
      invalidate();
    },
    update: function (json) {
      var r = typeof json === "string" ? JSON.parse(json) : json;
      var row = { t: Math.floor(r.t / 1000), o: r.o, h: r.h, l: r.l, c: r.c, v: r.v };
      if (!data.length || row.t < data[data.length - 1].t) return;
      if (row.t === data[data.length - 1].t) data[data.length - 1] = row; else data.push(row);
      candles.update(bar(row));
      if (show.volume) volume.update(vol(row));
      if (show.ema || show.vwap) {
        var closes = data.map(function (x) { return x.c; });
        if (show.ema) {
          ema20.update({ time: row.t, value: C.ema(closes, 20)[closes.length - 1] });
          ema50.update({ time: row.t, value: C.ema(closes, 50)[closes.length - 1] });
        }
        if (show.vwap) { var vw = C.vwap(data, Math.min(data.length, 96)); vwapS.update({ time: row.t, value: vw[vw.length - 1] }); }
      }
      invalidate();
    },
    setIndicators: function (json) {
      var o = typeof json === "string" ? JSON.parse(json) : json;
      show.ema = !!o.ema; show.vwap = !!o.vwap; show.volume = !!o.volume;
      if (data.length) refreshIndicators();
    },
    setLines: function (json) {
      var list = typeof json === "string" ? JSON.parse(json) : json;
      priceLines.forEach(function (l) { candles.removePriceLine(l); });
      priceLines = list.map(function (l) {
        return candles.createPriceLine({ price: l.price, color: l.color, lineWidth: l.width || 1, lineStyle: l.dashed ? 2 : 0, axisLabelVisible: true, title: l.title || "" });
      });
    },
    setMarkers: function (json) {
      var list = typeof json === "string" ? JSON.parse(json) : json;
      markers.setMarkers(list.map(function (m) {
        return { time: Math.floor(m.t / 1000 / barSec) * barSec, position: m.below ? "belowBar" : "aboveBar", color: m.color, shape: m.up ? "arrowUp" : "arrowDown", text: m.text || "" };
      }).sort(function (a, b) { return a.time - b.time; }));
    },
    setTool: setTool,
    setDrawings: function (json) {
      try { drawings = C.sanitize(typeof json === "string" ? JSON.parse(json) : json); } catch (e) { drawings = []; }
      invalidate();
    },
    clearDrawings: function () { drawings = []; save(); invalidate(); },
    fit: function () { chart.timeScale().scrollToRealTime(); },
    resize: function () { resizeLayer(); },
    size: function () { return [box.clientWidth, box.clientHeight]; },
    debug: function () {
      return JSON.stringify({ box: [box.clientWidth, box.clientHeight], win: [window.innerWidth, window.innerHeight], doc: [document.documentElement.clientWidth, document.documentElement.clientHeight],
        dpr: window.devicePixelRatio, bars: data.length, layer: [layer.width, layer.height], ro: !!window.ResizeObserver, ua: navigator.userAgent });
    },
    count: function () { return drawings.length; },
    tool: function () { return tool; },
    bars: function () { return data.length; },
    /** PNG of the chart plus drawings (used by tests and could power a "share chart" button). */
    snapshot: function () {
      var c = chart.takeScreenshot(), x = c.getContext("2d");
      if (layer.width > 0 && layer.height > 0) x.drawImage(layer, 0, 0, c.width, c.height);
      var url = c.toDataURL("image/png");
      if (bridge.onSnapshot) bridge.onSnapshot(url);
      return url;
    },
  };

  resizeLayer();
  setTool("none");
  invalidate();
  bridge.onReady();
})();

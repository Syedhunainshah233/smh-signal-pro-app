// Mirror-test fixture generator.
//
// Runs the ORIGINAL browser engine code (tools/mirror/engine.js, extracted
// unchanged from the SMH Signal Pro web engine) on deterministic synthetic
// market data and writes every result to app/src/test/resources/mirror.json.
// The Kotlin unit tests replay the same inputs and must reproduce every number.
//
// Usage: node tools/mirror/gen.js
"use strict";
const fs = require("fs");
const path = require("path");
const vm = require("vm");

const src = fs.readFileSync(path.join(__dirname, "engine.js"), "utf8").split("\n");
// 1-indexed inclusive line ranges, each checked against its expected first line.
const RANGES = [
  [4, 11, "const clip="], [12, 18, "const IV="], [21, 21, "const BASEW="],
  [65, 91, "const ema="], [92, 96, "function regimeOf"], [97, 124, "function pivots"],
  [125, 138, "function factors"], [141, 173, "function techSeries"], [176, 179, "function gauss"],
  [311, 324, "function risk"],
];
let code = "";
for (const [a, b, head] of RANGES) {
  if (!src[a - 1].startsWith(head)) throw new Error(`engine.js line ${a} should start with ${head}: ${src[a - 1].slice(0, 40)}`);
  code += src.slice(a - 1, b).join("\n") + "\n";
}
// The decision block of rescore() (lines 231-242), executed verbatim.
const DEC_FROM = 231, DEC_TO = 242;
if (!src[DEC_FROM - 1].trim().startsWith("const upP=up/R*100")) throw new Error("rescore block moved");
const decisionBody = src.slice(DEC_FROM - 1, DEC_TO).join("\n");
code += `function decideJS(F,score,up,R,C,G_minAcc,htfLabel){const s="X";const G={minAcc:G_minAcc,iv:"x"};const IV={x:{htf:htfLabel}};const near=[];
${decisionBody}
return {dir,why,conv,agree,nf:keys.length,cal,upP,near:near.length>0};}\n`;
code += "this.API={clip,sgn,pct,fmtP,money,avg,std,ema,rma,vwapArr,cvdArr,indicators,regimeOf,weightsFor,pivots,patterns,factors,scoreOf,techSeries,techScore,backtest,gauss,tdist,mc,q,risk,plan,decideJS,IV,PLANS,BASEW,MIN_TRADES,MODEL_P};";

const ctx = { Math: Object.create(Math), Date, console, Infinity, NaN, isFinite, Object, Array, Map, Set, Number, String, JSON };
ctx.G = { coins: {}, funding: {}, whales: {}, liq: {}, cpiScore: 0, fgScore: 0, iv: "15m", plan: "bal", sel: null };
vm.createContext(ctx);
vm.runInContext(code, ctx);
const E = ctx.API;
const G = ctx.G;

function mulberry32(a) {
  return function () {
    a |= 0; a = a + 0x6D2B79F5 | 0;
    let t = Math.imul(a ^ a >>> 15, 1 | a);
    t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t;
    return ((t ^ t >>> 14) >>> 0) / 4294967296;
  };
}
function seedMath(seed) { ctx.Math.random = mulberry32(seed); }

// ---------- synthetic candles ----------
function genCandles(seed, n, o) {
  const R = mulberry32(seed);
  const g = () => { let u = 0; while (!u) u = R(); return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * R()); };
  let p = o.p0, t = 1700000000000;
  const out = [];
  for (let i = 0; i < n; i++) {
    const open = p;
    let r = o.drift + o.vol * g();
    if (o.revert) r += -o.revert * Math.log(p / o.p0);
    if (o.jumps && R() < o.jumps) r += (R() < .5 ? -1 : 1) * o.vol * 6;
    let close = open * Math.exp(r);
    let high = Math.max(open, close) * (1 + Math.abs(g()) * o.vol * .6);
    let low = Math.min(open, close) * (1 - Math.abs(g()) * o.vol * .6);
    let vol = 1000 * (0.5 + R()) * (o.volSpikes && R() < o.volSpikes ? 4 : 1);
    if (o.flat && i % o.flat.every < o.flat.len) { close = open; high = open; low = open; }
    if (o.zeroVol && R() < o.zeroVol) vol = 0;
    if (o.monoTail && i >= n - o.monoTail) { close = open * 1.003; high = close * 1.001; low = open * 0.999; }
    const tb = vol * Math.min(1, Math.max(0, 0.5 + (close > open ? .15 : close < open ? -.15 : 0) + .1 * g()));
    out.push([t, open, high, low, close, vol, vol * close, tb]);
    p = close; t += 900000;
  }
  return out;
}

// A few hand-made endings that force each candle pattern to appear.
function withEnding(base, kind) {
  const k = base.map(r => r.slice());
  const L = k.length, last = k[L - 3][4];
  const set = (i, o, h, l, c, v) => { const r = k[i]; r[1] = o; r[2] = h; r[3] = l; r[4] = c; if (v != null) { r[5] = v; r[6] = v * c; r[7] = v / 2; } };
  const b = last;
  if (kind === "bullEngulf") { set(L - 3, b, b * 1.002, b * .99, b * .995); set(L - 2, b * .993, b * 1.01, b * .99, b * 1.004); }
  if (kind === "bearEngulf") { set(L - 3, b, b * 1.01, b * .998, b * 1.005); set(L - 2, b * 1.007, b * 1.008, b * .99, b * .996); }
  if (kind === "hammer") { for (let j = L - 8; j < L - 2; j++) set(j, b * (1 - .01 * (j - L + 9)), b * (1 - .01 * (j - L + 9)) * 1.001, b * (1 - .01 * (j - L + 10)) * .999, b * (1 - .01 * (j - L + 10))); const p = k[L - 3][4]; set(L - 2, p, p * 1.0012, p * .985, p * 1.001); }
  if (kind === "star") { set(L - 4, b * 1.03, b * 1.031, b * .999, b); set(L - 3, b * .999, b * 1.001, b * .997, b * .9985); set(L - 2, b, b * 1.03, b * .999, b * 1.025); }
  if (kind === "soldiers") { set(L - 4, b, b * 1.016, b * .999, b * 1.015); set(L - 3, b * 1.015, b * 1.031, b * 1.014, b * 1.03); set(L - 2, b * 1.03, b * 1.046, b * 1.029, b * 1.045, 5000); }
  if (kind === "crows") { set(L - 4, b, b * 1.001, b * .984, b * .985); set(L - 3, b * .985, b * .986, b * .969, b * .97); set(L - 2, b * .97, b * .971, b * .954, b * .955, 5000); }
  if (kind === "doji") { set(L - 2, b, b * 1.01, b * .99, b * 1.0001); }
  return k;
}

const SETS = {
  trend_up: genCandles(11, 1000, { p0: 95000, drift: .0012, vol: .006 }),
  trend_down: genCandles(22, 1000, { p0: 3200, drift: -.0012, vol: .007 }),
  range: genCandles(33, 1000, { p0: 150, drift: 0, vol: .008, revert: .05 }),
  spiky: genCandles(44, 1000, { p0: 0.6, drift: .0002, vol: .015, jumps: .02, volSpikes: .05 }),
  micro: genCandles(55, 600, { p0: 0.00001234, drift: -.0003, vol: .012 }),
  edge: genCandles(66, 400, { p0: 25, drift: .0005, vol: .01, flat: { every: 37, len: 4 }, zeroVol: .05, monoTail: 18 }),
  short: genCandles(77, 120, { p0: 2.5, drift: .001, vol: .01 }),
  tiny: genCandles(88, 40, { p0: 10, drift: 0, vol: .01 }),
};
for (const kind of ["bullEngulf", "bearEngulf", "hammer", "star", "soldiers", "crows", "doji"]) SETS["end_" + kind] = withEnding(genCandles(100 + kind.length, 200, { p0: 50, drift: 0, vol: .008 }), kind);

// ---------- helpers ----------
const fin = x => (typeof x === "number" && !Number.isFinite(x)) ? (Number.isNaN(x) ? "NaN" : x > 0 ? "Infinity" : "-Infinity") : x;
const clean = v => Array.isArray(v) ? v.map(clean) : v && typeof v === "object" ? Object.fromEntries(Object.entries(v).filter(([, x]) => typeof x !== "function").map(([k, x]) => [k, clean(x)])) : fin(v);
const sum = b => ({ n: b.n, w: b.w, wr: b.wr, avgR: b.avgR, pf: b.pf, tp: b.tp, sl: b.sl, exp: b.exp, bucket: b.bucket ?? false });
const checkpoints = n => { const s = new Set(); for (let m = 30; m <= n; m += 23) s.add(m); for (const m of [30, 31, 89, 90, 91, 99, 100, 101, 199, 200, 201, 220, n - 1, n]) if (m >= 30 && m <= n) s.add(m); return [...s].sort((a, b) => a - b); };

const out = { sets: {}, indicators: [], patterns: [], factors: [], weights: {}, backtests: [], techScores: [], mc: [], risk: [], decisions: [], fmt: [], book: [], cpi: [], fg: [], htf: [], vwap: [], cvd: [] };
for (const [name, k] of Object.entries(SETS)) out.sets[name] = k;

// indicators + patterns at many truncation points
for (const [name, k] of Object.entries(SETS)) {
  for (const m of checkpoints(k.length)) out.indicators.push({ set: name, m, ind: E.indicators(k.slice(0, m)) });
  for (let m = 90; m <= k.length; m++) {
    const kk = k.slice(0, m), I = E.indicators(kk), P = E.patterns(kk, I);
    out.patterns.push({ set: name, m, score: P.score, idx: P.idx, list: P.list });
  }
}
out.vwap.push({ set: "spiky", win: 96, v: E.vwapArr(SETS.spiky, 96) }, { set: "edge", win: 50, v: E.vwapArr(SETS.edge, 50) });
out.cvd.push({ set: "edge", v: E.cvdArr(SETS.edge) });
for (const reg of ["Trend", "High-vol", "Range"]) out.weights[reg] = E.weightsFor(reg);

// factors with varied side inputs
const FACTOR_CASES = [
  { funding: null, deriv: null, whales: [], liq: [], book: null, btc: null, cpi: 0, fg: 0 },
  { funding: 0.0001, deriv: { oiChg: 0.03, ls: 1.4, taker: 1.08, oiVal: 5e8 }, whales: [["buy", 3e5], ["buy", 2e5], ["sell", 1e5], ["buy", 4e5]], liq: [["long", 30000], ["short", 90000]], book: 0.42, btc: 0.01, cpi: 0.35, fg: 0.24 },
  { funding: 0.0009, deriv: { oiChg: -0.05 }, whales: [["sell", 1e6], ["sell", 2e6], ["buy", 1e5]], liq: [["long", 5000]], book: -0.8, btc: -0.04, cpi: -0.6, fg: -0.5 },
  { funding: -0.0003, deriv: { ls: 0.7, taker: 0.85 }, whales: Array.from({ length: 14 }, (_, i) => [i % 3 ? "buy" : "sell", 5e4 * (i + 1)]), liq: [["short", 15000], ["short", 9000]], book: 0, btc: 0.002, cpi: 1, fg: -0.8 },
];
for (const [name, k] of Object.entries(SETS)) {
  if (k.length < 60) continue;
  for (const m of [k.length, Math.max(90, k.length - 37)]) {
    const kk = k.slice(0, m), I = E.indicators(kk);
    FACTOR_CASES.forEach((fc, ci) => {
      for (const sym of ["ETHUSDT", "BTCUSDT"]) {
        const now = Date.now();
        G.coins = { [sym]: { k: kk, ind: I, deriv: fc.deriv || undefined, book: fc.book == null ? undefined : { score: fc.book } } };
        if (fc.btc != null && sym !== "BTCUSDT") G.coins.BTCUSDT = { ind: { ret24: fc.btc } };
        G.funding = fc.funding == null ? {} : { [sym]: fc.funding };
        G.whales = { [sym]: fc.whales.map(([side, usd]) => ({ t: now, side, usd })) };
        G.liq = { [sym]: fc.liq.map(([side, usd]) => ({ t: now, side, usd })) };
        G.cpiScore = fc.cpi; G.fgScore = fc.fg;
        const F = E.factors(sym);
        const reg = E.regimeOf(I), w = E.weightsFor(reg);
        out.factors.push({ set: name, m, case: ci, sym, input: fc, f: F.f, hasFut: F.x.hasFut, reg, score: E.scoreOf(F.f, w), pat: F.f.patterns });
      }
    });
  }
}

// backtests + calibration
const plans = Object.entries(E.PLANS);
for (const [name, k] of Object.entries(SETS)) {
  if (k.length < 300) continue;
  for (const H of [6, 12, 15, 16]) for (const [pk, plan] of plans) {
    const B = E.backtest(k, H, plan);
    const calib = [];
    for (const d of [1, -1]) for (const s of [0, .25, .3, .45, .6]) calib.push({ d, s, r: sum(B.calib(d, s)) });
    out.backtests.push({ set: name, H, plan: pk, all: sum(B.all), L: sum(B.L), S: sum(B.S), nowTech: B.nowTech, span: B.span, trades: B.trades.map(t => ({ win: t.win, r: t.r, how: t.how, dir: t.dir, sc: t.sc, t: t.t })), calib });
  }
  const S = E.techSeries(k);
  out.techScores.push({ set: name, v: Array.from({ length: k.length }, (_, i) => E.techScore(S, i)) });
}

// Monte Carlo with a seeded Math.random
const MC_CASES = [[95000, .004, .3, 12, "Range", 1], [0.6, .02, -.5, 16, "High-vol", 2], [3200, .01, 0, 6, "Trend", 3], [1.5, .0001, 1, 15, "Range", 4]];
for (const [last, vol, score, H, reg, seed] of MC_CASES) {
  seedMath(seed);
  const g = Array.from({ length: 20 }, () => E.gauss());
  const t = Array.from({ length: 20 }, () => E.tdist());
  const paths = E.mc(last, vol, score, H, 40, reg);
  out.mc.push({ last, vol, score, H, reg, seed, gauss: g, tdist: t, paths });
}

// risk + plan (uses G.iv / G.plan / BTC candles)
for (const [name, btcName] of [["trend_down", "trend_up"], ["range", "trend_up"], ["spiky", null]]) {
  for (const iv of ["15m", "1h"]) for (const pk of ["bal", "hw", "tr"]) {
    const k = SETS[name], I = E.indicators(k), reg = E.regimeOf(I);
    G.iv = iv; G.plan = pk; G.sel = btcName ? "ETHUSDT" : "BTCUSDT";
    G.coins = btcName ? { BTCUSDT: { k: SETS[btcName], ind: E.indicators(SETS[btcName]) } } : {};
    const score = .2 * (pk === "hw" ? -1 : 1);
    const C = { k, ind: I, score, reg, dir: pk === "tr" ? null : (score > 0 ? "UP" : "DOWN") };
    seedMath(1234);
    const R = E.risk(C);
    const P = E.plan(C, R);
    out.risk.push({ set: name, btc: btcName, iv, plan: pk, score, dir: C.dir, reg, ppy: E.IV[iv].ppy, H: E.IV[iv].H, seed: 1234, R: { annVol: R.annVol, var95: R.var95, cvar: R.cvar, sharpe: R.sharpe, beta: R.beta, corr: R.corr, grade: R.grade, mdd: R.mdd }, sims: R.sims.slice(0, 50), P });
  }
}

// decision rules
const fx = (o) => Object.assign({ trend: 0, momentum: 0, meanrev: 0, volflow: 0, deriv: 0, whale: 0, book: 0, relstr: 0, patterns: 0, macro: 0, sent: 0 }, o);
const strongUp = fx({ trend: .6, momentum: .5, volflow: .4, deriv: .3, whale: .2, patterns: .3, sent: -.15 });
const strongDown = fx({ trend: -.6, momentum: -.5, volflow: -.4, deriv: -.3, book: -.2, macro: .12 });
const mixed = fx({ trend: .6, momentum: -.5, volflow: .4, deriv: -.3, whale: .2, book: -.3 });
const BT = {};
for (const H of [12, 16]) BT[H] = E.backtest(SETS.trend_up, H, E.PLANS.bal);
const btDown = E.backtest(SETS.trend_down, 12, E.PLANS.hw);
const btSmall = E.backtest(SETS.edge.slice(0, 330), 16, E.PLANS.bal);
console.log("small bt trades:", btSmall.all.n, "nowTech", btSmall.nowTech.toFixed(3), "up12 nowTech", BT[12].nowTech.toFixed(3), "down nowTech", btDown.nowTech.toFixed(3));
const DEC = [];
for (const [F, score] of [[strongUp, .32], [strongDown, -.31], [mixed, .2], [strongUp, .1], [fx({}), 0], [strongUp, .15], [strongDown, -.15]])
  for (const [up, R] of [[400, 600], [348, 600], [347, 600], [200, 600], [253, 600], [252, 600], [300, 600]])
    for (const htf of [undefined, .5, -.25, -.2, .2, 0])
      for (const [btName, bt] of [["none", null], ["up12", BT[12]], ["up16", BT[16]], ["downHw", btDown], ["small", btSmall]])
        for (const minAcc of [55, 60, 90]) DEC.push({ F, score, up, R, htf, btName, bt, minAcc });
for (const d of DEC) {
  const r = E.decideJS({ f: d.F }, d.score, d.up, d.R, { htf: d.htf, bt: d.bt || undefined }, d.minAcc, "1h");
  out.decisions.push({ f: d.F, score: d.score, up: d.up, R: d.R, htf: d.htf === undefined ? null : d.htf, bt: d.btName, minAcc: d.minAcc, dir: r.dir, why: r.why, conv: r.conv, agree: r.agree, nf: r.nf, upP: r.upP, near: r.near, cal: r.cal ? sum(r.cal) : null });
}
out.decisionBacktests = { up12: { set: "trend_up", H: 12, plan: "bal" }, up16: { set: "trend_up", H: 16, plan: "bal" }, downHw: { set: "trend_down", H: 12, plan: "hw" }, small: { set: "edge", m: 330, H: 16, plan: "bal" } };

// formatting
const NUMS = [0, 1, -1, 0.5, 1.005, 2.675, 1234.5, 95123.456, 95123.455, 999.9999, 1000, 0.012345, 0.00001234, 0.0000001234, 1e-9, 123456789.125, -0.004, 0.125, 0.375, 99.995, 1e21];
for (const x of NUMS) {
  const r = { x, f0: x.toFixed(0), f2: x.toFixed(2), f3: x.toFixed(3), p4: x === 0 ? null : x.toPrecision(4), sgn: E.sgn(x), pct: E.pct(x), pct1: E.pct(x, 1) };
  if (x >= 0) { r.fmtP = E.fmtP(x); r.money = E.money(x * 1e3); }
  out.fmt.push(r);
}

// order book, cpi, fear & greed, higher timeframe
const R0 = mulberry32(9);
for (let c = 0; c < 6; c++) {
  const mid = [95000, 3200, 0.6, 0.0000123, 150, 2.5][c];
  const bids = Array.from({ length: 100 }, (_, i) => [String(mid * (1 - .0002 * (i + 1))), String((R0() * 5 + .01).toFixed(4))]);
  const asks = Array.from({ length: 100 }, (_, i) => [String(mid * (1 + .0002 * (i + 1))), String((R0() * 5 * (c % 2 ? 2 : .5) + .01).toFixed(4))]);
  const d = { bids, asks };
  // verbatim copy of the order-book block in confirm()
  const bb = +d.bids[0][0], ba = +d.asks[0][0], mid2 = (bb + ba) / 2; let b = 0, a = 0;
  for (const [p, qq] of d.bids) if (+p >= mid2 * .99) b += p * qq; for (const [p, qq] of d.asks) if (+p <= mid2 * 1.01) a += p * qq;
  out.book.push({ bids, asks, b, a, spread: (ba - bb) / mid2 * 1e4, score: b + a ? E.clip((b - a) / (b + a) * 1.5, -1, 1) : 0 });
}
for (const [prev, yoy, mom] of [[3.1, 2.9, 0.2], [null, 3, null], [2.5, 3.2, 0.6], [3.0, 3.0, 0.25], [4, 1, -0.4]]) {
  const trend = prev == null ? 0 : prev - yoy; // verbatim from loadCPI()
  out.cpi.push({ prev, yoy, mom, score: E.clip(trend / .3, -1, 1) * .7 + (mom == null ? 0 : E.clip((.25 - mom) / .3, -1, 1) * .3) });
}
for (const v of [0, 10, 28, 50, 72, 100]) out.fg.push({ v, score: E.clip((50 - v) / 50, -1, 1) * .8 });
for (const name of ["trend_up", "trend_down", "range", "spiky"]) {
  const H = E.indicators(SETS[name].slice(0, 200));
  out.htf.push({ set: name, score: E.clip(.6 * E.clip((H.e20 - H.e50) / H.e50 / (H.vol * 2), -1, 1) + .4 * E.clip(H.hist / (H.last * H.vol * .5), -1, 1), -1, 1) });
}

const dest = path.join(__dirname, "..", "..", "app", "src", "test", "resources", "mirror.json");
fs.writeFileSync(dest, JSON.stringify(clean(out)));
const counts = Object.fromEntries(Object.entries(out).map(([k, v]) => [k, Array.isArray(v) ? v.length : Object.keys(v).length]));
console.log("wrote", dest, (fs.statSync(dest).size / 1e6).toFixed(2) + " MB", JSON.stringify(counts));
const patNames = {}; for (const p of out.patterns) for (const x of p.list) patNames[x.name] = (patNames[x.name] || 0) + 1;
console.log("pattern coverage:", JSON.stringify(patNames));
const dirs = {}; for (const d of out.decisions) { const k = d.dir || d.why.replace(/[0-9.%()/]+/g, "#"); dirs[k] = (dirs[k] || 0) + 1; }
console.log("decision coverage:", JSON.stringify(dirs));

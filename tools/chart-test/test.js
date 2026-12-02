// Mirror + unit tests for the Pro chart helpers (app/src/main/assets/chart/core.js).
// EMA and VWAP must equal the original browser engine bit for bit.
const fs = require("fs"), vm = require("vm"), path = require("path"), assert = require("assert");
const root = path.join(__dirname, "..", "..");
const core = require(path.join(root, "app/src/main/assets/chart/core.js"));
const engine = fs.readFileSync(path.join(root, "tools/mirror/engine.js"), "utf8");
const pick = (re) => { const m = engine.match(re); assert(m, "engine function not found: " + re); return m[0]; };
const ctx = {};
vm.runInNewContext(pick(/const ema=\(a,n\)=>\{.*?\};/) + "\n" + pick(/function vwapArr\(k,win\)\{.*?return o\}/) + "\nthis.ema=ema;this.vwapArr=vwapArr;", ctx);

let seed = 12345; const rnd = () => { seed = (seed * 1103515245 + 12345) % 2147483648; return seed / 2147483648; };
let p = 100, n = 0;
const rows = [], objs = [];
for (let i = 0; i < 3000; i++) {
  const o = p; p *= Math.exp((rnd() - 0.5) * 0.02);
  const h = Math.max(o, p) * (1 + rnd() * 0.004), l = Math.min(o, p) * (1 - rnd() * 0.004), v = i % 97 === 0 ? 0 : rnd() * 1000;
  rows.push([i, o, h, l, p, v]); objs.push({ t: i, o, h, l, c: p, v });
}
const closes = objs.map((r) => r.c);
for (const len of [9, 20, 50, 200]) {
  const a = core.ema(closes, len), b = ctx.ema(closes, len);
  for (let i = 0; i < a.length; i++) assert.strictEqual(a[i], b[i], `ema${len}[${i}]`); n += a.length;
}
for (const win of [20, 96, 500]) {
  const a = core.vwap(objs, win), b = ctx.vwapArr(rows, win);
  for (let i = 0; i < a.length; i++) assert.strictEqual(a[i], b[i], `vwap${win}[${i}]`); n += a.length;
}
assert.deepStrictEqual(core.ema([], 5), []);

const f = core.fibLevels(100, 200);
assert.deepStrictEqual(f.map((x) => x.f), [0, 0.236, 0.382, 0.5, 0.618, 0.786, 1]);
assert.strictEqual(f[0].price, 200); assert.strictEqual(f[6].price, 100); assert.strictEqual(f[3].price, 150);

assert.strictEqual(core.timeToLogical(1800, 0, 900), 2);
assert.strictEqual(core.logicalToTime(2.4, 0, 900), 2160);
assert.strictEqual(core.logicalToTime(core.timeToLogical(123456, 1000, 60), 1000, 60), 123456);

assert.strictEqual(core.distToSegment(5, 5, 0, 0, 10, 0, false), 5);
assert.strictEqual(core.distToSegment(15, 0, 0, 0, 10, 0, false), 5);
assert.strictEqual(core.distToSegment(15, 0, 0, 0, 10, 0, true), 0);
assert.strictEqual(core.distToSegment(-3, 4, 0, 0, 10, 0, true), 5);

assert.deepStrictEqual(core.rayEnd(0, 0, 10, 0, 100, 50), [100, 0]);
assert.deepStrictEqual(core.rayEnd(10, 10, 20, 20, 100, 50), [50, 50]);
assert.deepStrictEqual(core.rayEnd(5, 5, 5, 5, 100, 50), [5, 5]);

const s = core.sanitize([
  { id: "a", type: "trend", p1: { t: 1, p: 2 }, p2: { t: 3, p: 4 } },
  { type: "hline", p1: { t: 1, p: 9 } },
  { type: "bad", p1: { t: 1, p: 2 } },
  { type: "rect", p1: { t: 1, p: 2 } },
  null, { type: "fib", p1: { t: "x", p: 2 }, p2: { t: 1, p: 1 } },
]);
assert.strictEqual(s.length, 2); assert.strictEqual(s[1].p2, null); assert.strictEqual(s[1].id, "d1");
assert.deepStrictEqual(core.sanitize("nope"), []);
console.log(`CHART MIRROR OK ${n}/${n} EMA/VWAP values identical to the browser engine; helper tests passed`);

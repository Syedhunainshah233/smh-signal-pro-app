package com.smhsignalpro.app.engine

enum class Plan(val key: String, val tp: Double, val sl: Double, val title: String) {
    BALANCED("bal", 2.0, 1.5, "Balanced"),
    HIGH_WIN("hw", 1.0, 2.0, "High win-rate"),
    TREND_RIDER("tr", 3.0, 1.5, "Trend rider");

    companion object {
        fun of(key: String?): Plan = values().firstOrNull { it.key == key } ?: BALANCED
    }
}

data class Trade(val win: Boolean, val r: Double, val how: String, val dir: Int, val sc: Double, val t: Long, val i: Int = -1)

data class BtSummary(
    val n: Int,
    val w: Int,
    val wr: Double,
    val avgR: Double,
    val pf: Double,
    val tp: Int,
    val sl: Int,
    val exp: Int,
    val bucket: Boolean = false,
)

class BacktestResult(
    val trades: List<Trade>,
    /** Technical series the trades were taken on (kept for the v1.1 edge checks). */
    val series: Backtest.Series? = null,
    val all: BtSummary,
    val longs: BtSummary,
    val shorts: BtSummary,
    val nowTech: Double,
    val spanStart: Long?,
    val spanEnd: Long,
) {
    /** The trades [calib] summarises. */
    fun calibTrades(dir: Int, strength: Double, minBucket: Int = 8): List<Trade> {
        val side = trades.filter { it.dir == dir }
        val strong = side.filter { it.sc >= strength * .8 }
        return if (strong.size >= minBucket) strong else side
    }

    /** Win rate of past trades on this side, narrowed to similar strength when 8+ exist. */
    fun calib(dir: Int, strength: Double, minBucket: Int = 8): BtSummary {
        val side = trades.filter { it.dir == dir }
        val strong = side.filter { it.sc >= strength * .8 }
        return if (strong.size >= minBucket) Backtest.summarize(strong).copy(bucket = true) else Backtest.summarize(side).copy(bucket = false)
    }
}

/** Walk-forward backtest on technical factors only (port of JS `techSeries`, `techScore`, `backtest`). */
object Backtest {

    class Series(
        val n: Int,
        val c: List<Double>,
        val h: List<Double>,
        val l: List<Double>,
        val v: List<Double>,
        val e20: List<Double>,
        val e50: List<Double>,
        val e200: List<Double>,
        val mac: List<Double>,
        val sg: List<Double>,
        val rsi: List<Double>,
        val atr: List<Double>,
        val vol: List<Double>,
        val z: List<Double>,
        val dl: List<Double>,
        val cv: List<Double>,
        val ob: List<Double>,
    ) {
        fun vs(i: Int): Double {
            var s = 0.0
            for (j in maxOf(0, i - 19)..i) s += v[j]
            return Js.or(s, 1.0)
        }
    }

    fun series(k: List<Candle>): Series {
        val n = k.size
        val c = k.map { it.c }
        val h = k.map { it.h }
        val l = k.map { it.l }
        val v = k.map { it.v }
        val tb = k.map { it.tb }
        val e20 = Js.ema(c, 20)
        val e50 = Js.ema(c, 50)
        val e200 = Js.ema(c, 200)
        val e12 = Js.ema(c, 12)
        val e26 = Js.ema(c, 26)
        val mac = e12.mapIndexed { i, x -> x - e26[i] }
        val sg = Js.ema(mac, 9)
        val up = arrayListOf(0.0)
        val dn = arrayListOf(0.0)
        val tr = arrayListOf(h[0] - l[0])
        val lr = arrayListOf(0.0)
        for (i in 1 until n) {
            val d = c[i] - c[i - 1]
            up.add(maxOf(d, 0.0)); dn.add(maxOf(-d, 0.0))
            tr.add(maxOf(h[i] - l[i], maxOf(Math.abs(h[i] - c[i - 1]), Math.abs(l[i] - c[i - 1]))))
            lr.add(Js.ln(c[i] / c[i - 1]))
        }
        val ru = Js.rma(up, 14)
        val rd = Js.rma(dn, 14)
        val atr = Js.rma(tr, 14)
        val rsi = ru.mapIndexed { i, u -> if (rd[i] == 0.0) 100.0 else 100 - 100 / (1 + u / rd[i]) }
        val vol = ArrayList<Double>(n)
        val z = ArrayList<Double>(n)
        val dl = ArrayList<Double>(n)
        val cv = ArrayList<Double>(n)
        val ob = ArrayList<Double>(n)
        var s1 = 0.0; var s2 = 0.0; var a1 = 0.0; var a2 = 0.0
        var dsum = 0.0; var vsum = 0.0; var cvd = 0.0; var obv = 0.0
        for (i in 0 until n) {
            s1 += lr[i]; s2 += lr[i] * lr[i]
            if (i >= 100) { s1 -= lr[i - 100]; s2 -= lr[i - 100] * lr[i - 100] }
            val m = minOf(i + 1, 100).toDouble()
            val mean = s1 / m
            vol.add(maxOf(Js.sqrt(maxOf(s2 / m - mean * mean, 0.0)), 1e-4))
            a1 += c[i]; a2 += c[i] * c[i]
            if (i >= 20) { a1 -= c[i - 20]; a2 -= c[i - 20] * c[i - 20] }
            val mm = minOf(i + 1, 20).toDouble()
            val mu = a1 / mm
            val sd = Js.or(Js.sqrt(maxOf(a2 / mm - mu * mu, 0.0)), c[i] * 1e-4)
            z.add((c[i] - mu) / sd)
            val d = 2 * tb[i] - v[i]
            dsum += d; vsum += v[i]
            if (i >= 20) { dsum -= 2 * tb[i - 20] - v[i - 20]; vsum -= v[i - 20] }
            dl.add(if (vsum != 0.0 && !vsum.isNaN()) dsum / vsum else 0.0)
            cvd += d; cv.add(cvd)
            if (i != 0) obv += Js.sign(c[i] - c[i - 1]) * v[i]
            ob.add(obv)
        }
        return Series(n, c, h, l, v, e20, e50, e200, mac, sg, rsi, atr, vol, z, dl, cv, ob)
    }

    fun techScore(s: Series, i: Int): Double {
        val c = s.c[i]
        val vol = s.vol[i]
        val trend = Js.clip(
            .6 * (s.e20[i] - s.e50[i]) / s.e50[i] / (vol * 2) +
                .4 * Js.sign(c - s.e200[i]) * minOf(1.0, Math.abs(c - s.e200[i]) / (c * vol * 5)),
            -1.0, 1.0,
        )
        val roc = Js.ln(c / s.c[maxOf(0, i - 10)]) / (vol * Js.sqrt(10.0))
        val mom = Js.clip(
            .45 * Js.clip((s.mac[i] - s.sg[i]) / (c * vol * .5), -1.0, 1.0) + .3 * Js.clip(roc / 2, -1.0, 1.0) + .25 * Js.clip((s.rsi[i] - 50) / 25, -1.0, 1.0),
            -1.0, 1.0,
        )
        val r = s.rsi[i]
        val zz = s.z[i]
        val mr = Js.clip(
            (if (r > 75) -(r - 75) / 25 else if (r < 25) (25 - r) / 25 else 0.0) +
                (if (Math.abs(zz) > 2) -Js.sign(zz) * minOf(1.0, Math.abs(zz) - 1.5) else 0.0),
            -1.0, 1.0,
        )
        val vs = s.vs(i)
        val vf = Js.clip(
            .4 * Js.clip(s.dl[i] * 3, -1.0, 1.0) +
                .3 * Js.clip((s.cv[i] - s.cv[maxOf(0, i - 20)]) / vs * 3, -1.0, 1.0) +
                .3 * Js.clip((s.ob[i] - s.ob[maxOf(0, i - 20)]) / vs * 2, -1.0, 1.0),
            -1.0, 1.0,
        )
        return Js.clip(.3 * trend + .28 * mom + .14 * mr + .28 * vf, -1.0, 1.0)
    }

    fun summarize(list: List<Trade>): BtSummary {
        val n = list.size
        val w = list.count { it.win }
        var gw = 0.0
        for (t in list) if (t.r > 0) gw += t.r
        var glNeg = 0.0
        for (t in list) if (t.r < 0) glNeg += t.r
        val gl = -glNeg
        val avgR = if (n != 0) Js.avg(list.map { it.r }) else 0.0
        val pf = if (gl != 0.0) gw / gl else if (gw != 0.0) Double.POSITIVE_INFINITY else 0.0
        return BtSummary(
            n = n, w = w, wr = if (n != 0) w.toDouble() / n * 100 else 0.0, avgR = avgR, pf = pf,
            tp = list.count { it.how == "TP" }, sl = list.count { it.how == "SL" }, exp = list.count { it.how == "EXP" },
        )
    }

    fun run(k: List<Candle>, horizon: Int, plan: Plan): BacktestResult {
        val s = series(k)
        val n = s.n
        val trades = ArrayList<Trade>()
        var i = 210
        while (i < n - 1) {
            val sc = techScore(s, i)
            if (Math.abs(sc) >= .25) {
                val dir = if (sc > 0) 1 else -1
                val e = s.c[i]
                val a = s.atr[i]
                val tp = e + dir * plan.tp * a
                val sl = e - dir * plan.sl * a
                var out: Trade? = null
                val end = minOf(n - 1, i + horizon)
                if (end - i < horizon) break
                for (j in i + 1..end) {
                    val hitSL = if (dir > 0) s.l[j] <= sl else s.h[j] >= sl
                    val hitTP = if (dir > 0) s.h[j] >= tp else s.l[j] <= tp
                    if (hitSL) { out = Trade(false, -1.0, "SL", dir, Math.abs(sc), k[i].t, i); break }
                    if (hitTP) { out = Trade(true, plan.tp / plan.sl, "TP", dir, Math.abs(sc), k[i].t, i); break }
                }
                if (out == null) {
                    val r = dir * (s.c[end] - e) / (plan.sl * a)
                    out = Trade(r > 0, r, "EXP", dir, Math.abs(sc), k[i].t, i)
                }
                trades.add(out)
                i += horizon
            } else i++
        }
        return BacktestResult(
            trades = trades,
            series = s,
            all = summarize(trades),
            longs = summarize(trades.filter { it.dir > 0 }),
            shorts = summarize(trades.filter { it.dir < 0 }),
            nowTech = techScore(s, n - 1),
            spanStart = if (k.size > 210) k[210].t else null,
            spanEnd = k.last().t,
        )
    }
}

package com.smhsignalpro.app.engine

/** One Binance candle: open time, OHLC, base volume, quote volume, taker-buy base volume. */
data class Candle(
    val t: Long,
    val o: Double,
    val h: Double,
    val l: Double,
    val c: Double,
    val v: Double,
    val qv: Double,
    val tb: Double,
)

/** Live indicator snapshot for the last candle (port of JS `indicators`). */
data class Ind(
    val n: Int,
    val last: Double,
    val vol: Double,
    val e20: Double,
    val e50: Double,
    val e200: Double,
    val hist: Double,
    val rsi: Double,
    val roc: Double,
    val z: Double,
    val bwPct: Double,
    val adx: Double,
    val atr: Double,
    val pdi: Double,
    val ndi: Double,
    val delta: Double,
    val cvdSlope: Double,
    val obvSlope: Double,
    val vw: Double,
    val vwapDev: Double,
    val vr: Double,
    val rv: Double,
    val mdd: Double,
    val ret24: Double,
    val mean: Double,
)

object Indicators {

    fun vwapArr(k: List<Candle>, win: Int): List<Double> {
        val o = ArrayList<Double>(k.size)
        var pv = 0.0
        var vv = 0.0
        val q = ArrayDeque<DoubleArray>()
        for (r in k) {
            val tp = (r.h + r.l + r.c) / 3
            pv += tp * r.v
            vv += r.v
            q.addLast(doubleArrayOf(tp * r.v, r.v))
            if (q.size > win) { val x = q.removeFirst(); pv -= x[0]; vv -= x[1] }
            o.add(if (vv != 0.0 && !vv.isNaN()) pv / vv else r.c)
        }
        return o
    }

    fun cvdArr(k: List<Candle>): List<Double> {
        var s = 0.0
        return k.map { r -> s += 2 * r.tb - r.v; s }
    }

    fun compute(k: List<Candle>): Ind {
        val n = k.size
        val c = k.map { it.c }
        val h = k.map { it.h }
        val l = k.map { it.l }
        val v = k.map { it.v }
        val last = c[n - 1]
        val lr = ArrayList<Double>(n)
        for (i in 1 until n) lr.add(Js.ln(c[i] / c[i - 1]))
        val rr = Js.slice(lr, -100)
        val vol = maxOf(Js.std(rr), 1e-4)
        val e20 = Js.ema(c, 20).last()
        val e50 = Js.ema(c, 50).last()
        val e200 = Js.ema(c, minOf(200, n - 1)).last()
        val e12 = Js.ema(c, 12)
        val e26 = Js.ema(c, 26)
        val mac = e12.mapIndexed { i, x -> x - e26[i] }
        val sg = Js.ema(mac, 9)
        val hist = mac.last() - sg.last()

        val up = ArrayList<Double>(n)
        val dn = ArrayList<Double>(n)
        for (i in 1 until n) { val d = c[i] - c[i - 1]; up.add(maxOf(d, 0.0)); dn.add(maxOf(-d, 0.0)) }
        val ru = Js.rma(up, 14).last()
        val rd = Js.rma(dn, 14).last()
        val rsi = if (rd == 0.0) 100.0 else 100 - 100 / (1 + ru / rd)
        val roc = Js.ln(last / c[maxOf(0, n - 11)]) / (vol * Js.sqrt(10.0))

        val s20 = Js.slice(c, -20)
        val sma = Js.avg(s20)
        val sd = Js.or(Js.std(s20), last * 1e-4)
        val z = (last - sma) / sd

        val bw = ArrayList<Double>()
        for (i in maxOf(20, n - 100)..n) {
            val w = Js.slice(c, i - 20, i)
            bw.add(4 * Js.std(w) / Js.avg(w))
        }
        val bwNow = bw.last()
        val bwPct = bw.count { it <= bwNow }.toDouble() / bw.size * 100

        val tr = ArrayList<Double>(n)
        val pdm = ArrayList<Double>(n)
        val ndm = ArrayList<Double>(n)
        for (i in 1 until n) {
            val u = h[i] - h[i - 1]
            val d = l[i - 1] - l[i]
            pdm.add(if (u > d && u > 0) u else 0.0)
            ndm.add(if (d > u && d > 0) d else 0.0)
            tr.add(maxOf(h[i] - l[i], maxOf(Math.abs(h[i] - c[i - 1]), Math.abs(l[i] - c[i - 1]))))
        }
        val atrA = Js.rma(tr, 14)
        val sp = Js.rma(pdm, 14)
        val sn = Js.rma(ndm, 14)
        val dx = sp.mapIndexed { i, p ->
            val a = Js.or(atrA[i], 1e-9)
            val pd = 100 * p / a
            val nd = 100 * sn[i] / a
            val s = pd + nd
            if (s != 0.0 && !s.isNaN()) 100 * Math.abs(pd - nd) / s else 0.0
        }
        val adx = Js.rma(dx, 14).last()
        val atr = atrA.last()
        val pdi = 100 * sp.last() / Js.or(atr, 1e-9)
        val ndi = 100 * sn.last() / Js.or(atr, 1e-9)

        val l20 = Js.slice(k, -20)
        var v20raw = 0.0
        for (r in l20) v20raw += r.v
        val v20 = Js.or(v20raw, 1.0)
        var dsum = 0.0
        for (r in l20) dsum = dsum + 2 * r.tb - r.v // JS: s+2*r[7]-r[5], left to right
        val delta = dsum / v20

        val cvd = cvdArr(k)
        val cvdSlope = (cvd.last() - cvd[maxOf(0, n - 21)]) / v20
        var obv = 0.0
        val ob = ArrayList<Double>(n)
        ob.add(0.0)
        for (i in 1 until n) { obv += Js.sign(c[i] - c[i - 1]) * v[i]; ob.add(obv) }
        val obvSlope = (ob.last() - ob[maxOf(0, n - 21)]) / v20

        val vw = vwapArr(k, minOf(n, 96)).last()
        val vwapDev = (last - vw) / (last * vol * 3)
        val vr = Js.avg(Js.slice(v, -3)) / Js.or(Js.avg(Js.slice(v, -23, -3)), 1.0)
        val rv = Js.avg(Js.slice(v, -5)) / Js.or(Js.avg(Js.slice(v, -100)), 1.0)

        var peak = c[0]
        var mdd = 0.0
        for (x in c) { peak = maxOf(peak, x); mdd = minOf(mdd, x / peak - 1) }
        val ret24 = Js.ln(last / c[maxOf(0, n - 25)])

        return Ind(
            n = n, last = last, vol = vol, e20 = e20, e50 = e50, e200 = e200, hist = hist, rsi = rsi,
            roc = roc, z = z, bwPct = bwPct, adx = adx, atr = atr, pdi = pdi, ndi = ndi, delta = delta,
            cvdSlope = cvdSlope, obvSlope = obvSlope, vw = vw, vwapDev = vwapDev, vr = vr, rv = rv,
            mdd = mdd, ret24 = ret24, mean = Js.avg(rr),
        )
    }

    /** Higher-timeframe confirmation score used by `confirm` in the browser engine. */
    fun htfScore(h: Ind): Double = Js.clip(
        .6 * Js.clip((h.e20 - h.e50) / h.e50 / (h.vol * 2), -1.0, 1.0) +
            .4 * Js.clip(h.hist / (h.last * h.vol * .5), -1.0, 1.0),
        -1.0, 1.0,
    )
}

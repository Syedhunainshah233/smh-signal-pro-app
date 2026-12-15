package com.smhsignalpro.app.engine

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI
import java.util.Collections

/**
 * Out-of-sample check of the v1.1 gates on real Binance candles (runs in CI with SMH_EVAL=1).
 *
 * At every candle the old rules would have produced a technical signal (backtest on the previous
 * 2000 candles, at least 12 trades, win rate at least 60%), we record what really happened over the
 * next horizon and whether each v1.1 check would have let it through. Only the past is used for each
 * decision. Futures, order-book and order-flow data have no free history, so the live-only checks
 * (OFI) cannot be measured here.
 */
class RealDataEvaluation {
    private val coins = listOf(
        "BTCUSDT", "ETHUSDT", "SOLUSDT", "XRPUSDT", "BNBUSDT", "DOGEUSDT", "ADAUSDT", "AVAXUSDT", "LINKUSDT", "TRXUSDT",
        "DOTUSDT", "LTCUSDT", "BCHUSDT", "NEARUSDT", "SUIUSDT", "APTUSDT", "ARBUSDT", "OPUSDT", "ATOMUSDT", "UNIUSDT",
    )

    private fun get(url: String): String {
        var last: Exception? = null
        repeat(4) {
            try {
                val c = URI(url).toURL().openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 30000
                return c.inputStream.bufferedReader().readText()
            } catch (e: Exception) { last = e; Thread.sleep(1500) }
        }
        throw last!!
    }

    private fun klines(sym: String, iv: String, total: Int): List<Candle> {
        val out = ArrayList<Candle>()
        var end: Long? = null
        while (out.size < total) {
            val url = "https://data-api.binance.vision/api/v3/klines?symbol=$sym&interval=$iv&limit=1000" + (end?.let { "&endTime=$it" } ?: "")
            val arr = J.parse(get(url)).arr()
            if (arr.isEmpty()) break
            val chunk = arr.map { r ->
                val a = r.arr()
                Candle(a[0].lng(), a[1].str().toDouble(), a[2].str().toDouble(), a[3].str().toDouble(), a[4].str().toDouble(), a[5].str().toDouble(), a[7].str().toDouble(), a[9].str().toDouble())
            }
            out.addAll(0, chunk)
            end = chunk.first().t - 1
            if (chunk.size < 1000) break
        }
        return out.takeLast(total)
    }

    private class Row(
        val r: Double, val win: Boolean, val pass: Map<String, Boolean>, val late: Boolean,
        /** v1.5 candidate filters: signal agrees with BTC's trend / the coin's own long trend, volatility not extreme */
        val btcOk: Boolean, val trendOk: Boolean, val volOk: Boolean,
        /** outcome when entering one candle later, and whether price was still within 0.3 ATR of the signal price */
        val rLate: Double, val winLate: Boolean, val zoneOk: Boolean,
    )

    /** Enter at the next candle's close but keep the signal's own target and stop (what a late user gets). */
    private fun lateOutcome(k: List<Candle>, i: Int, dir: Int, atr: Double, h: Int, plan: Plan): Pair<Boolean, Double> {
        val tp = k[i].c + dir * plan.tp * atr
        val sl = k[i].c - dir * plan.sl * atr
        val e = k[i + 1].c
        val risk = Math.abs(e - sl).coerceAtLeast(1e-12)
        if ((dir > 0 && e <= sl) || (dir < 0 && e >= sl)) return false to -1.0
        if ((dir > 0 && e >= tp) || (dir < 0 && e <= tp)) return false to 0.0
        for (j in i + 2..i + h) {
            val hitSL = if (dir > 0) k[j].l <= sl else k[j].h >= sl
            val hitTP = if (dir > 0) k[j].h >= tp else k[j].l <= tp
            if (hitSL) return false to -1.0
            if (hitTP) return true to Math.abs(tp - e) / risk
        }
        val r = dir * (k[i + h].c - e) / risk
        return (r > 0) to r
    }

    private fun ema(v: DoubleArray, n: Int): DoubleArray {
        val out = DoubleArray(v.size); val a = 2.0 / (n + 1); var e = v[0]
        for (i in v.indices) { e = if (i == 0) v[0] else e + a * (v[i] - e); out[i] = e }
        return out
    }

    /** +1 when EMA50 > EMA200 and EMA50 rising over 10 bars, -1 for the opposite, 0 otherwise. */
    private fun trend(k: List<Candle>): IntArray {
        val c = DoubleArray(k.size) { k[it].c }
        val e50 = ema(c, 50); val e200 = ema(c, 200)
        return IntArray(k.size) { i ->
            if (i < 210) 0
            else if (e50[i] > e200[i] && e50[i] > e50[i - 10]) 1
            else if (e50[i] < e200[i] && e50[i] < e50[i - 10]) -1
            else 0
        }
    }

    private fun outcome(k: List<Candle>, i: Int, dir: Int, atr: Double, h: Int, plan: Plan): Pair<Boolean, Double> {
        val e = k[i].c
        val tp = e + dir * plan.tp * atr
        val sl = e - dir * plan.sl * atr
        for (j in i + 1..i + h) {
            val hitSL = if (dir > 0) k[j].l <= sl else k[j].h >= sl
            val hitTP = if (dir > 0) k[j].h >= tp else k[j].l <= tp
            if (hitSL) return false to -1.0
            if (hitTP) return true to plan.tp / plan.sl
        }
        val r = dir * (k[i + h].c - e) / (plan.sl * atr)
        return (r > 0) to r
    }

    @Test
    fun evaluate() {
        assumeTrue(System.getenv("SMH_EVAL") == "1")
        val plan = Plan.BALANCED
        val window = 2000
        val rows = Collections.synchronizedList(ArrayList<Row>())
        val single = Gate.entries.map { setOf(it) }
        val btc = mapOf("15m" to klines("BTCUSDT", "15m", 3600), "1h" to klines("BTCUSDT", "1h", 3600))
        val btcTrend = btc.mapValues { (_, k) -> val tr = trend(k); k.indices.associate { k[it].t to tr[it] } }
        val jobs = coins.flatMap { c -> listOf(c to ("15m" to 16), c to ("1h" to 12)) }
        jobs.parallelStream().forEach { (sym, tf) ->
            val (iv, h) = tf
            val k = try { klines(sym, iv, 3600) } catch (e: Exception) { println("EVAL-SKIP $sym $iv: ${e.message}"); return@forEach }
            if (k.size < window + 200) return@forEach
            val tr = trend(k)
            var i = window - 1
            while (i < k.size - 1 - h) {
                val win = k.subList(i - window + 1, i + 1)
                val bt = Backtest.run(win, h, plan)
                val tech = bt.nowTech
                if (Math.abs(tech) < .25) { i++; continue }
                val dir = if (tech > 0) 1 else -1
                val cal8 = bt.calib(dir, Math.abs(tech))
                val cal25 = bt.calib(dir, Math.abs(tech), SignalMode.STRICT.minBucket)
                val ok8 = cal8.n >= 12 && cal8.wr >= 60
                val ok25 = cal25.n >= 12 && cal25.wr >= 60
                if (!ok8 && !ok25) { i++; continue }
                val base = EdgeModel.base(bt, h)
                val s = bt.series!!
                val (w, r) = outcome(k, i, dir, s.atr[s.n - 1], h, plan)
                val pass = HashMap<String, Boolean>()
                pass["v1.0"] = ok8
                if (base != null) {
                    val e = EdgeModel.edge(base, bt, dir, plan, 80)
                    for (g in single) pass[g.first().name] = ok8 && Gates.failure(e, null, g) == null
                    pass["v1.1"] = ok8 && Gates.failure(e, null, Gates.DEFAULT) == null
                    pass["all gates"] = ok8 && Gates.failure(e, null, Gate.entries.toSet()) == null
                    val e25 = EdgeModel.edge(base, bt, dir, plan, 80, SignalMode.STRICT.minBucket)
                    pass["app Strict"] = ok25 && Gates.failure(e25, null, SignalMode.STRICT.gates) == null
                    pass["app Standard"] = ok25 && Gates.failure(e25, null, SignalMode.STANDARD.gates) == null
                }
                // v1.5 candidates
                val bt0 = btcTrend[iv]?.get(k[i].t) ?: 0
                val btcOk = sym == "BTCUSDT" || bt0 == 0 || bt0 == dir
                val trendOk = tr[i] == 0 || tr[i] == dir
                val atrNow = s.atr[s.n - 1] / k[i].c
                val atrHist = (maxOf(0, s.n - 200) until s.n).map { s.atr[it] / win[it].c }.sorted()
                val volOk = atrNow <= atrHist[(atrHist.size * 0.9).toInt().coerceAtMost(atrHist.size - 1)]
                val (wl, rl) = lateOutcome(k, i, dir, s.atr[s.n - 1], h, plan)
                val zoneOk = Math.abs(k[i + 1].c - k[i].c) <= 0.3 * s.atr[s.n - 1]
                rows.add(Row(r, w, pass, i >= (window - 1 + k.size - 1 - h) / 2, btcOk, trendOk, volOk, rl, wl, zoneOk))
                i += h
            }
        }
        fun line(name: String, half: Boolean? = null, filter: String = "", f: (Row) -> Boolean = { true }) {
            val sel = rows.filter { it.pass[name] == true && (half == null || it.late == half) && f(it) }
            val n = sel.size
            val wr = if (n > 0) sel.count { it.win } * 100.0 / n else 0.0
            val avg = if (n > 0) sel.sumOf { it.r } / n else 0.0
            println("EVAL $name$filter${when (half) { null -> ""; false -> " (1st half)"; true -> " (2nd half)" }}: ${sel.size} signals, win ${Fmt.fixed(wr, 1)}%, avg ${Fmt.fixed(avg, 3)} R, total ${Fmt.fixed(sel.sumOf { it.r }, 1)} R")
        }
        println("EVAL setup: ${coins.size} coins x 15m+1h, last ~1600 candles each, Balanced plan, decisions use only the previous 2000 candles")
        for (name in listOf("v1.0", "v1.1", "app Strict", "app Standard") + Gate.entries.map { it.name } + listOf("all gates")) line(name)
        for (name in listOf("v1.0", "v1.1", "app Strict", "app Standard")) { line(name, false); line(name, true) }
        // v1.5 candidate filters, each on its own and combined
        val filters = linkedMapOf<String, (Row) -> Boolean>(
            " +BTC" to { it.btcOk }, " +TREND" to { it.trendOk }, " +VOL" to { it.volOk },
            " +BTC+TREND" to { it.btcOk && it.trendOk }, " +BTC+TREND+VOL" to { it.btcOk && it.trendOk && it.volOk },
        )
        for (name in listOf("v1.0", "app Strict", "app Standard")) for ((fn, f) in filters) {
            line(name, null, fn, f); line(name, false, fn, f); line(name, true, fn, f)
        }
        // entering one candle late, with and without the entry-zone rule
        for (name in listOf("v1.0", "app Strict", "app Standard")) {
            for ((lbl, f) in listOf<Pair<String, (Row) -> Boolean>>(" late entry (any)" to { true }, " late entry (in zone)" to { it.zoneOk }, " late entry (missed zone)" to { !it.zoneOk })) {
                val sel = rows.filter { it.pass[name] == true && f(it) }
                val n = sel.size
                println("EVAL $name$lbl: $n signals, win ${Fmt.fixed(if (n > 0) sel.count { it.winLate } * 100.0 / n else 0.0, 1)}%, avg ${Fmt.fixed(if (n > 0) sel.sumOf { it.rLate } / n else 0.0, 3)} R")
            }
        }
    }
}

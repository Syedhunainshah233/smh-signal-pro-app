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
        // v1.6: 20 more liquid coins so results rest on more signals
        "FILUSDT", "ICPUSDT", "INJUSDT", "TIAUSDT", "SEIUSDT", "AAVEUSDT", "ETCUSDT", "HBARUSDT", "XLMUSDT", "RENDERUSDT",
        "PEPEUSDT", "WLDUSDT", "FETUSDT", "SHIBUSDT", "STXUSDT", "IMXUSDT", "ALGOUSDT", "VETUSDT", "GRTUSDT", "TONUSDT",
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
        val btcOk: Boolean,
        /** v1.6 candidates */
        val htf4Ok: Boolean, val volx: Double, val breadthWith: Double, val breadthAgainst: Double, val hourBlock: Int,
        /** exit variants: half off at 1R + stop to entry; stop to entry after 1R; trail by the initial stop after 1R */
        val rPartial: Double, val rBe: Double, val rTrail: Double,
    )

    private fun ivMs(iv: String) = when (iv) { "15m" -> 900_000L; "1h" -> 3_600_000L; "4h" -> 14_400_000L; else -> 86_400_000L }

    /** Trend of the last higher-timeframe candle that had closed by time [t]. */
    private fun closedTrendAt(times: LongArray, trends: IntArray, step: Long, t: Long): Int {
        var lo = 0; var hi = times.size - 1; var best = -1
        while (lo <= hi) { val m = (lo + hi) / 2; if (times[m] + step <= t) { best = m; lo = m + 1 } else hi = m - 1 }
        return if (best < 0) 0 else trends[best]
    }

    /** Exit variants on the same entry, in R (1R = the initial stop distance). mode: 0 partial, 1 break-even, 2 trailing. */
    private fun managed(k: List<Candle>, i: Int, dir: Int, atr: Double, h: Int, plan: Plan, mode: Int): Double {
        val e = k[i].c
        val risk = plan.sl * atr
        val tp = e + dir * plan.tp * atr
        var sl = e - dir * risk
        val oneR = e + dir * risk
        val tpR = plan.tp / plan.sl
        var reached = false
        var banked = 0.0
        var size = 1.0
        for (j in i + 1..i + h) {
            val c = k[j]
            val hitSL = if (dir > 0) c.l <= sl else c.h >= sl
            if (hitSL) return banked + size * (dir * (sl - e) / risk)
            val hitTP = if (dir > 0) c.h >= tp else c.l <= tp
            if (!reached && (if (dir > 0) c.h >= oneR else c.l <= oneR)) {
                reached = true
                if (mode == 0) { banked += 0.5; size = 0.5 }
                sl = e
            }
            if (hitTP) return banked + size * tpR
            if (reached && mode == 2) {
                val trail = if (dir > 0) c.h - risk else c.l + risk
                sl = if (dir > 0) maxOf(sl, trail) else minOf(sl, trail)
            }
        }
        return banked + size * (dir * (k[i + h].c - e) / risk)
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
        // load everything first: per-coin candles for 15m, 1h and 4h
        val data = java.util.concurrent.ConcurrentHashMap<String, List<Candle>>()
        coins.flatMap { c -> listOf("15m", "1h", "4h").map { c to it } }.parallelStream().forEach { (c, iv) ->
            try { data["$c|$iv"] = klines(c, iv, if (iv == "4h") 1500 else 3600) } catch (e: Exception) { println("EVAL-SKIP $c $iv: ${e.message}") }
        }
        val trendOf = data.mapValues { (_, k) -> trend(k) }
        // market breadth: at each candle, the share of coins whose own trend is up / down
        val breadth = HashMap<String, Map<Long, Pair<Double, Double>>>()
        for (iv in listOf("15m", "1h")) {
            val up = HashMap<Long, Int>(); val dn = HashMap<Long, Int>(); val tot = HashMap<Long, Int>()
            for (c in coins) {
                val k = data["$c|$iv"] ?: continue; val tr = trendOf["$c|$iv"]!!
                for (x in k.indices) { if (x < 210) continue; val t = k[x].t; tot.merge(t, 1, Int::plus); if (tr[x] > 0) up.merge(t, 1, Int::plus); if (tr[x] < 0) dn.merge(t, 1, Int::plus) }
            }
            breadth[iv] = tot.mapValues { (t, n) -> (up[t] ?: 0).toDouble() / n to (dn[t] ?: 0).toDouble() / n }
        }
        val btcTrend = listOf("15m", "1h").associateWith { iv -> val k = data["BTCUSDT|$iv"] ?: emptyList(); val tr = trendOf["BTCUSDT|$iv"] ?: IntArray(0); k.indices.associate { k[it].t to tr[it] } }
        val single = Gate.entries.map { setOf(it) }
        val jobs = coins.flatMap { c -> listOf(c to ("15m" to 16), c to ("1h" to 12)) }
        jobs.parallelStream().forEach { (sym, tf) ->
            val (iv, h) = tf
            val k = data["$sym|$iv"] ?: return@forEach
            if (k.size < window + 200) return@forEach
            val k4 = data["$sym|4h"]
            val t4 = k4?.let { l -> LongArray(l.size) { l[it].t } }
            val tr4 = trendOf["$sym|4h"]
            var i = window - 1
            while (i < k.size - 1 - h) {
                val win = k.subList(i - window + 1, i + 1)
                val bt = Backtest.run(win, h, plan)
                val tech = bt.nowTech
                if (Math.abs(tech) < .25) { i++; continue }
                val dir = if (tech > 0) 1 else -1
                val cal8 = bt.calib(dir, Math.abs(tech))
                val ok8 = cal8.n >= 12 && cal8.wr >= 60
                if (!ok8) { i++; continue }
                val base = EdgeModel.base(bt, h)
                val s = bt.series!!
                val atr = s.atr[s.n - 1]
                val (w, r) = outcome(k, i, dir, atr, h, plan)
                val pass = HashMap<String, Boolean>()
                pass["v1.0"] = ok8
                if (base != null) {
                    val e = EdgeModel.edge(base, bt, dir, plan, 80)
                    for (g in single) pass[g.first().name] = ok8 && Gates.failure(e, null, g) == null
                    pass["app Strict"] = ok8 && Gates.failure(e, null, SignalMode.STRICT.gates) == null
                    pass["app Standard"] = ok8 && Gates.failure(e, null, SignalMode.STANDARD.gates) == null
                }
                val decideAt = k[i].t + ivMs(iv)
                val bt0 = btcTrend[iv]?.get(k[i].t) ?: 0
                val btcOk = sym == "BTCUSDT" || bt0 == 0 || bt0 == dir
                val h4 = if (t4 != null && tr4 != null) closedTrendAt(t4, tr4, ivMs("4h"), decideAt) else 0
                val htf4Ok = h4 == 0 || h4 == dir
                val avgVol = (i - 20 until i).sumOf { k[it].v } / 20.0
                val volx = if (avgVol > 0) k[i].v / avgVol else 1.0
                val (bu, bd) = breadth[iv]?.get(k[i].t) ?: (0.0 to 0.0)
                val with = if (dir > 0) bu else bd
                val against = if (dir > 0) bd else bu
                val hourBlock = (((decideAt / 3_600_000L) % 24) / 4).toInt()
                rows.add(Row(r, w, pass, i >= (window - 1 + k.size - 1 - h) / 2, btcOk,
                    htf4Ok, volx, with, against, hourBlock,
                    managed(k, i, dir, atr, h, plan, 0), managed(k, i, dir, atr, h, plan, 1), managed(k, i, dir, atr, h, plan, 2)))
                i += h
            }
        }
        fun stat(sel: List<Row>, rOf: (Row) -> Double = { it.r }): String {
            val n = sel.size
            val wr = if (n > 0) sel.count { rOf(it) > 0 } * 100.0 / n else 0.0
            val avg = if (n > 0) sel.sumOf(rOf) / n else 0.0
            return "$n signals, win ${Fmt.fixed(wr, 1)}%, avg ${Fmt.fixed(avg, 3)} R, total ${Fmt.fixed(sel.sumOf(rOf), 1)} R"
        }
        fun pick(name: String, half: Boolean?, f: (Row) -> Boolean) = rows.filter { it.pass[name] == true && (half == null || it.late == half) && f(it) }
        fun tag(half: Boolean?) = when (half) { null -> ""; false -> " (1st half)"; true -> " (2nd half)" }
        println("EVAL setup: ${coins.size} coins x 15m+1h, decisions use only the previous 2000 candles, Balanced plan, ${rows.size} raw signals")
        for (name in listOf("v1.0", "app Strict", "app Standard")) println("EVAL $name: ${stat(pick(name, null) { true })}")
        // current app = mode + BTC filter; every candidate is added on top of it
        val app: (Row) -> Boolean = { it.btcOk }
        val cands = linkedMapOf<String, (Row) -> Boolean>(
            "" to { true },
            " +HTF4" to { it.htf4Ok },
            " +VOL1.5" to { it.volx >= 1.5 },
            " +VOL1.0" to { it.volx >= 1.0 },
            " +BREADTH" to { it.breadthWith >= 0.5 },
            " +NOT-AGAINST" to { it.breadthAgainst < 0.5 },
            " +HTF4+NOT-AGAINST" to { it.htf4Ok && it.breadthAgainst < 0.5 },
        )
        for (name in listOf("app Strict", "app Standard", "v1.0")) for ((cn, f) in cands) for (half in listOf(null, false, true)) {
            println("EVAL $name+BTC$cn${tag(half)}: ${stat(pick(name, half) { app(it) && f(it) })}")
        }
        // hour-of-day: choose the worst 4-hour UTC block on the 1st half only, then check it on the 2nd half
        for (name in listOf("app Standard", "v1.0")) {
            val first = pick(name, false, app)
            val worst = (0..5).minByOrNull { b -> val sel = first.filter { it.hourBlock == b }; if (sel.size < 5) 0.0 else sel.sumOf { it.r } / sel.size } ?: 0
            for (half in listOf(false, true)) println("EVAL $name+BTC +SKIP-UTC${worst * 4}-${worst * 4 + 4}${tag(half)}: ${stat(pick(name, half) { app(it) && it.hourBlock != worst })}")
        }
        // exits on the same entries (compare avg R, not only win rate)
        for (name in listOf("app Strict", "app Standard", "v1.0")) for (half in listOf(null, false, true)) {
            val sel = pick(name, half, app)
            println("EVAL exits $name+BTC${tag(half)}: fixed ${stat(sel)} | half-off-at-1R ${stat(sel) { it.rPartial }} | breakeven ${stat(sel) { it.rBe }} | trailing ${stat(sel) { it.rTrail }}")
        }
    }
}

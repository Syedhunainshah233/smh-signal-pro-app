package com.smhsignalpro.app.engine

/** Factor names in the exact order the browser engine iterates them. */
object Factor {
    const val TREND = "trend"
    const val MOMENTUM = "momentum"
    const val MEANREV = "meanrev"
    const val VOLFLOW = "volflow"
    const val DERIV = "deriv"
    const val WHALE = "whale"
    const val BOOK = "book"
    const val RELSTR = "relstr"
    const val PATTERNS = "patterns"
    const val MACRO = "macro"
    const val SENT = "sent"

    val ORDER = listOf(TREND, MOMENTUM, MEANREV, VOLFLOW, DERIV, WHALE, BOOK, RELSTR, PATTERNS, MACRO, SENT)

    val TITLES = mapOf(
        TREND to ("Trend" to "EMA 20/50/200 + ADX"),
        MOMENTUM to ("Momentum" to "MACD, ROC, RSI"),
        MEANREV to ("Mean reversion" to "RSI extremes, Bollinger z"),
        VOLFLOW to ("Volume flow" to "Delta, CVD, OBV, VWAP"),
        DERIV to ("Derivatives" to "Funding, OI, L/S, taker, liquidations"),
        WHALE to ("Whale trades" to "Large spot trades, 15 min"),
        BOOK to ("Order book" to "Bid/ask depth ±1%"),
        RELSTR to ("Relative strength" to "vs BTC"),
        PATTERNS to ("Patterns" to "Candles, breakouts, structure"),
        MACRO to ("Macro (CPI)" to "US inflation trend"),
        SENT to ("Sentiment" to "Fear & Greed"),
    )

    val BASE: Map<String, Double> = linkedMapOf(
        TREND to .13, MOMENTUM to .11, MEANREV to .06, VOLFLOW to .11, DERIV to .13, WHALE to .09,
        BOOK to .07, RELSTR to .07, PATTERNS to .09, MACRO to .07, SENT to .07,
    )
}

enum class Regime(val label: String) { TREND("Trend"), HIGH_VOL("High-vol"), RANGE("Range") }

data class Flow(val buy: Double, val sell: Double, val n: Int) {
    /** whaleFlow score: needs 3+ trades, scaled up to 10 trades. */
    val whaleScore: Double get() = if (n < 3) 0.0 else Js.clip((buy - sell) / (buy + sell), -1.0, 1.0) * Js.clip(n / 10.0, 0.0, 1.0)
}

data class LiqFlow(val longs: Double, val shorts: Double, val n: Int) {
    val score: Double get() = if (longs + shorts < 20000) 0.0 else Js.clip((shorts - longs) / (shorts + longs), -1.0, 1.0)
}

data class Deriv(val oiChg: Double? = null, val oiVal: Double? = null, val ls: Double? = null, val taker: Double? = null)

data class FactorInput(
    val symbol: String,
    val candles: List<Candle>,
    val ind: Ind,
    val pattern: PatternResult,
    val funding: Double?,
    val deriv: Deriv?,
    val whale: Flow,
    val liq: LiqFlow,
    val bookScore: Double?,
    val btcRet24: Double?,
    val cpiScore: Double,
    val fgScore: Double,
)

data class Factors(val f: Map<String, Double>, val hasFutures: Boolean)

object Model {

    fun regimeOf(i: Ind): Regime = if (i.adx >= 25) Regime.TREND else if (i.bwPct >= 85) Regime.HIGH_VOL else Regime.RANGE

    fun weightsFor(reg: Regime): Map<String, Double> {
        val w = LinkedHashMap(Factor.BASE)
        when (reg) {
            Regime.TREND -> { w[Factor.TREND] = w[Factor.TREND]!! * 1.35; w[Factor.MOMENTUM] = w[Factor.MOMENTUM]!! * 1.15; w[Factor.MEANREV] = w[Factor.MEANREV]!! * .4 }
            Regime.RANGE -> { w[Factor.TREND] = w[Factor.TREND]!! * .6; w[Factor.MOMENTUM] = w[Factor.MOMENTUM]!! * .8; w[Factor.MEANREV] = w[Factor.MEANREV]!! * 2 }
            Regime.HIGH_VOL -> { w[Factor.DERIV] = w[Factor.DERIV]!! * 1.2; w[Factor.BOOK] = w[Factor.BOOK]!! * 1.2 }
        }
        var s = 0.0
        for (x in w.values) s += x
        for (k in w.keys) w[k] = w[k]!! / s
        return w
    }

    fun factors(x: FactorInput): Factors {
        val i = x.ind
        val trend = Js.clip(
            .5 * (i.e20 - i.e50) / i.e50 / (i.vol * 2) +
                .3 * Js.sign(i.last - i.e200) * minOf(1.0, Math.abs(i.last - i.e200) / (i.last * i.vol * 5)) +
                .2 * Js.clip((i.adx - 20) / 20, 0.0, 1.0) * Js.sign(i.pdi - i.ndi),
            -1.0, 1.0,
        )
        val momentum = Js.clip(
            .4 * Js.clip(i.hist / (i.last * i.vol * .5), -1.0, 1.0) + .35 * Js.clip(i.roc / 2, -1.0, 1.0) + .25 * Js.clip((i.rsi - 50) / 25, -1.0, 1.0),
            -1.0, 1.0,
        )
        val rsiPart = if (i.rsi > 75) -(i.rsi - 75) / 25 else if (i.rsi < 25) (25 - i.rsi) / 25 else 0.0
        val zPart = if (Math.abs(i.z) > 2) -Js.sign(i.z) * minOf(1.0, Math.abs(i.z) - 1.5) else 0.0
        val meanrev = Js.clip(rsiPart + zPart, -1.0, 1.0)
        val volflow = Js.clip(
            (.35 * Js.clip(i.delta * 3, -1.0, 1.0) + .25 * Js.clip(i.cvdSlope * 3, -1.0, 1.0) + .2 * Js.clip(i.obvSlope * 2, -1.0, 1.0) + .2 * Js.clip(i.vwapDev, -1.0, 1.0)) *
                (.8 + .2 * Js.clip(i.vr, 0.0, 2.0)),
            -1.0, 1.0,
        )
        val fr = x.funding
        val fScore = if (fr == null) null else Js.clip(-(fr - 1e-4) / 4e-4, -1.0, 1.0)
        val k = x.candles
        val ref = if (k.size >= 13) k[k.size - 13] else k[0]
        val pc = Js.sign(i.last - ref.c)
        val d = x.deriv
        val oiS = d?.oiChg?.let { Js.clip(it * 20 * pc, -1.0, 1.0) }
        val lsS = d?.ls?.let { Js.clip(-(it - 1) / .8, -1.0, 1.0) }
        val tkS = d?.taker?.let { Js.clip((it - 1) / .3, -1.0, 1.0) }
        val dp = listOf(fScore to .3, oiS to .25, lsS to .15, tkS to .2, (if (x.liq.n != 0) x.liq.score else null) to .1).filter { it.first != null }
        var dw = 0.0
        for (p in dp) dw += p.second
        var dsum = 0.0
        for (p in dp) dsum += p.first!! * p.second
        val deriv = if (dw != 0.0) Js.clip(dsum / dw, -1.0, 1.0) else 0.0
        val relstr = if (x.symbol == "BTCUSDT" || x.btcRet24 == null) 0.0 else Js.clip((i.ret24 - x.btcRet24) / (i.vol * Js.sqrt(24.0)), -1.0, 1.0)

        val f = linkedMapOf(
            Factor.TREND to trend, Factor.MOMENTUM to momentum, Factor.MEANREV to meanrev, Factor.VOLFLOW to volflow,
            Factor.DERIV to deriv, Factor.WHALE to x.whale.whaleScore, Factor.BOOK to (x.bookScore ?: 0.0),
            Factor.RELSTR to relstr, Factor.PATTERNS to x.pattern.score, Factor.MACRO to x.cpiScore, Factor.SENT to x.fgScore,
        )
        return Factors(f, fr != null)
    }

    fun scoreOf(f: Map<String, Double>, w: Map<String, Double>): Double {
        var t = 0.0
        for ((k, wk) in w) t += wk * (f[k] ?: Double.NaN)
        return Js.clip(t, -1.0, 1.0)
    }

    /** Order-book imbalance within ±1% of mid (port of `confirm`). Each level is (price, qty). */
    data class Book(val bid: Double, val ask: Double, val spreadBps: Double, val score: Double)

    fun book(bids: List<Pair<Double, Double>>, asks: List<Pair<Double, Double>>): Book {
        val bb = bids[0].first
        val ba = asks[0].first
        val mid = (bb + ba) / 2
        var b = 0.0
        var a = 0.0
        for ((p, q) in bids) if (p >= mid * .99) b += p * q
        for ((p, q) in asks) if (p <= mid * 1.01) a += p * q
        val sum = b + a
        val score = if (sum != 0.0 && !sum.isNaN()) Js.clip((b - a) / sum * 1.5, -1.0, 1.0) else 0.0
        return Book(b, a, (ba - bb) / mid * 1e4, score)
    }

    fun cpiScore(prevYoy: Double?, yoy: Double, mom: Double?): Double {
        val trend = if (prevYoy == null) 0.0 else prevYoy - yoy
        return Js.clip(trend / .3, -1.0, 1.0) * .7 + (if (mom == null) 0.0 else Js.clip((.25 - mom) / .3, -1.0, 1.0) * .3)
    }

    fun fgScore(v: Double): Double = Js.clip((50 - v) / 50, -1.0, 1.0) * .8
}

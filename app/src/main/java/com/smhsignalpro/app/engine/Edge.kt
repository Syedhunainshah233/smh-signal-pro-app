package com.smhsignalpro.app.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Out-of-sample result of the meta-labeling model (purged walk-forward over past trades). */
class MetaResult(
    val model: Logistic,
    val oosN: Int,
    val oosBaseWr: Double,
    val oosTakenN: Int,
    val oosTakenWr: Double,
) {
    /** The model only gets a vote when it beat the plain backtest out of sample. */
    val useful: Boolean get() = oosTakenN >= 8 && oosTakenWr >= oosBaseWr + 2
}

/** Direction-independent analysis of one coin, computed once per scan. */
class EdgeBase(
    val hurst: Double,
    val hmmBear: Double,
    val hmmSide: Double,
    val hmmBull: Double,
    val garch: Garch.Fit?,
    val garchSigma: Double,
    val sampleSigma: Double,
    val meta: MetaResult?,
    val featUp: DoubleArray,
    val featDown: DoubleArray,
)

/** Everything the v1.1 checks know about one possible trade. */
data class Edge(
    val dir: Int,
    val n: Int,
    val wins: Int,
    val wr: Double,
    val wilson: Double,
    val breakEven: Double,
    val sharpe: Double,
    val dsr: Double,
    val hurst: Double,
    val hmmBull: Double,
    val hmmBear: Double,
    val hmmSide: Double,
    val garchSigma: Double,
    val sampleSigma: Double,
    val metaProb: Double?,
    val metaUseful: Boolean,
    val metaOosBase: Double?,
    val metaOosTaken: Double?,
    val metaOosTakenN: Int,
    val kellyPct: Double,
) {
    /** HMM probability of the regime that works against this trade. */
    val hmmAgainst: Double get() = if (dir > 0) hmmBear else hmmBull
}

/** Live order-flow readings from the streams (null until enough data). */
data class FlowEdge(val ofi: Double?, val vpin: Double?)

object EdgeModel {
    const val META_MIN_TRADES = 30
    const val HMM_LOOKBACK = 8
    private const val HURST_WINDOW = 128

    /** Normalised 8-candle momentum, the HMM's input (index j belongs to candle j + HMM_LOOKBACK). */
    fun hmmInput(s: Backtest.Series): List<Double> {
        val out = ArrayList<Double>(max(0, s.n - HMM_LOOKBACK))
        for (i in HMM_LOOKBACK until s.n) {
            val m = kotlin.math.ln(s.c[i] / s.c[i - HMM_LOOKBACK]) / (s.vol[i] * sqrt(HMM_LOOKBACK.toDouble()))
            out.add(m.coerceIn(-4.0, 4.0))
        }
        return out
    }

    private fun logReturns(s: Backtest.Series, from: Int, to: Int): List<Double> {
        val out = ArrayList<Double>(max(0, to - from))
        for (i in max(1, from) until to) out.add(kotlin.math.ln(s.c[i] / s.c[i - 1]))
        return out
    }

    /** Meta-label features for a trade in direction [d] at candle [i]. */
    fun features(s: Backtest.Series, i: Int, d: Int, hmmProbs: Array<DoubleArray>?, hurstCache: HashMap<Int, Double>): DoubleArray {
        val vol = s.vol[i]
        var vSum = 0.0
        val from = max(0, i - 199)
        for (j in from..i) vSum += s.vol[j]
        val vAvg = vSum / (i - from + 1)
        val h = hurstCache.getOrPut(i) { Hurst.exponent(logReturns(s, i - HURST_WINDOW + 1, i + 1)) }
        val hp = if (hmmProbs != null && i - HMM_LOOKBACK >= 0 && i - HMM_LOOKBACK < hmmProbs.size) hmmProbs[i - HMM_LOOKBACK] else null
        val hmmDir = if (hp != null) (hp[hp.size - 1] - hp[0]) * d else 0.0
        return doubleArrayOf(
            abs(Backtest.techScore(s, i)),
            Js.clip(d * (s.e20[i] - s.e50[i]) / s.e50[i] / (vol * 2), -1.0, 1.0),
            (s.rsi[i] - 50) / 50 * d,
            Js.clip(s.z[i] * d / 3, -1.0, 1.0),
            Js.clip(s.dl[i] * 3 * d, -1.0, 1.0),
            Js.clip(vol / vAvg - 1, -1.0, 2.0),
            (h - 0.5) * 4,
            hmmDir,
        )
    }

    /** Purged walk-forward meta-labeling: each trade is predicted by a model trained only on earlier trades. */
    fun metaLabel(trades: List<Trade>, feats: List<DoubleArray>): MetaResult? {
        if (trades.size < META_MIN_TRADES) return null
        val ys = trades.map { it.win }
        var oosN = 0; var oosW = 0; var tN = 0; var tW = 0
        val minTrain = 20
        for (k in minTrain until trades.size) {
            val train = 0 until k - 1 // embargo: drop the trade right before the test trade
            val m = Logistic.fit(train.map { feats[it] }, train.map { ys[it] })
            val p = m.prob(feats[k])
            oosN++; if (ys[k]) oosW++
            if (p >= 0.5) { tN++; if (ys[k]) tW++ }
        }
        val full = Logistic.fit(feats, ys)
        return MetaResult(full, oosN, if (oosN > 0) oosW * 100.0 / oosN else 0.0, tN, if (tN > 0) tW * 100.0 / tN else 0.0)
    }

    /** Direction-independent analysis: Hurst, HMM, GARCH and the meta model. */
    fun base(bt: BacktestResult, horizon: Int): EdgeBase? {
        val s = bt.series ?: return null
        if (s.n < 300) return null
        val last = s.n - 1
        val hmmX = hmmInput(s)
        val hmm = try { Hmm.fit(hmmX.takeLast(1000), 3, 25) } catch (_: IllegalArgumentException) { null }
        val probs = hmm?.filtered(hmmX)
        val pNow = probs?.lastOrNull()
        val rets = logReturns(s, max(1, s.n - 1000), s.n)
        val garch = if (rets.size >= 200) Garch.fit(rets) else null
        val sample = Stats.moments(rets).std
        val cache = HashMap<Int, Double>()
        val feats = bt.trades.map { features(s, it.i, it.dir, probs, cache) }
        val meta = metaLabel(bt.trades, feats)
        return EdgeBase(
            hurst = Hurst.exponent(logReturns(s, s.n - 512, s.n)),
            hmmBear = pNow?.get(0) ?: 0.0,
            hmmSide = pNow?.get(1) ?: 1.0,
            hmmBull = pNow?.get(2) ?: 0.0,
            garch = garch,
            garchSigma = garch?.sigmaAvg(horizon) ?: sample,
            sampleSigma = sample,
            meta = meta,
            featUp = features(s, last, 1, probs, cache),
            featDown = features(s, last, -1, probs, cache),
        )
    }

    /** Full edge for direction [dir] using the same trades the backtest calibration used. */
    fun edge(base: EdgeBase, bt: BacktestResult, dir: Int, plan: Plan, trials: Int, minBucket: Int = 8): Edge {
        val list = bt.calibTrades(dir, abs(bt.nowTech), minBucket)
        val n = list.size
        val w = list.count { it.win }
        val r = list.map { it.r }
        val payoff = plan.tp / plan.sl
        val wil = Stats.wilsonLower(w, n)
        val meta = base.meta
        return Edge(
            dir = dir, n = n, wins = w, wr = if (n > 0) w * 100.0 / n else 0.0, wilson = wil,
            breakEven = plan.sl / (plan.tp + plan.sl) * 100,
            sharpe = Stats.sharpe(r),
            dsr = if (n >= 3) Stats.deflatedSharpe(r, max(2, trials), 1.0 / n) else 0.0,
            hurst = base.hurst, hmmBull = base.hmmBull, hmmBear = base.hmmBear, hmmSide = base.hmmSide,
            garchSigma = base.garchSigma, sampleSigma = base.sampleSigma,
            metaProb = meta?.model?.prob(if (dir > 0) base.featUp else base.featDown),
            metaUseful = meta?.useful == true,
            metaOosBase = meta?.oosBaseWr, metaOosTaken = meta?.oosTakenWr, metaOosTakenN = meta?.oosTakenN ?: 0,
            kellyPct = min(Kelly.fraction(wil / 100, payoff), 10.0),
        )
    }
}

/**
 * How strict the signal filter is (chosen in Settings).
 * STRICT: every check (fewest signals, best out-of-sample result). STANDARD: no Deflated Sharpe.
 * CLASSIC: the original v1.0 rules only (most signals, lost money in the out-of-sample test).
 */
enum class SignalMode(val key: String, val title: String) {
    STRICT("strict", "Strict"),
    STANDARD("standard", "Standard"),
    CLASSIC("classic", "Classic");

    /**
     * Calibration bucket size. Forcing the bucket up to 25 trades gave a few more signals but a worse
     * out-of-sample result (RealDataEvaluation, Dec 2026), so every mode keeps the original 8.
     */
    val minBucket: Int get() = 8

    /** Skip signals against BTC's trend (Strict and Standard; Classic stays unfiltered). */
    val btcFilter: Boolean get() = this != CLASSIC

    /** Skip signals when fewer than half of the coins trend the same way (Strict and Standard). */
    val breadthFilter: Boolean get() = this != CLASSIC

    val gates: Set<Gate> get() = when (this) {
        STRICT -> Gates.DEFAULT
        STANDARD -> Gates.DEFAULT - Gate.DSR
        CLASSIC -> emptySet()
    }

    companion object {
        fun of(key: String?): SignalMode = entries.firstOrNull { it.key == key } ?: STRICT
    }
}

/** The v1.1 checks applied on top of the original rules. Each can be switched off for testing. */
enum class Gate { MIN_TRADES, WILSON, DSR, HMM, HURST, META, OFI }

object Gates {
    const val MIN_TRADES = 25
    const val HMM_AGAINST = 0.6
    const val HURST_MIN = 0.42
    const val DSR_MIN = 0.5
    const val META_MIN = 0.5
    const val OFI_AGAINST = 0.35

    /**
     * Gates switched on in the app. Chosen from the out-of-sample evaluation on real Binance
     * history (RealDataEvaluation): MIN_TRADES and DSR improved results; HMM, HURST and META did
     * not, so they are shown as information only. OFI is live-only and cannot be backtested.
     */
    val DEFAULT: Set<Gate> = setOf(Gate.MIN_TRADES, Gate.WILSON, Gate.DSR, Gate.OFI)

    /** First failing check for a trade, or null when every enabled check passes. */
    fun failure(e: Edge, flow: FlowEdge?, on: Set<Gate> = DEFAULT): String? {
        if (Gate.MIN_TRADES in on && e.n < MIN_TRADES) return "backtest too small (${e.n} trades, need $MIN_TRADES)"
        if (Gate.WILSON in on && e.wilson < e.breakEven) return "win rate not proven (worst case ${Fmt.fixed(e.wilson, 0)}% < break-even ${Fmt.fixed(e.breakEven, 0)}%)"
        if (Gate.DSR in on && e.dsr < DSR_MIN) return "deflated Sharpe ${Fmt.fixed(e.dsr, 2)} (edge may be luck)"
        if (Gate.HMM in on && e.hmmAgainst > HMM_AGAINST) return "HMM regime is ${if (e.dir > 0) "bearish" else "bullish"} (${Fmt.fixed(e.hmmAgainst * 100, 0)}%)"
        if (Gate.HURST in on && e.hurst < HURST_MIN) return "Hurst ${Fmt.fixed(e.hurst, 2)}: choppy, mean-reverting market"
        val mp = e.metaProb
        if (Gate.META in on && e.metaUseful && mp != null && mp < META_MIN) return "meta-model rejects this setup (${Fmt.fixed(mp * 100, 0)}%)"
        val ofi = flow?.ofi
        if (Gate.OFI in on && ofi != null && ofi * e.dir < -OFI_AGAINST) return "order flow is ${if (e.dir > 0) "selling" else "buying"} (OFI ${Fmt.sgn(ofi)})"
        return null
    }

    fun refine(d: Decision, e: Edge?, flow: FlowEdge?, on: Set<Gate> = DEFAULT): Decision {
        if (d.dir == null || e == null) return d
        val why = failure(e, flow, on) ?: return d
        return d.copy(dir = null, why = why, belowTarget = false)
    }
}

package com.smhsignalpro.app.engine

/** Final call for one coin: the rules from the browser engine's `rescore`. */
data class Decision(
    val dir: String?,
    val why: String,
    val score: Double,
    val upP: Double,
    val conv: Int,
    val agree: Int,
    val nf: Int,
    val cal: BtSummary?,
    /** Set when the only thing missing is the accuracy target ("close, but below"). */
    val belowTarget: Boolean,
)

object Rules {
    const val MODEL_P = 58.0
    const val MIN_TRADES = 12

    /**
     * @param htf higher-timeframe score, or null when it has not been checked yet
     * @param htfLabel e.g. "1h", used only in the reason text
     */
    fun decide(
        f: Map<String, Double>,
        score: Double,
        upP: Double,
        htf: Double?,
        htfLabel: String,
        bt: BacktestResult?,
        minAcc: Double,
        /** Smallest "similar setups" bucket the calibration may use (8 in v1.0; 25 when the v1.1 checks are on). */
        minBucket: Int = 8,
    ): Decision {
        val keys = Factor.ORDER.filter { Math.abs(f[it] ?: 0.0) >= .1 }
        val agree = keys.count { Js.sign(f[it]!!) == Js.sign(score) }
        val agreeF = if (keys.isNotEmpty()) agree.toDouble() / keys.size else 0.0
        val conv = jsRound(100 * (.6 * minOf(1.0, Math.abs(score) / .5) + .4 * agreeF))
        var dir: String? = if (upP >= MODEL_P && score >= .15) "UP" else if (upP <= 100 - MODEL_P && score <= -.15) "DOWN" else null
        var why = ""
        var below = false
        if (dir != null && agreeF < .55) { why = "factors disagree ($agree/${keys.size})"; dir = null }
        else if (dir != null && htf == null) { why = "higher timeframe not checked yet"; dir = null }
        else if (dir != null && (if (dir == "UP") htf!! <= -.2 else htf!! >= .2)) { why = "$htfLabel trend disagrees (${Fmt.sgn(htf)})"; dir = null }
        val cal = bt?.calib(if (score >= 0) 1 else -1, Math.abs(bt.nowTech), minBucket)
        if (dir != null && bt != null && cal != null) {
            val d = if (dir == "UP") 1 else -1
            if (Js.sign(bt.nowTech) != d.toDouble()) { why = "technical score points the other way"; dir = null }
            else if (cal.n < MIN_TRADES) { why = "backtest too small (${cal.n} trades)"; dir = null }
            else if (cal.wr < minAcc) { why = "backtest ${Fmt.fixed(cal.wr, 0)}% < ${Fmt.fixed(minAcc, 0)}% target"; below = true; dir = null }
        } else if (dir != null && bt == null) { why = "no backtest data"; dir = null }
        return Decision(dir, why, score, upP, conv, agree, keys.size, cal, below)
    }

    /** JS Math.round: rounds half up. */
    fun jsRound(x: Double): Int = StrictMath.floor(x + 0.5).toInt()
}

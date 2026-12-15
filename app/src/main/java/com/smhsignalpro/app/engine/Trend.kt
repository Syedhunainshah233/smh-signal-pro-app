package com.smhsignalpro.app.engine

/**
 * Simple market trend from EMA50 / EMA200: +1 up, -1 down, 0 unclear.
 * Up means EMA50 is above EMA200 and has risen over the last 10 candles.
 *
 * Used for the BTC filter: on real Binance data (RealDataEvaluation, Dec 2026, 20 coins,
 * 15m + 1h) skipping signals that go against BTC's trend raised the win rate in every mode
 * and in both halves of the data (Standard 41.3% → 43.5%, Strict 53.8% → 71.4%, v1.0
 * 42.9% → 45.4% and from a loss to a small profit).
 */
object Trend {
    fun of(closes: List<Double>): Int {
        val n = closes.size
        if (n < 210) return 0
        val a50 = 2.0 / 51; val a200 = 2.0 / 201
        var e50 = closes[0]; var e200 = closes[0]
        var e50back = e50
        for (i in 1 until n) {
            e50 += a50 * (closes[i] - e50)
            e200 += a200 * (closes[i] - e200)
            if (i == n - 11) e50back = e50
        }
        return when {
            e50 > e200 && e50 > e50back -> 1
            e50 < e200 && e50 < e50back -> -1
            else -> 0
        }
    }

    fun ofCandles(k: List<Candle>): Int = of(k.map { it.c })
}

package com.smhsignalpro.app.engine

/**
 * Market breadth: the share of scanned coins whose own trend (EMA50/EMA200, see [Trend])
 * is up and the share that is down.
 *
 * Used as a filter: a signal only goes out when at least half of the coins trend the
 * same way. On real Binance data (RealDataEvaluation, Dec 2026, 40 coins, 15m + 1h) this
 * was the only new filter that improved the average result in every mode and in both
 * halves of the data (Standard + BTC filter: avg −0.022 R → +0.078 R, win 41.7% → 45.5%,
 * 204 → 145 signals). Volume, hour-of-day and partial-exit rules did not hold up.
 */
data class Breadth(val up: Double, val down: Double, val coins: Int) {
    /** Share of coins trending in direction [dir] ("UP" or "DOWN"). */
    fun with(dir: String): Double = if (dir == "UP") up else down

    /** True when at least [MIN_SHARE] of the coins trend the same way as [dir]. */
    fun allows(dir: String): Boolean = with(dir) >= MIN_SHARE

    companion object {
        const val MIN_SHARE = 0.5
        const val MIN_COINS = 10

        /** Breadth from each coin's trend (+1, -1 or 0); null when too few coins have enough history. */
        fun of(trends: Collection<Int>): Breadth? {
            if (trends.size < MIN_COINS) return null
            val n = trends.size.toDouble()
            return Breadth(trends.count { it > 0 } / n, trends.count { it < 0 } / n, trends.size)
        }
    }
}

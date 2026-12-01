package com.smhsignalpro.app.core

/** Timeframe table from the browser engine (`IV`). */
data class Timeframe(
    val key: String,
    val horizon: Int,
    val label: String,
    val htf: String,
    val period: String,
    val periodsPerYear: Double,
    val candleMs: Long,
    val scanMs: Long,
) {
    companion object {
        val ALL: Map<String, Timeframe> = linkedMapOf(
            "1m" to Timeframe("1m", 15, "next 15 min", "5m", "5m", 525600.0, 60_000, 60_000),
            "5m" to Timeframe("5m", 12, "next 1 hour", "15m", "5m", 105120.0, 300_000, 90_000),
            "15m" to Timeframe("15m", 16, "next 4 hours", "1h", "15m", 35040.0, 900_000, 120_000),
            "1h" to Timeframe("1h", 12, "next 12 hours", "4h", "1h", 8760.0, 3_600_000, 180_000),
            "4h" to Timeframe("4h", 6, "next 24 hours", "1d", "4h", 2190.0, 14_400_000, 300_000),
        )

        fun of(key: String): Timeframe = ALL[key] ?: ALL.getValue("15m")
    }
}

package com.smhsignalpro.app.core

/** What users see for a call. The engine keeps "UP"/"DOWN" internally (and in saved history). */
object Words {
    fun call(dir: String?): String = when (dir) {
        "UP" -> "BULLISH"
        "DOWN" -> "BEARISH"
        else -> "NEUTRAL"
    }

    fun lean(score: Double): String = if (score >= 0) "Bullish" else "Bearish"
}

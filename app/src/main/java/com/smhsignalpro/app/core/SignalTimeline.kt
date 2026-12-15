package com.smhsignalpro.app.core

import com.smhsignalpro.app.data.Hist
import com.smhsignalpro.app.engine.Plan

/**
 * When to act on a signal. The backtest enters at the close of the signal candle, so the
 * edge is only there for a short time and only near that price:
 *  - Entry window: until one candle after the signal (at least 5 minutes).
 *  - Entry zone: the signal price ± 0.3 ATR. Outside it the target/stop distances no longer
 *    match what was tested, so the app says "don't chase".
 *  - After the window: no new entries. The trade itself ends at the target, the stop or
 *    the expiry time.
 */
object SignalTimeline {
    const val ENTRY_CANDLES = 1
    const val MIN_WINDOW_MS = 5 * 60_000L
    const val ZONE_ATR = 0.3

    enum class Stage(val label: String) {
        ENTER_NOW("Enter now"),
        DONT_CHASE("Don't chase"),
        ENTRY_CLOSED("Entry closed"),
        FINISHED("Finished"),
    }

    data class Times(val signalAt: Long, val enterUntil: Long, val endsAt: Long, val zoneLo: Double, val zoneHi: Double)

    fun times(h: Hist): Times {
        val tf = Timeframe.of(h.iv)
        val enterUntil = h.t + maxOf(MIN_WINDOW_MS, ENTRY_CANDLES * tf.candleMs)
        // ATR is recovered from the stop distance: stop = entry ∓ plan.sl × ATR
        val atr = Math.abs(h.entry - h.sl) / Plan.of(h.plan).sl
        return Times(h.t, minOf(enterUntil, h.exp), h.exp, h.entry - ZONE_ATR * atr, h.entry + ZONE_ATR * atr)
    }

    fun stage(h: Hist, now: Long, price: Double?): Stage {
        val t = times(h)
        return when {
            !h.isOpen || now >= t.endsAt -> Stage.FINISHED
            now >= t.enterUntil -> Stage.ENTRY_CLOSED
            price != null && (price < t.zoneLo || price > t.zoneHi) -> Stage.DONT_CHASE
            else -> Stage.ENTER_NOW
        }
    }

    /** "12 min", "1 h 5 min", "45 s" */
    fun left(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return when {
            s >= 3600 -> "${s / 3600} h ${(s % 3600) / 60} min"
            s >= 60 -> "${s / 60} min"
            else -> "$s s"
        }
    }
}

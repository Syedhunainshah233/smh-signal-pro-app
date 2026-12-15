package com.smhsignalpro.app.core

import com.smhsignalpro.app.core.SignalTimeline.Stage
import com.smhsignalpro.app.data.Hist
import org.junit.Assert.assertEquals
import org.junit.Test

class SignalTimelineTest {
    // 15m signal at t=0, Balanced plan (stop 1.5 ATR): ATR = 1.5 / 1.5 = 1.0
    private val h = Hist(t = 0, symbol = "SOLUSDT", dir = "UP", acc = 70, conv = 60, entry = 100.0, tp = 102.0, sl = 98.5,
        exp = 16 * 900_000L, iv = "15m", plan = "bal")

    @Test
    fun windowZoneAndEnd() {
        val t = SignalTimeline.times(h)
        assertEquals(900_000L, t.enterUntil)          // one 15m candle
        assertEquals(16 * 900_000L, t.endsAt)
        assertEquals(99.7, t.zoneLo, 1e-9)              // ±0.3 ATR
        assertEquals(100.3, t.zoneHi, 1e-9)
    }

    @Test
    fun stages() {
        assertEquals(Stage.ENTER_NOW, SignalTimeline.stage(h, 60_000, 100.1))
        assertEquals(Stage.ENTER_NOW, SignalTimeline.stage(h, 60_000, null))
        assertEquals(Stage.DONT_CHASE, SignalTimeline.stage(h, 60_000, 100.8))
        assertEquals(Stage.DONT_CHASE, SignalTimeline.stage(h, 60_000, 99.0))
        assertEquals(Stage.ENTRY_CLOSED, SignalTimeline.stage(h, 900_000, 100.0))
        assertEquals(Stage.FINISHED, SignalTimeline.stage(h, 16 * 900_000L, 100.0))
        assertEquals(Stage.FINISHED, SignalTimeline.stage(h.copy(status = "WIN (TP)"), 60_000, 100.0))
    }

    @Test
    fun shortTimeframesGetAtLeastFiveMinutes() {
        val m1 = h.copy(iv = "1m", exp = 15 * 60_000L)
        assertEquals(5 * 60_000L, SignalTimeline.times(m1).enterUntil)
    }

    @Test
    fun leftText() {
        assertEquals("45 s", SignalTimeline.left(45_000))
        assertEquals("12 min", SignalTimeline.left(12 * 60_000L + 5_000))
        assertEquals("1 h 5 min", SignalTimeline.left(65 * 60_000L))
        assertEquals("0 s", SignalTimeline.left(-5))
    }
}

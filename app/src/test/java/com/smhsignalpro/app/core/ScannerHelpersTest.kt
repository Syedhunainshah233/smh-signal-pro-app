package com.smhsignalpro.app.core

import com.smhsignalpro.app.engine.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ScannerHelpersTest {
    private fun c(t: Long, close: Double = t.toDouble()) = Candle(t, close, close, close, close, 1.0, 1.0, 0.5)

    @Test
    fun mergeReplacesLiveCandleAndAppends() {
        val old = (1L..5L).map { c(it) }
        val fresh = listOf(c(5, 50.0), c(6), c(7))
        val m = Scanner.mergeCandles(old, fresh, 1000)
        assertEquals((1L..7L).toList(), m.map { it.t })
        assertEquals(50.0, m[4].c, 0.0)
    }

    @Test
    fun mergeKeepsNewestMax() {
        val m = Scanner.mergeCandles((1L..10L).map { c(it) }, listOf(c(11), c(12)), 5)
        assertEquals((8L..12L).toList(), m.map { it.t })
        assertEquals((6L..10L).toList(), Scanner.mergeCandles(emptyList(), (1L..10L).map { c(it) }, 5).map { it.t })
    }

    @Test
    fun mergeEdgeCases() {
        val old = (1L..3L).map { c(it) }
        assertSame(old, Scanner.mergeCandles(old, emptyList(), 10))
        // fresh starts before old: fresh wins from its first candle on, ordering stays strict
        val m = Scanner.mergeCandles(old, listOf(c(2, 20.0), c(2, 21.0), c(1, 9.0), c(4)), 10)
        assertEquals(listOf(1L, 2L, 4L), m.map { it.t })
        assertEquals(21.0, m[1].c, 0.0)
    }

    @Test
    fun monthNames() {
        assertEquals("Oct 2026", Scanner.monthName("2026-10"))
        assertEquals("Jan 2025", Scanner.monthName("2025-01"))
    }

    @Test
    fun timeframes() {
        assertEquals(listOf("1m", "5m", "15m", "1h", "4h"), Timeframe.ALL.keys.toList())
        assertEquals("15m", Timeframe.of("bogus").key)
        assertEquals(16, Timeframe.of("15m").horizon)
    }
}

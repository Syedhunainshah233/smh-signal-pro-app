package com.smhsignalpro.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderFlowTest {
    @Test
    fun ofiSignsAndWindow() {
        val m = OfiMeter(windowMs = 10_000, minEvents = 3)
        m.onBook(0, 100.0, 5.0, 101.0, 5.0)
        assertNull(m.value(0))
        // bid size grows at the same price, ask unchanged: buying pressure each time
        for (t in 1..5) m.onBook(t * 100L, 100.0, 5.0 + t, 101.0, 5.0)
        val v = m.value(600)!!
        assertTrue(v > 0.9)
        // ask price drops (sellers stepping down): negative events
        val s = OfiMeter(windowMs = 10_000, minEvents = 3)
        s.onBook(0, 100.0, 5.0, 101.0, 5.0)
        for (t in 1..5) s.onBook(t * 100L, 100.0, 5.0, 101.0 - t * 0.1, 5.0)
        assertTrue(s.value(600)!! < -0.9)
        assertNull(s.value(60_000)) // old events expire
    }

    @Test
    fun vpinBuckets() {
        val m = VpinMeter(buckets = 5, minBuckets = 2)
        m.onTrade(100.0, true, 100.0)
        assertNull(m.value())
        m.onTrade(50.0, true, 100.0); m.onTrade(50.0, false, 100.0)
        assertEquals(0.5, m.value()!!, 1e-12) // (1.0 + 0.0) / 2
        m.onTrade(250.0, false, 100.0) // spills over: two full sell buckets, half of the next
        assertEquals((1.0 + 0.0 + 1.0 + 1.0) / 4, m.value()!!, 1e-12)
    }
}

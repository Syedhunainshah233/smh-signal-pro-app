package com.smhsignalpro.app.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class TrendTest {
    @Test
    fun upDownFlatAndShort() {
        assertEquals(1, Trend.of(List(400) { 100.0 + it }))
        assertEquals(-1, Trend.of(List(400) { 500.0 - it }))
        assertEquals(0, Trend.of(List(400) { 100.0 }))
        assertEquals(0, Trend.of(List(100) { 100.0 + it }))
    }

    @Test
    fun recentTurnIsNotATrend() {
        // long rise, then a sharp drop: EMA50 still above EMA200 but now falling -> unclear
        val c = List(400) { 100.0 + it } + List(30) { 499.0 - it * 8 }
        assertEquals(0, Trend.of(c))
    }
}

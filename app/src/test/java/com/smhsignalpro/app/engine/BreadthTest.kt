package com.smhsignalpro.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BreadthTest {
    @Test
    fun sharesAndFilter() {
        val b = Breadth.of(List(6) { 1 } + List(3) { -1 } + List(1) { 0 })!!
        assertEquals(0.6, b.up, 1e-9)
        assertEquals(0.3, b.down, 1e-9)
        assertTrue(b.allows("UP"))
        assertFalse(b.allows("DOWN"))
    }

    @Test
    fun exactlyHalfIsEnough() {
        val b = Breadth.of(List(5) { 1 } + List(5) { 0 })!!
        assertTrue(b.allows("UP"))
        assertFalse(b.allows("DOWN"))
    }

    @Test
    fun tooFewCoinsMeansNoFilter() {
        assertNull(Breadth.of(List(9) { 1 }))
    }
}

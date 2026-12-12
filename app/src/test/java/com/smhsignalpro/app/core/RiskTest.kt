package com.smhsignalpro.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RiskTest {
    @Test
    fun safeCoinHasNoFlags() {
        assertEquals(emptyList<Risk.Flag>(), Risk.flags(false, 50_000_000.0, 3.0))
    }

    @Test
    fun eachRiskIsFlagged() {
        assertEquals(listOf(Risk.Flag.NEW), Risk.flags(true, 50_000_000.0, 1.0))
        assertEquals(listOf(Risk.Flag.THIN), Risk.flags(false, 500_000.0, 1.0))
        assertEquals(listOf(Risk.Flag.PUMP), Risk.flags(false, 50_000_000.0, 40.0))
        assertEquals(listOf(Risk.Flag.DUMP), Risk.flags(false, 50_000_000.0, -30.0))
        assertEquals(listOf(Risk.Flag.NEW, Risk.Flag.THIN, Risk.Flag.PUMP), Risk.flags(true, 1.0, 25.0))
    }

    @Test
    fun unknownTickerIsNotFlagged() {
        assertEquals(emptyList<Risk.Flag>(), Risk.flags(false, null, null))
    }
}

package com.smhsignalpro.app.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPacerTest {
    @Test
    fun oneInterstitialPerTwoActions() {
        val p = AdPacer()
        assertFalse(p.onAction(0))
        assertTrue(p.onAction(1_000))
        p.onFullScreenShown(1_000)
        assertFalse(p.onAction(2_000))
        assertFalse("60 s gap after a full-screen ad", p.onAction(3_000))
        assertFalse(p.onAction(60_999))
        assertTrue(p.onAction(61_000))
    }

    @Test
    fun neverMoreThanOneAdPerMinuteUnderSpam() {
        val p = AdPacer()
        var shown = 0
        var now = 0L
        repeat(10_000) {
            now += 250
            if (p.onAction(now)) { shown++; p.onFullScreenShown(now) }
        }
        assertEquals(now / 60_000 + 1, shown.toLong())
    }

    @Test
    fun appOpenGap() {
        val p = AdPacer()
        assertTrue(p.canShowAppOpen(0))
        p.onFullScreenShown(10_000)
        assertFalse(p.canShowAppOpen(39_999))
        assertTrue(p.canShowAppOpen(40_000))
    }
}

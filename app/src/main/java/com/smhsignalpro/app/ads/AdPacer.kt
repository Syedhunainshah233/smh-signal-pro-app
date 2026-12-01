package com.smhsignalpro.app.ads

/**
 * Frequency rules that keep full-screen ads inside AdMob policy:
 *  - no more than one interstitial after every two user actions,
 *  - never one right after another full-screen ad (60 s gap),
 *  - an app-open ad never within 30 s of another full-screen ad.
 * Pure logic so it is covered by unit tests.
 */
class AdPacer(
    private val actionsPerAd: Int = 2,
    private val minGapMs: Long = 60_000,
    private val appOpenGapMs: Long = 30_000,
) {
    private var actions = 0
    private var lastFullScreen = Long.MIN_VALUE / 2

    @Synchronized
    fun onAction(now: Long): Boolean {
        actions++
        if (actions >= actionsPerAd && now - lastFullScreen >= minGapMs) {
            actions = 0
            return true
        }
        return false
    }

    @Synchronized
    fun onFullScreenShown(now: Long) {
        lastFullScreen = now
        actions = 0
    }

    @Synchronized
    fun canShowAppOpen(now: Long): Boolean = now - lastFullScreen >= appOpenGapMs
}

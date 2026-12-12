package com.smhsignalpro.app.ads

import com.smhsignalpro.app.BuildConfig

/**
 * AdMob ad units. Real units come from the new AdMob account (set in app/build.gradle.kts)
 * and are used only when smh.ads=real; otherwise Google's public test units.
 * With smh.ads=off no ad is ever requested, so these are never used.
 */
object AdIds {
    private val real = BuildConfig.REAL_ADS

    val appOpen = if (real) BuildConfig.UNIT_APP_OPEN else "ca-app-pub-3940256099942544/9257395921"
    val bannerHome = if (real) BuildConfig.UNIT_BANNER_HOME else "ca-app-pub-3940256099942544/9214589741"
    val bannerChart = if (real) BuildConfig.UNIT_BANNER_CHART else "ca-app-pub-3940256099942544/9214589741"
}

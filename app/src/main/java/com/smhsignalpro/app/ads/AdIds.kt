package com.smhsignalpro.app.ads

import com.smhsignalpro.app.BuildConfig

/**
 * AdMob ad units. The real units (account pub-7604050653942088) are compiled in only when
 * smh.ads=real; every other build uses Google's public test units.
 */
object AdIds {
    private val real = BuildConfig.REAL_ADS

    val appOpen = if (real) BuildConfig.UNIT_APP_OPEN else "ca-app-pub-3940256099942544/9257395921"
    val bannerTop = if (real) BuildConfig.UNIT_BANNER_TOP else "ca-app-pub-3940256099942544/9214589741"
    val bannerBottom = if (real) BuildConfig.UNIT_BANNER_BOTTOM else "ca-app-pub-3940256099942544/9214589741"
    val interstitial = if (real) BuildConfig.UNIT_INTERSTITIAL else "ca-app-pub-3940256099942544/1033173712"
    val rewarded = if (real) BuildConfig.UNIT_REWARDED else "ca-app-pub-3940256099942544/5224354917"
    val native = if (real) BuildConfig.UNIT_NATIVE else "ca-app-pub-3940256099942544/2247696110"
}

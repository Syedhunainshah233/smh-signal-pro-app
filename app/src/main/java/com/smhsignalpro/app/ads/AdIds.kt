package com.smhsignalpro.app.ads

import com.smhsignalpro.app.BuildConfig

/** AdMob ad units. Debug builds always use Google's public test units. */
object AdIds {
    private val real = BuildConfig.REAL_ADS

    val appOpen = if (real) "ca-app-pub-8064134362670148/9670170441" else "ca-app-pub-3940256099942544/9257395921"
    val bannerHome = if (real) "ca-app-pub-8064134362670148/1339208102" else "ca-app-pub-3940256099942544/9214589741"
    val bannerChart = if (real) "ca-app-pub-8064134362670148/7841037271" else "ca-app-pub-3940256099942544/9214589741"
    val interstitial = if (real) "ca-app-pub-8064134362670148/2067012598" else "ca-app-pub-3940256099942544/1033173712"
    val rewarded = if (real) "ca-app-pub-8064134362670148/3901792262" else "ca-app-pub-3940256099942544/5224354917"
    val native = if (real) "ca-app-pub-8064134362670148/2649913633" else "ca-app-pub-3940256099942544/2247696110"
}

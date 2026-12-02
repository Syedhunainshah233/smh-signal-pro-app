package com.smhsignalpro.app.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.appopen.AppOpenAd
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.smhsignalpro.app.data.LogKind
import com.smhsignalpro.app.data.Logs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * All ad formats in one place: consent (UMP), app open, banners, interstitial,
 * rewarded and native. Unity Ads serves through AdMob mediation, so no Unity
 * code is needed here beyond the adapter dependency.
 */
class Ads(
    private val app: Context,
    private val scope: CoroutineScope,
    private val logs: Logs,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val pacer = AdPacer()
    private val initStarted = AtomicBoolean(false)

    private val _ready = MutableStateFlow(false)
    /** True once consent allows ads and the SDK is initialised. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    private val _natives = MutableStateFlow<List<NativeAd>>(emptyList())
    val natives: StateFlow<List<NativeAd>> = _natives.asStateFlow()

    private var interstitial: InterstitialAd? = null
    private var interstitialLoading = false
    private var rewarded: RewardedAd? = null
    private var rewardedLoading = false
    private var appOpen: AppOpenAd? = null
    private var appOpenLoadedAt = 0L
    private var appOpenLoading = false
    private var nativeLoading = false

    @Volatile var showingFullScreen = false
        private set

    /** Instrumented UI tests must not be covered by full-screen ads; the test APK ships Espresso, the app never does. */
    private val underUiTest: Boolean by lazy {
        try { Class.forName("androidx.test.espresso.Espresso"); true } catch (_: ClassNotFoundException) { false }
    }

    private fun request(): AdRequest = AdRequest.Builder().build()

    // ------------------------------------------------------------------ consent + init

    /** Shows the consent form when the user's region requires it, then starts the SDK. */
    fun gatherConsent(activity: Activity, onDone: () -> Unit) {
        if (underUiTest) { logs.add(LogKind.INFO, "UI test run: ads switched off"); onDone(); return }
        val info = UserMessagingPlatform.getConsentInformation(activity)
        val params = ConsentRequestParameters.Builder().setTagForUnderAgeOfConsent(false).build()
        info.requestConsentInfoUpdate(
            activity, params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    if (formError != null) logs.add(LogKind.ERR, "Consent form: ${formError.message}")
                    afterConsent(info)
                    onDone()
                }
            },
            { requestError ->
                logs.add(LogKind.ERR, "Consent check failed: ${requestError.message}")
                afterConsent(info)
                onDone()
            },
        )
        // Returning users who already answered can start ads right away.
        if (info.canRequestAds()) initialize()
    }

    private fun afterConsent(info: ConsentInformation) {
        _privacyOptionsRequired.value = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (info.canRequestAds()) initialize()
    }

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { err ->
            if (err != null) logs.add(LogKind.ERR, "Privacy options: ${err.message}")
        }
    }

    private fun initialize() {
        if (!initStarted.compareAndSet(false, true)) return
        scope.launch {
            withContext(Dispatchers.IO) { MobileAds.initialize(app) {} }
            withContext(Dispatchers.Main) {
                _ready.value = true
                loadAppOpen(); loadInterstitial(); loadRewarded(); loadNatives()
            }
        }
    }

    // ------------------------------------------------------------------ app open

    private fun loadAppOpen() {
        if (!_ready.value || appOpenLoading || appOpenAvailable()) return
        appOpenLoading = true
        AppOpenAd.load(app, AdIds.appOpen, request(), object : AppOpenAd.AppOpenAdLoadCallback() {
            override fun onAdLoaded(ad: AppOpenAd) { appOpen = ad; appOpenLoadedAt = clock(); appOpenLoading = false }
            override fun onAdFailedToLoad(error: LoadAdError) { appOpenLoading = false }
        })
    }

    /** App-open ads expire after 4 hours. */
    private fun appOpenAvailable() = appOpen != null && clock() - appOpenLoadedAt < 4 * 3_600_000L

    fun appOpenReady(): Boolean = appOpenAvailable()

    val isShowingFullScreen: Boolean get() = showingFullScreen

    fun showAppOpen(activity: Activity, onDone: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) { onDone(); return }
        val ad = appOpen
        if (ad == null || !appOpenAvailable() || showingFullScreen || !pacer.canShowAppOpen(clock())) { loadAppOpen(); onDone(); return }
        ad.fullScreenContentCallback = fullScreenCallback({ appOpen = null; loadAppOpen() }, onDone)
        showingFullScreen = true
        ad.show(activity)
    }

    // ------------------------------------------------------------------ interstitial

    private fun loadInterstitial() {
        if (!_ready.value || interstitialLoading || interstitial != null) return
        interstitialLoading = true
        InterstitialAd.load(app, AdIds.interstitial, request(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) { interstitial = ad; interstitialLoading = false }
            override fun onAdFailedToLoad(error: LoadAdError) { interstitialLoading = false }
        })
    }

    /**
     * Call on each navigation action (opening a coin, switching a tab). Shows an
     * interstitial only when the pacer allows it.
     */
    fun onUserAction(activity: Activity?) {
        if (activity == null || !_ready.value || showingFullScreen) return
        if (!pacer.onAction(clock())) return
        val ad = interstitial ?: run { loadInterstitial(); return }
        ad.fullScreenContentCallback = fullScreenCallback({ interstitial = null; loadInterstitial() }, {})
        showingFullScreen = true
        ad.show(activity)
    }

    // ------------------------------------------------------------------ rewarded

    private fun loadRewarded() {
        if (!_ready.value || rewardedLoading || rewarded != null) return
        rewardedLoading = true
        RewardedAd.load(app, AdIds.rewarded, request(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) { rewarded = ad; rewardedLoading = false }
            override fun onAdFailedToLoad(error: LoadAdError) { rewardedLoading = false }
        })
    }

    fun rewardedReady(): Boolean = rewarded != null

    /**
     * Shows the rewarded ad. [onReward] runs when the user earns the reward.
     * If no ad is available the feature still runs, so users are never blocked.
     */
    fun showRewarded(activity: Activity, onReward: () -> Unit) {
        val ad = rewarded
        if (ad == null || !_ready.value || showingFullScreen) { loadRewarded(); onReward(); return }
        var earned = false
        ad.fullScreenContentCallback = fullScreenCallback({ rewarded = null; loadRewarded() }, { if (earned) onReward() })
        showingFullScreen = true
        ad.show(activity) { earned = true }
    }

    // ------------------------------------------------------------------ native

    fun loadNatives() {
        if (!_ready.value || nativeLoading || _natives.value.size >= 3) return
        nativeLoading = true
        val loader = AdLoader.Builder(app, AdIds.native)
            .forNativeAd { ad -> _natives.value = _natives.value + ad }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) { nativeLoading = false }
                override fun onAdLoaded() { nativeLoading = false }
            })
            .withNativeAdOptions(NativeAdOptions.Builder().setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT).build())
            .build()
        loader.loadAds(request(), 3)
    }

    fun destroyNatives() {
        for (n in _natives.value) n.destroy()
        _natives.value = emptyList()
    }

    // ------------------------------------------------------------------ shared

    private fun fullScreenCallback(onGone: () -> Unit, onDone: () -> Unit) = object : FullScreenContentCallback() {
        override fun onAdShowedFullScreenContent() { pacer.onFullScreenShown(clock()) }
        override fun onAdDismissedFullScreenContent() { showingFullScreen = false; onGone(); onDone() }
        override fun onAdFailedToShowFullScreenContent(error: AdError) { showingFullScreen = false; onGone(); onDone() }
    }
}

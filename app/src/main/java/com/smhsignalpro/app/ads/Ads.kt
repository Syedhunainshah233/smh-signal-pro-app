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
import com.google.android.gms.ads.RequestConfiguration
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
import com.smhsignalpro.app.BuildConfig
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
 * Ads: consent (UMP), an app-open ad on a fresh start (at most once every 4 hours),
 * top and bottom banners, a native ad after every 10 coins in the list, an interstitial
 * on every 3rd coin opened (never within 30 s of another full-screen ad) and an optional
 * rewarded ad before each simulation. Ads are limited to the PG content rating. Unity Ads serves through AdMob mediation, so no Unity
 * code is needed here beyond the adapter dependency.
 */
class Ads(
    private val app: Context,
    private val scope: CoroutineScope,
    private val logs: Logs,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs by lazy { app.getSharedPreferences("ads", Context.MODE_PRIVATE) }
    private val initStarted = AtomicBoolean(false)

    private val _ready = MutableStateFlow(false)
    /** True once consent allows ads and the SDK is initialised. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()


    private val _natives = MutableStateFlow<List<NativeAd>>(emptyList())
    /** Loaded native ads, shown in the coin list. */
    val natives: StateFlow<List<NativeAd>> = _natives.asStateFlow()
    private var nativeLoading = false

    private var interstitial: InterstitialAd? = null
    private var interstitialLoading = false
    private var rewarded: RewardedAd? = null
    private var rewardedLoading = false
    private var coinOpens = 0
    private var lastFullScreenAt = 0L

    private var appOpen: AppOpenAd? = null
    private var appOpenLoadedAt = 0L
    private var appOpenLoading = false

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
        if (!BuildConfig.ADS_ENABLED) { logs.add(LogKind.INFO, "Ads are switched off in this version"); onDone(); return }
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
                // If the consent service is unreachable or no message is published yet, still start
                // ads: most users (e.g. Pakistan) need no consent form, and for EEA/UK users Google's
                // fallback consent collection shows the message inside an ad when it is switched on.
                if (!info.canRequestAds()) {
                    logs.add(LogKind.INFO, "Starting ads without a consent form (consent service gave an error)")
                    initialize()
                }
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
        if (!BuildConfig.ADS_ENABLED) return
        if (!initStarted.compareAndSet(false, true)) return
        scope.launch {
            MobileAds.setRequestConfiguration(
                RequestConfiguration.Builder().setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_PG).build(),
            )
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
        if (ad == null || !appOpenAvailable() || showingFullScreen || clock() - prefs.getLong("lastAppOpen", 0L) < APP_OPEN_GAP_MS) { loadAppOpen(); onDone(); return }
        ad.fullScreenContentCallback = fullScreenCallback({ appOpen = null; loadAppOpen() }, onDone) { prefs.edit().putLong("lastAppOpen", clock()).apply() }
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

    /** Call each time the user opens a coin: every 3rd open shows an interstitial. */
    fun onCoinOpened(activity: Activity?) {
        if (!_ready.value) return
        coinOpens++
        if (coinOpens % COIN_OPENS_PER_AD != 0) return
        if (activity == null || showingFullScreen || clock() - lastFullScreenAt < MIN_GAP_MS) { coinOpens--; return }
        val ad = interstitial ?: run { coinOpens--; loadInterstitial(); return }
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

    /**
     * Rewarded ad before a simulation. [onReward] runs once the user earns the reward;
     * if no ad is ready the simulation runs straight away, so nobody is ever blocked.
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
        if (!_ready.value || nativeLoading || _natives.value.size >= NATIVE_COUNT) return
        nativeLoading = true
        val loader = AdLoader.Builder(app, AdIds.native)
            .forNativeAd { ad -> _natives.value = _natives.value + ad }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) { nativeLoading = false }
                override fun onAdLoaded() { nativeLoading = false }
            })
            .withNativeAdOptions(NativeAdOptions.Builder().setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT).build())
            .build()
        loader.loadAds(request(), NATIVE_COUNT - _natives.value.size)
    }

    // ------------------------------------------------------------------ shared

    private fun fullScreenCallback(onGone: () -> Unit, onDone: () -> Unit, onShown: () -> Unit = {}) = object : FullScreenContentCallback() {
        override fun onAdShowedFullScreenContent() { lastFullScreenAt = clock(); onShown() }
        override fun onAdDismissedFullScreenContent() { showingFullScreen = false; onGone(); onDone() }
        override fun onAdFailedToShowFullScreenContent(error: AdError) { showingFullScreen = false; onGone(); onDone() }
    }

    companion object {
        /** At most one app-open ad every 4 hours. */
        const val APP_OPEN_GAP_MS = 4 * 3_600_000L
        /** An interstitial on every 3rd coin opened. */
        const val COIN_OPENS_PER_AD = 3
        /** Never two full-screen ads within 30 seconds. */
        const val MIN_GAP_MS = 30_000L
        /** A native ad after every 10 coins in the list. */
        const val NATIVE_EVERY = 10
        const val NATIVE_COUNT = 3
    }
}

package com.smhsignalpro.app.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.appopen.AppOpenAd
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
 * Light ad setup: consent (UMP), one app-open ad on a fresh start (at most once
 * every 4 hours) and two small banners. No interstitials, rewarded or native ads,
 * so ads never interrupt using the app. Ads are limited to the PG content rating. Unity Ads serves through AdMob mediation, so no Unity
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
                loadAppOpen()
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
        ad.fullScreenContentCallback = fullScreenCallback({ appOpen = null; loadAppOpen() }, onDone)
        showingFullScreen = true
        ad.show(activity)
    }

    // ------------------------------------------------------------------ shared

    private fun fullScreenCallback(onGone: () -> Unit, onDone: () -> Unit) = object : FullScreenContentCallback() {
        override fun onAdShowedFullScreenContent() { prefs.edit().putLong("lastAppOpen", clock()).apply() }
        override fun onAdDismissedFullScreenContent() { showingFullScreen = false; onGone(); onDone() }
        override fun onAdFailedToShowFullScreenContent(error: AdError) { showingFullScreen = false; onGone(); onDone() }
    }

    companion object {
        /** At most one app-open ad every 4 hours. */
        const val APP_OPEN_GAP_MS = 4 * 3_600_000L
    }
}

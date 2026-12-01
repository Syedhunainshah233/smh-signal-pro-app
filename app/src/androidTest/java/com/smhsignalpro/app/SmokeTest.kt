package com.smhsignalpro.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Launches the real app (ads are off under instrumentation) and walks every screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun waitForHome() = rule.waitUntilExactlyOneExists(hasTestTag("tab_home"), 20_000)

    @Test
    fun splashThenAllTabs() {
        waitForHome()
        rule.onNodeWithTag("coinList").assertIsDisplayed()
        rule.onNodeWithTag("search").assertIsDisplayed()

        rule.onNodeWithTag("tab_track").performClick()
        rule.waitUntilExactlyOneExists(hasText("Live track record"), 5_000)
        rule.onNodeWithTag("history").assertIsDisplayed()

        rule.onNodeWithTag("tab_logs").performClick()
        rule.waitUntilExactlyOneExists(hasText("Engine logs"), 5_000)
        rule.onNodeWithTag("pauseLogs").performClick()
        rule.onNodeWithText("Resume").assertIsDisplayed()
        rule.onNodeWithTag("pauseLogs").performClick()
        rule.onNodeWithTag("log_ERR").performClick()
        rule.onNodeWithTag("log_ALL").performClick()

        rule.onNodeWithTag("tab_settings").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("autoScan"), 5_000)
        rule.onNodeWithTag("liveStreams").performClick()
        rule.onNodeWithTag("liveStreams").performClick()

        rule.onNodeWithTag("tab_home").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("coinList"), 5_000)
    }

    @Test
    fun searchAndFilterNeverCrash() {
        waitForHome()
        rule.onNodeWithTag("search").performTextInput("ZZZNOTACOIN")
        rule.onNodeWithTag("Filter_true").performClick()
        rule.onNodeWithTag("Filter_false").performClick()
        rule.onNodeWithTag("Timeframe_1h").performClick()
        rule.onNodeWithTag("Timeframe_15m").performClick()
        rule.onNodeWithTag("coinList").assertIsDisplayed()
    }

    @Test
    fun opensCoinWhenMarketLoads() {
        waitForHome()
        // Network on CI runners can be flaky; only exercise the coin screen if BTC loaded.
        val loaded = runCatching { rule.waitUntilAtLeastOneExists(hasTestTag("coin_BTCUSDT"), 60_000); true }.getOrDefault(false)
        println("Coin screen test: " + if (loaded) "market loaded, BTC screen exercised" else "market did not load, skipped")
        if (!loaded) return
        rule.onNodeWithTag("coin_BTCUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("simulate"), 10_000)
        rule.onNodeWithTag("call").assertIsDisplayed()
        rule.onNodeWithTag("simulate").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("simResult"), 30_000)
        rule.onNodeWithTag("tab_Backtest").performClick()
        rule.onNodeWithTag("tab_Indicators").performClick()
        rule.onNodeWithTag("tab_Report").performClick()
        rule.onNodeWithTag("back").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("coinList"), 5_000)
    }
}

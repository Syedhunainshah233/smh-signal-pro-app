package com.smhsignalpro.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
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

        rule.onNodeWithTag("tab_paper").performClick()
        rule.waitUntilExactlyOneExists(hasText("Paper trading"), 5_000)
        rule.onNodeWithTag("paperEquity").assertIsDisplayed()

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
        assumeTrue("market data did not load on this emulator", loaded)
        rule.onNodeWithTag("coin_BTCUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("simulate"), 10_000)
        rule.onNodeWithTag("call").assertIsDisplayed()
        rule.onNodeWithTag("simulate").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("simResult"), 30_000)
        rule.onNodeWithTag("tab_Backtest").performScrollTo().performClick()
        rule.onNodeWithTag("tab_Indicators").performScrollTo().performClick()
        rule.onNodeWithTag("tab_Report").performScrollTo().performClick()
        rule.onNodeWithTag("back").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("coinList"), 5_000)
    }

    @Test
    fun proChartDrawAndPaperTrade() {
        waitForHome()
        rule.onNodeWithTag("tab_paper").performClick()
        rule.onNodeWithTag("paperReset").performClick()
        rule.onNodeWithTag("reset_10000").performClick()
        rule.onNodeWithTag("paperList").performScrollToKey("openTitle")
        rule.waitUntilExactlyOneExists(hasText("Open positions (0)"), 5_000)
        rule.onNodeWithTag("tab_home").performClick()
        val loaded = runCatching { rule.waitUntilAtLeastOneExists(hasTestTag("coin_BTCUSDT"), 60_000); true }.getOrDefault(false)
        assumeTrue("market data did not load on this emulator", loaded)
        rule.onNodeWithTag("coin_BTCUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("openPro"), 10_000)
        rule.onNodeWithTag("openPro").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("chartReady"), 30_000)
        rule.onNodeWithTag("tf_1h").performClick()
        for (t in listOf("tool_trend", "tool_none", "ind_ema", "ind_ema")) rule.onNodeWithTag(t).performScrollTo().performClick()
        rule.onNodeWithTag("tf_15m").performClick()
        rule.waitUntil(30_000) { runCatching { rule.onNodeWithTag("paperBuy").assertIsEnabled(); true }.getOrDefault(false) }
        rule.onNodeWithTag("paperBuy").performClick()
        rule.waitUntilExactlyOneExists(hasText("Bought", substring = true), 5_000)
        rule.onNodeWithTag("proBack").performClick()
        rule.onNodeWithTag("back").performClick()
        rule.onNodeWithTag("tab_paper").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("paperList"), 5_000)
        val g = rule.activity.applicationContext.graph
        rule.waitUntil(5_000) { g.paper.account.value.open.any { it.symbol == "BTCUSDT" && it.source == "manual" } }
        val n = g.paper.account.value.open.size
        rule.onNodeWithTag("paperList").performScrollToKey("openTitle")
        rule.waitUntilExactlyOneExists(hasText("Open positions ($n)"), 5_000)
    }

    /** Works without market data: opens the Pro chart from a notification-style intent and uses the drawing tools. */
    @Test
    fun proChartOpensOffline() {
        waitForHome()
        rule.runOnUiThread {
            rule.activity.startActivity(
                android.content.Intent(rule.activity, MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_SYMBOL, "BTCUSDT"),
            )
        }
        rule.waitUntilExactlyOneExists(hasTestTag("openPro"), 10_000)
        rule.onNodeWithTag("openPro").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("chartReady"), 30_000)
        for (t in listOf("tool_trend", "tool_ray", "tool_hline", "tool_rect", "tool_fib", "tool_erase", "tool_none", "ind_vwap", "ind_vol")) rule.onNodeWithTag(t).performScrollTo().performClick()
        for (t in listOf("tf_4h", "tf_1d")) rule.onNodeWithTag(t).performClick()
        rule.onNodeWithTag("tool_clear").performScrollTo().performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithTag("paperAmount").assertIsDisplayed()
        rule.onNodeWithTag("proBack").performClick()
    }
}

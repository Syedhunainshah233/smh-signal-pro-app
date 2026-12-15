package com.smhsignalpro.app

import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smhsignalpro.app.data.Paper
import com.smhsignalpro.app.engine.Candle
import com.smhsignalpro.app.engine.SignalMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/**
 * End-to-end flows with demo candles (no network needed): every button a user can press,
 * the paper-trading money flow, a forced signal (card, sound, track record, auto paper trade),
 * the Pro chart with a real drawing, and every setting.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FullFlowTest {
    @After
    fun cleanUp() {
        val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SmhApp
        runBlocking { app.graph.scanner.resetForTest() }
        app.graph.paper.reset(com.smhsignalpro.app.data.Paper.DEFAULT_START)
        app.graph.scanner.update { it.copy(autoScan = true, liveStreams = true, autoPaper = false) }
    }

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val g get() = rule.activity.applicationContext.graph

    private fun candles(seed: Long, start: Double): List<Candle> {
        val rnd = Random(seed)
        var p = start
        val t0 = System.currentTimeMillis() / 900_000 * 900_000 - 899L * 900_000
        return List(900) { i ->
            val o = p
            p *= Math.exp(0.0003 + 0.006 * rnd.nextGaussian())
            val v = 100 + 200 * rnd.nextDouble()
            Candle(t0 + i * 900_000L, o, maxOf(o, p) * (1 + .002 * rnd.nextDouble()), minOf(o, p) * (1 - .002 * rnd.nextDouble()), p, v, v * p, v * (.4 + .3 * rnd.nextDouble()))
        }
    }

    @Before
    fun setUp() {
        rule.waitUntilExactlyOneExists(hasTestTag("tab_home"), 20_000)
        rule.waitUntil(15_000) { rule.onAllNodesWithText("Crypto signals, 100% free").fetchSemanticsNodes().isEmpty() }
        // Quiet engine, known settings, clean paper account.
        g.scanner.update { it.copy(iv = "15m", autoScan = false, liveStreams = false, alerts = false, sound = true, autoPaper = false, mode = SignalMode.STRICT, minAcc = 60) }
        rule.waitUntil(60_000) { !g.scanner.state.value.scanning }
        g.paper.reset(Paper.DEFAULT_START)
        g.scanner.clearHistory()
        runBlocking {
            g.scanner.loadForTest(mapOf("BTCUSDT" to candles(1, 97000.0), "ETHUSDT" to candles(2, 3600.0), "SOLUSDT" to candles(3, 210.0), "XRPUSDT" to candles(4, 2.4)))
        }
        rule.waitUntilAtLeastOneExists(hasTestTag("coin_BTCUSDT"), 10_000)
    }

    private fun tab(name: String) { rule.onNodeWithTag("tab_$name").performClick(); rule.waitForIdle() }

    @Test
    fun homeSearchFilterAndCoinScreen() {
        rule.onNodeWithTag("search").performTextInput("ETH")
        rule.waitUntilExactlyOneExists(hasTestTag("coin_ETHUSDT"), 5_000)
        assertTrue(rule.onAllNodesWithText("BTC", substring = false).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag("search").performTextClearance()
        rule.onNodeWithTag("Filter_true").performClick()
        rule.waitUntilExactlyOneExists(hasText("passes the", substring = true), 5_000)
        rule.onNodeWithTag("Filter_false").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("coin_BTCUSDT"), 5_000)

        rule.onNodeWithTag("coin_BTCUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("simulate"), 10_000)
        rule.onNodeWithTag("call").assertIsDisplayed()
        rule.onNodeWithTag("simulate").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("simResult"), 30_000)
        rule.onNodeWithTag("tab_Backtest").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("equity"), 5_000)
        rule.onNodeWithTag("tab_Indicators").performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasText("RSI (14)"), 5_000)
        rule.onNodeWithTag("tab_Report").performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasText("Edge checks (v1.1)"), 5_000)
        rule.onNodeWithTag("back").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("coin_BTCUSDT"), 5_000)
    }

    @Test
    fun paperTradingMoneyFlow() {
        rule.onNodeWithTag("coin_ETHUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("paperBull"), 10_000)
        rule.onNodeWithTag("paperBull").performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasText("Paper Bullish trade opened", substring = true), 5_000)
        rule.onNodeWithTag("paperBear").performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasText("Paper Bearish trade opened", substring = true), 5_000)
        assertEquals(2, g.paper.account.value.open.size)
        val p = g.paper.account.value.open.first()
        assertTrue("TP/SL set from the plan", p.tp != null && p.sl != null)

        rule.onNodeWithTag("back").performClick()
        tab("paper")
        rule.onNodeWithTag("paperList").performScrollToKey("openTitle")
        rule.waitUntilExactlyOneExists(hasText("Open positions (2)"), 5_000)
        val id = g.paper.account.value.open.first().id
        rule.onNodeWithTag("paperList").performScrollToKey("o$id")
        rule.onNodeWithTag("close_$id").performClick()
        rule.waitUntil(5_000) { g.paper.account.value.history.size == 1 }
        rule.onNodeWithTag("paperList").performScrollToKey("stats")
        rule.waitUntilExactlyOneExists(hasTestTag("paperWinLoss"), 5_000)
        val acc = g.paper.account.value
        val st = Paper.stats(acc, emptyMap())
        assertEquals(1, st.wins + st.losses)
        // money is conserved: cash + locked margin + realized fees/pnl
        assertEquals(Paper.DEFAULT_START + acc.history.sumOf { it.pnl } - acc.open.sumOf { it.feeOpen }, acc.cash + acc.open.sumOf { it.usd }, 1e-6)

        rule.onNodeWithTag("paperList").performScrollToKey("head")
        rule.onNodeWithTag("paperReset").performClick()
        rule.onNodeWithTag("reset_1000").performClick()
        rule.waitUntil(5_000) { g.paper.account.value.start == 1000.0 && g.paper.account.value.open.isEmpty() }
    }

    @Test
    fun forcedSignalRingsShowsAndAutoTrades() {
        g.scanner.update { it.copy(autoPaper = true) }
        val before = SignalSound.plays
        val hist0 = g.scanner.history.value.size
        runBlocking { g.scanner.forceSignalForTest("SOLUSDT", "DOWN") }
        rule.waitUntilAtLeastOneExists(hasText("BEARISH"), 5_000)
        // only the real signal carries the SIGNAL tag; every other card says "No signal"
        // (tags sit inside the clickable card, so they are only visible in the unmerged tree)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("signalTag", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("noSignal", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        // the signal card says when to enter (or that the entry window has passed)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("cardTimeline", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { SignalSound.plays == before + 1 }
        rule.waitUntil(5_000) { g.scanner.history.value.size == hist0 + 1 }
        rule.waitUntil(5_000) { g.paper.account.value.open.any { it.symbol == "SOLUSDT" && it.side == -1 && it.source == "auto" } }
        rule.onNodeWithTag("Filter_true").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("coin_SOLUSDT"), 5_000)
        rule.onNodeWithTag("Filter_false").performClick()
        tab("track")
        rule.waitUntilAtLeastOneExists(hasText("BEARISH"), 5_000)
        rule.onNodeWithTag("clearHistory").performClick()
        rule.onNodeWithText("Cancel").performClick()
        tab("home")
        runBlocking { g.scanner.forceSignalForTest("SOLUSDT", null) }
        // sound off: a new signal must stay silent
        g.scanner.update { it.copy(sound = false, autoPaper = false) }
        val quiet = SignalSound.plays
        runBlocking { g.scanner.forceSignalForTest("XRPUSDT", "UP") }
        rule.waitUntilAtLeastOneExists(hasText("BULLISH"), 5_000)
        Thread.sleep(500)
        assertEquals(quiet, SignalSound.plays)
        runBlocking { g.scanner.forceSignalForTest("XRPUSDT", null) }
    }

    @Test
    fun proChartTradesAndDraws() {
        g.store.saveDrawings("BTCUSDT", "[]")
        rule.onNodeWithTag("coin_BTCUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("openPro"), 10_000)
        rule.onNodeWithTag("openPro").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("chartReady"), 30_000)
        rule.onNodeWithTag("proBack").assertIsDisplayed()
        // price comes from the scanner even without network, so trading works at once
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("paperBuy").assertIsEnabled(); true }.getOrDefault(false) }
        rule.onNodeWithTag("paperBuy").performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasText("Bought", substring = true), 5_000)
        rule.onNodeWithTag("paperSell").performClick()
        rule.waitUntil(5_000) { g.paper.account.value.open.count { it.symbol == "BTCUSDT" } == 2 }
        val id = g.paper.account.value.open.first().id
        rule.onNodeWithTag("paperClose_$id").performScrollTo().performClick()
        rule.waitUntil(5_000) { g.paper.account.value.open.count { it.symbol == "BTCUSDT" } == 1 }

        // draw a trend line with a real finger drag on the chart
        // draw only once the chart has candles (from the network or the offline fallback)
        fun js(code: String): String? {
            var out: String? = null
            val latch = java.util.concurrent.CountDownLatch(1)
            rule.runOnUiThread { com.smhsignalpro.app.ui.screens.ChartDebug.web?.get()?.evaluateJavascript(code) { out = it; latch.countDown() } ?: latch.countDown() }
            latch.await(1, java.util.concurrent.TimeUnit.SECONDS)
            return out
        }
        rule.waitUntil(30_000) { (js("SMH.bars()")?.toIntOrNull() ?: 0) > 0 }
        rule.waitForIdle()
        rule.onNodeWithTag("tool_trend").performScrollTo().performClick()
        // wait until the page has switched to the trend tool (the command reaches the WebView asynchronously)
        rule.waitUntil(5_000) {
            var t: String? = null
            val latch = java.util.concurrent.CountDownLatch(1)
            rule.runOnUiThread { com.smhsignalpro.app.ui.screens.ChartDebug.web?.get()?.evaluateJavascript("SMH.tool()") { t = it; latch.countDown() } ?: latch.countDown() }
            latch.await(1, java.util.concurrent.TimeUnit.SECONDS)
            t == "\"trend\""
        }
        rule.onNodeWithTag("proChart").performTouchInput {
            swipe(Offset(width * 0.25f, height * 0.6f), Offset(width * 0.6f, height * 0.3f), 600)
        }
        val drawn = runCatching { rule.waitUntil(8_000) { g.store.loadDrawings("BTCUSDT").contains("\"trend\"") }; true }.getOrDefault(false)
        if (!drawn) {
            var dbg: String? = null
            rule.runOnUiThread { com.smhsignalpro.app.ui.screens.ChartDebug.web?.get()?.evaluateJavascript("SMH.debug()+' count='+SMH.count()") { dbg = it } }
            runCatching { rule.waitUntil(3_000) { dbg != null } }
            throw AssertionError("drawing not saved: debug=$dbg errors=${com.smhsignalpro.app.ui.screens.ChartDebug.errors}")
        }
        // erase it again
        rule.onNodeWithTag("tool_clear").performScrollTo().performClick()
        rule.onNodeWithTag("confirmClearDrawings").performClick()
        rule.waitUntil(8_000) { g.store.loadDrawings("BTCUSDT") == "[]" }
        for (t in listOf("tf_1h", "tf_15m")) rule.onNodeWithTag(t).performScrollTo().performClick()
        val errs = com.smhsignalpro.app.ui.screens.ChartDebug.errors.toList()
        assertTrue("Chart JavaScript errors: $errs", errs.isEmpty())
        rule.onNodeWithTag("proBack").performScrollTo().performClick()
    }

    @Test
    fun everySettingAndLogs() {
        tab("settings")
        for (t in listOf("Mode_STANDARD", "Mode_CLASSIC", "Mode_STRICT")) {
            rule.onNodeWithTag(t).performScrollTo().performClick()
        }
        assertEquals(SignalMode.STRICT, g.scanner.settings.value.mode)
        rule.onNodeWithTag("MinAcc_65").performScrollTo().performClick()
        rule.waitUntil(3_000) { g.scanner.settings.value.minAcc == 65 }
        rule.onNodeWithTag("MinAcc_60").performScrollTo().performClick()
        rule.onNodeWithTag("Plan_HIGH_WIN").performScrollTo().performClick()
        rule.waitUntil(3_000) { g.scanner.settings.value.plan.key == "hw" }
        rule.onNodeWithTag("Plan_BALANCED").performScrollTo().performClick()
        for (t in listOf("sound", "sound", "autoScan", "autoScan", "liveStreams", "liveStreams")) rule.onNodeWithTag(t).performScrollTo().performClick()
        assertTrue(g.scanner.settings.value.sound)
        // settings survive a restart of the store
        assertEquals(g.scanner.settings.value, g.store.loadSettings())

        tab("logs")
        rule.onNodeWithTag("pauseLogs").performClick()
        rule.onNodeWithText("Resume").assertIsDisplayed()
        rule.onNodeWithTag("pauseLogs").performClick()
        for (k in listOf("INFO", "SIG", "ERR", "ALL")) rule.onNodeWithTag("log_$k").performScrollTo().performClick()
        rule.onNodeWithTag("clearLogs").performClick()
        tab("track")
        rule.onNodeWithTag("history").assertIsDisplayed()
        tab("home")
    }
}

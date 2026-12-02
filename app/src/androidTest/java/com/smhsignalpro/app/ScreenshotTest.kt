package com.smhsignalpro.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.services.storage.TestStorage
import com.smhsignalpro.app.engine.Candle
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/** Captures every screen with demo candles (no network needed) for layout review. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {
    @After
    fun cleanUp() {
        val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SmhApp
        runBlocking { app.graph.scanner.resetForTest() }
        app.graph.paper.reset(com.smhsignalpro.app.data.Paper.DEFAULT_START)
        app.graph.scanner.update { it.copy(autoScan = true, liveStreams = true, autoPaper = false) }
    }

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun candles(seed: Long, start: Double): List<Candle> {
        val rnd = Random(seed)
        var p = start
        val t0 = System.currentTimeMillis() / 900_000 * 900_000 - 899L * 900_000
        return List(900) { i ->
            val o = p
            p *= Math.exp(0.0004 + 0.006 * rnd.nextGaussian())
            val v = 100 + 200 * rnd.nextDouble()
            Candle(t0 + i * 900_000L, o, maxOf(o, p) * (1 + .002 * rnd.nextDouble()), minOf(o, p) * (1 - .002 * rnd.nextDouble()), p, v, v * p, v * (.4 + .3 * rnd.nextDouble()))
        }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(400)
        rule.waitForIdle()
        // captureToImage can time out while a WebView is drawing; retry a few times.
        var bmp: Bitmap? = null
        for (attempt in 1..4) {
            bmp = runCatching { rule.onRoot().captureToImage().asAndroidBitmap() }.getOrNull()
            if (bmp != null) break
            Thread.sleep(700)
        }
        if (bmp == null) return
        TestStorage().openOutputFile("shots/$name.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Swipe in the middle of the screen (the bottom edge is the navigation bar / gesture area). */
    private fun swipe() { rule.onRoot().performTouchInput { swipeUp(startY = top + height * 0.75f, endY = top + height * 0.2f, durationMillis = 400) } }

    @Test
    fun captureAllScreens() {
        rule.waitUntilExactlyOneExists(hasTestTag("tab_home"), 20_000)
        rule.waitUntil(15_000) { rule.onAllNodesWithText("Crypto signals, 100% free").fetchSemanticsNodes().isEmpty() }
        val g = rule.activity.applicationContext.graph
        runBlocking {
            g.scanner.loadForTest(
                mapOf("BTCUSDT" to candles(1, 97000.0), "ETHUSDT" to candles(2, 3600.0), "SOLUSDT" to candles(3, 210.0), "XRPUSDT" to candles(4, 2.4), "DOGEUSDT" to candles(5, 0.38), "PEPEUSDT" to candles(6, 0.0000123)),
            )
        }
        rule.waitUntilAtLeastOneExists(hasTestTag("coin_BTCUSDT"), 10_000)
        shot("01-home")
        rule.onNodeWithTag("coin_BTCUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("simulate"), 10_000)
        shot("02-coin")
        swipe(); shot("03-coin-scroll1")
        swipe(); shot("04-coin-scroll2")
        swipe(); swipe(); shot("05-coin-scroll3")
        rule.onNodeWithTag("back").performClick()
        rule.onNodeWithTag("tab_paper").performClick(); shot("06-paper")
        rule.onNodeWithTag("tab_track").performClick(); shot("07-track")
        rule.onNodeWithTag("tab_logs").performClick(); shot("08-logs")
        rule.onNodeWithTag("tab_settings").performClick(); shot("09-settings")
        swipe(); shot("10-settings-scroll")
        rule.onNodeWithTag("tab_home").performClick()
        rule.onNodeWithTag("search").performTextInput("BTC")
        rule.waitUntilAtLeastOneExists(hasTestTag("coin_BTCUSDT"), 10_000)
        rule.onNodeWithTag("coin_BTCUSDT").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("openPro"), 10_000)
        rule.onNodeWithTag("openPro").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("chartReady"), 30_000)
        rule.waitUntil(30_000) { runCatching { rule.onNodeWithTag("paperBuy").assertIsEnabled(); true }.getOrDefault(false) }
        Thread.sleep(2500)
        shot("11-pro-chart")
        rule.onNodeWithTag("proBack").assertIsDisplayed()
        rule.onNodeWithTag("tf_1h").assertIsDisplayed()
        // The WebView chart is drawn by the GPU, so ask the page itself for an image of the chart.
        com.smhsignalpro.app.ui.screens.ChartDebug.snapshot = null
        rule.runOnUiThread { com.smhsignalpro.app.ui.screens.ChartDebug.web?.get()?.evaluateJavascript("SMH.snapshot()", null) }
        runCatching { rule.waitUntil(15_000) { com.smhsignalpro.app.ui.screens.ChartDebug.snapshot != null } }
        val errs = com.smhsignalpro.app.ui.screens.ChartDebug.errors.toList()
        org.junit.Assert.assertTrue("Chart JavaScript errors: $errs", errs.isEmpty())
        org.junit.Assert.assertNotNull("chart did not return a snapshot", com.smhsignalpro.app.ui.screens.ChartDebug.snapshot)
        var dbg: String? = null
        rule.runOnUiThread { com.smhsignalpro.app.ui.screens.ChartDebug.web?.get()?.evaluateJavascript("SMH.debug()") { dbg = it } }
        runCatching { rule.waitUntil(5_000) { dbg != null } }
        val wv = com.smhsignalpro.app.ui.screens.ChartDebug.web?.get()
        val size = com.smhsignalpro.app.ui.screens.ChartDebug.snapshot!!.length
        org.junit.Assert.assertTrue("chart image too small ($size chars) debug=$dbg view=${wv?.width}x${wv?.height}", size > 20_000)
        val png = android.util.Base64.decode(com.smhsignalpro.app.ui.screens.ChartDebug.snapshot!!.substringAfter(","), android.util.Base64.DEFAULT)
        TestStorage().openOutputFile("shots/11b-chart-canvas.png").use { it.write(png) }
        rule.onNodeWithTag("tool_trend").performScrollTo().performClick(); shot("12-pro-tool")
    }
}

package com.smhsignalpro.app.ui

import com.smhsignalpro.app.data.Paper
import com.smhsignalpro.app.data.PaperAccount
import com.smhsignalpro.app.engine.Candle
import com.smhsignalpro.app.ui.screens.ChartJson
import com.smhsignalpro.app.ui.screens.equityCurve
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartJsonTest {
    @Test
    fun dataAndUpdate() {
        val k = listOf(Candle(1000, 1.0, 2.0, 0.5, 1.5, 10.0, 15.0, 6.0))
        val o = JSONObject(ChartJson.data(k, "1h"))
        assertEquals(3600, o.getLong("barSec"))
        val c = o.getJSONArray("candles").getJSONObject(0)
        assertEquals(1000L, c.getLong("t")); assertEquals(1.5, c.getDouble("c"), 0.0); assertEquals(10.0, c.getDouble("v"), 0.0)
        assertEquals(1.5, JSONObject(ChartJson.update(k[0])).getDouble("c"), 0.0)
        assertEquals(listOf(60L, 300L, 900L, 3600L, 14400L, 86400L), ChartJson.TIMEFRAMES.map { ChartJson.barSec(it) })
    }

    @Test
    fun linesMarkersAndCurve() {
        var a = (Paper.open(PaperAccount(), "BTCUSDT", 1, 100.0, 10.0, 9.0, 12.0, 5000, "m") as Paper.Result.Ok).account
        a = (Paper.open(a, "ETHUSDT", -1, 100.0, 10.0, null, null, 5000, "m") as Paper.Result.Ok).account
        val lines = ChartJson.lines(a, "BTCUSDT", Triple("UP", 13.0, 8.0))
        assertEquals(listOf("LONG #1", "TP #1", "SL #1", "Signal BULLISH TP", "Signal SL"), lines.map { it.title })
        assertEquals(true, lines.last().dashed)
        assertEquals(5, JSONArray(ChartJson.linesJson(lines)).length())
        a = Paper.close(a, 1, 12.0, 9000, "TP")
        val m = JSONArray(ChartJson.markers(a, "BTCUSDT", 0))
        assertEquals(2, m.length()) // entry + exit of the closed BTC trade
        assertEquals(0, JSONArray(ChartJson.markers(a, "BTCUSDT", 10_000)).length())
        val curve = equityCurve(a)
        assertEquals(listOf(10_000.0, 10_000.0 + a.history.single().pnl), curve)
    }

    @Test
    fun shortReasons() {
        assertEquals("needs more trades", com.smhsignalpro.app.ui.screens.shortWhy("backtest too small (6 trades, need 25)"))
        assertEquals("edge may be luck", com.smhsignalpro.app.ui.screens.shortWhy("deflated Sharpe 0.12 (edge may be luck)"))
        assertEquals("against BTC trend", com.smhsignalpro.app.ui.screens.shortWhy("against BTC trend"))
        assertEquals("market against", com.smhsignalpro.app.ui.screens.shortWhy("market not with this move (32% of coins)"))
        assertEquals("below your accuracy", com.smhsignalpro.app.ui.screens.shortWhy("backtest 52% < 60% target"))
        assertEquals("higher timeframe disagrees", com.smhsignalpro.app.ui.screens.shortWhy("1h trend disagrees (+0.30)"))
        assertEquals("no clear edge", com.smhsignalpro.app.ui.screens.shortWhy(""))
        assertEquals("new listing, too little history", com.smhsignalpro.app.ui.screens.shortWhy("risky coin: new listing, too little history"))
    }
}

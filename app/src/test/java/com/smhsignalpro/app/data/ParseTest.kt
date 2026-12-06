package com.smhsignalpro.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ParseTest {
    private fun t(sym: String, qv: String, count: Long = 10) =
        """{"symbol":"$sym","lastPrice":"1.5","priceChangePercent":"-2.25","quoteVolume":"$qv","count":$count,"highPrice":"2","lowPrice":"1"}"""

    @Test
    fun tickersAndUniverse() {
        val body = "[" + listOf(
            t("BTCUSDT", "900"), t("ETHUSDT", "800"), t("USDCUSDT", "5000"), t("FDUSDUSDT", "4000"),
            t("BTCUPUSDT", "700"), t("ETHBTC", "9999"), t("DEADUSDT", "0"), t("ZEROUSDT", "50", 0), t("SOLUSDT", "100"),
        ).joinToString(",") + "]"
        val all = Parse.tickers(body)
        assertEquals(9, all.size)
        assertEquals(-2.25, all[0].changePct, 0.0)
        assertEquals(listOf("BTCUSDT", "ETHUSDT", "SOLUSDT"), Parse.universe(all, 40).map { it.symbol })
        assertEquals(listOf("BTCUSDT", "ETHUSDT"), Parse.universe(all, 2).map { it.symbol })
    }

    @Test
    fun tickerMissingFieldsDefaultToZero() {
        val x = Parse.tickers("""[{"symbol":"AUSDT"}]""").single()
        assertEquals(0.0, x.last, 0.0)
        assertEquals(0L, x.count)
    }

    @Test
    fun klines() {
        val k = Parse.klines("""[[1700000000000,"1.0","2.0","0.5","1.5","100.0",1700000059999,"150.0",42,"60.0","90.0","0"]]""")
        val c = k.single()
        assertEquals(1700000000000, c.t)
        assertEquals(1.0, c.o, 0.0); assertEquals(2.0, c.h, 0.0); assertEquals(0.5, c.l, 0.0); assertEquals(1.5, c.c, 0.0)
        assertEquals(100.0, c.v, 0.0); assertEquals(150.0, c.qv, 0.0); assertEquals(60.0, c.tb, 0.0)
    }

    @Test
    fun depth() {
        val (b, a) = Parse.depth("""{"lastUpdateId":1,"bids":[["10.0","2.0"],["9.9","1.0"]],"asks":[["10.1","3.0"]]}""")
        assertEquals(listOf(10.0 to 2.0, 9.9 to 1.0), b)
        assertEquals(listOf(10.1 to 3.0), a)
    }

    @Test
    fun futures() {
        val f = Parse.premiumIndex("""[{"symbol":"BTCUSDT","lastFundingRate":"0.0001","nextFundingTime":123},{"symbol":"XUSDT","lastFundingRate":""}]""")
        assertEquals(setOf("BTCUSDT"), f.keys)
        assertEquals(0.0001, f.getValue("BTCUSDT").rate, 0.0)
        assertEquals(123L, f.getValue("BTCUSDT").nextTime)
        val oi = Parse.openInterest("""[{"sumOpenInterest":"100","sumOpenInterestValue":"5"},{"sumOpenInterest":"110","sumOpenInterestValue":"7"}]""")!!
        assertEquals(110.0 / 100.0 - 1, oi.first, 0.0)
        assertEquals(7.0, oi.second, 0.0)
        assertNull(Parse.openInterest("""[{"sumOpenInterest":"100","sumOpenInterestValue":"5"}]"""))
        assertEquals(1.25, Parse.longShort("""[{"longShortRatio":"1.25"}]""")!!, 0.0)
        assertNull(Parse.longShort("[]"))
        assertEquals(1.0, Parse.takerRatio("""[{"buySellRatio":"0.5"},{"buySellRatio":"1.5"}]""")!!, 0.0)
        assertNull(Parse.takerRatio("[]"))
    }

    @Test
    fun fearGreed() {
        val fg = Parse.fearGreed("""{"data":[{"value":"70","value_classification":"Greed"},{"value":"50","value_classification":"Neutral"}]}""")
        assertEquals(70.0, fg.value, 0.0)
        assertEquals("Greed", fg.label)
        assertEquals(60.0, fg.avg7, 0.0)
    }

    @Test
    fun blsRequestAndSymbols() {
        val req = org.json.JSONObject(Parse.blsRequest(LocalDate.of(2026, 12, 1)))
        assertEquals(setOf("seriesid", "startyear", "endyear"), req.keys().asSequence().toSet())
        assertEquals("""["CUUR0000SA0","CUSR0000SA0"]""", req.getJSONArray("seriesid").toString())
        assertEquals("2024", req.getString("startyear"))
        assertEquals("2026", req.getString("endyear"))
        assertEquals("%5B%22BTCUSDT%22%2C%22ETHUSDT%22%5D", Parse.symbolsParam(listOf("BTCUSDT", "ETHUSDT")))
    }

    @Test
    fun klineEvent() {
        val c = Parse.klineEvent("""{"e":"kline","E":1,"s":"BTCUSDT","k":{"t":1700000000000,"T":1700000059999,"s":"BTCUSDT","i":"1m","o":"1.0","c":"1.5","h":"2.0","l":"0.5","v":"100","n":5,"x":false,"q":"150","V":"60","Q":"90"}}""")!!
        assertEquals(1700000000000, c.t)
        assertEquals(1.5, c.c, 0.0); assertEquals(2.0, c.h, 0.0); assertEquals(60.0, c.tb, 0.0); assertEquals(150.0, c.qv, 0.0)
        assertNull(Parse.klineEvent("""{"result":null,"id":1}"""))
        assertNull(Parse.klineEvent("not json"))
        assertNull(Parse.klineEvent("""{"k":{"t":1,"o":"x"}}"""))
    }

    @Test
    fun intervalsInMilliseconds() {
        assertEquals(900_000L, intervalMs("15m"))
        assertEquals(3_600_000L, intervalMs("1h"))
        assertEquals(14_400_000L, intervalMs("4h"))
        assertEquals(86_400_000L, intervalMs("1d"))
        assertEquals(0L, intervalMs("x"))
    }

    @Test
    fun pagesJoinInOrderWithoutDuplicates() {
        fun c(t: Long, p: Double) = com.smhsignalpro.app.engine.Candle(t, p, p, p, p, 1.0, p, 0.5)
        val older = listOf(c(1, 1.0), c(2, 2.0), c(3, 3.0))
        val newer = listOf(c(3, 30.0), c(4, 4.0))
        val j = joinPages(older, newer)
        assertEquals(listOf(1L, 2L, 3L, 4L), j.map { it.t })
        assertEquals(30.0, j[2].c, 0.0)
    }
}

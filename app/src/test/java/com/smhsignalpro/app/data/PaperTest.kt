package com.smhsignalpro.app.data

import com.smhsignalpro.app.engine.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperTest {
    private fun ok(r: Paper.Result): Paper.Result.Ok = r as? Paper.Result.Ok ?: throw AssertionError((r as Paper.Result.Error).message)

    @Test
    fun longWinWithFees() {
        val a0 = PaperAccount()
        val o = ok(Paper.open(a0, "BTCUSDT", 1, 1000.0, 100.0, 95.0, 110.0, 1, "manual"))
        assertEquals(10.0, o.position.qty, 1e-12)
        assertEquals(1.0, o.position.feeOpen, 1e-12)
        assertEquals(10_000.0 - 1000 - 1, o.account.cash, 1e-9)
        val a = Paper.close(o.account, o.position.id, 110.0, 2, "Manual")
        val t = a.history.single()
        // gross +100, fees 1 + 1.1
        assertEquals(100.0 - 1.0 - 1.1, t.pnl, 1e-9)
        assertEquals(10_000.0 + t.pnl, a.cash, 1e-9)
        assertTrue(t.win)
        assertTrue(a.open.isEmpty())
        assertEquals(2L, a.nextId)
    }

    @Test
    fun shortLoss() {
        val o = ok(Paper.open(PaperAccount(), "ETHUSDT", -1, 500.0, 2000.0, 2100.0, 1800.0, 1, "manual"))
        val a = Paper.close(o.account, o.position.id, 2100.0, 2, "SL")
        val t = a.history.single()
        val qty = 0.25
        assertEquals(-100.0 * qty - 0.5 - qty * 2100 * Paper.FEE, t.pnl, 1e-9)
        assertTrue(!t.win)
        assertEquals(10_000.0 + t.pnl, a.cash, 1e-9)
    }

    @Test
    fun validation() {
        val a = PaperAccount(cash = 100.0)
        assertTrue((Paper.open(a, "X", 1, 100.0, 1.0, null, null, 0, "m") as Paper.Result.Error).message.startsWith("Not enough"))
        assertTrue(Paper.open(a, "X", 1, 0.0, 1.0, null, null, 0, "m") is Paper.Result.Error)
        assertTrue(Paper.open(a, "X", 1, 10.0, 0.0, null, null, 0, "m") is Paper.Result.Error)
        assertTrue(Paper.open(a, "X", 2, 10.0, 1.0, null, null, 0, "m") is Paper.Result.Error)
        assertTrue((Paper.open(a, "X", 1, 10.0, 1.0, 1.1, null, 0, "m") as Paper.Result.Error).message.contains("below"))
        assertTrue((Paper.open(a, "X", -1, 10.0, 1.0, 0.9, null, 0, "m") as Paper.Result.Error).message.contains("above"))
        assertTrue((Paper.open(a, "X", 1, 10.0, 1.0, null, 0.9, 0, "m") as Paper.Result.Error).message.contains("above"))
        assertTrue(Paper.open(a, "X", 1, 99.0, 1.0, null, null, 0, "m") is Paper.Result.Ok)
        assertEquals(a, Paper.close(a, 42, 1.0, 0, "Manual"))
    }

    @Test
    fun autoCloseOnPricesAndCandles() {
        var a = ok(Paper.open(PaperAccount(), "A", 1, 100.0, 10.0, 9.0, 12.0, 1000, "auto")).account
        a = ok(Paper.open(a, "B", -1, 100.0, 10.0, 11.0, 8.0, 1000, "auto")).account
        a = Paper.onPrices(a, mapOf("A" to 10.5, "B" to 10.4), 2000)
        assertEquals(2, a.open.size)
        a = Paper.onPrices(a, mapOf("A" to 12.3, "B" to 11.2), 3000)
        assertTrue(a.open.isEmpty())
        // exits at the level, not the price that crossed it
        assertEquals(12.0, a.history.first { it.pos.symbol == "A" }.exit, 0.0)
        assertEquals("TP", a.history.first { it.pos.symbol == "A" }.reason)
        assertEquals(11.0, a.history.first { it.pos.symbol == "B" }.exit, 0.0)
        assertEquals("SL", a.history.first { it.pos.symbol == "B" }.reason)

        // a candle that touches both: stop first; candles before the entry are ignored
        var c = ok(Paper.open(PaperAccount(), "C", 1, 100.0, 10.0, 9.0, 12.0, 60_000, "m")).account
        val ks = listOf(Candle(0, 10.0, 13.0, 8.0, 10.0, 1.0, 1.0, .5), Candle(60_000, 10.0, 10.5, 9.5, 10.0, 1.0, 1.0, .5), Candle(120_000, 10.0, 12.5, 8.5, 11.0, 1.0, 1.0, .5))
        c = Paper.onCandles(c, "C", ks, 60_000)
        assertEquals("SL", c.history.single().reason)
        assertEquals(180_000L, c.history.single().closedAt)
    }

    @Test
    fun statsAndSizing() {
        var a = PaperAccount()
        val o1 = ok(Paper.open(a, "A", 1, 1000.0, 100.0, null, null, 1, "m")); a = Paper.close(o1.account, o1.position.id, 110.0, 2, "Manual")
        val o2 = ok(Paper.open(a, "A", 1, 1000.0, 100.0, null, null, 3, "m")); a = Paper.close(o2.account, o2.position.id, 95.0, 4, "Manual")
        val o3 = ok(Paper.open(a, "B", -1, 1000.0, 50.0, null, null, 5, "m")); a = o3.account
        val s = Paper.stats(a, mapOf("B" to 45.0))
        assertEquals(2, s.closed); assertEquals(1, s.wins); assertEquals(1, s.losses)
        assertEquals(50.0, s.winRate!!, 0.0)
        assertEquals(100.0, s.openPnl, 1e-9)
        val win = a.history.first { it.pos.id == o1.position.id }.pnl
        val loss = a.history.first { it.pos.id == o2.position.id }.pnl
        assertEquals(win / -loss, s.profitFactor!!, 1e-9)
        assertEquals(a.cash + 1000 + 100, s.equity, 1e-9)
        assertNull(Paper.stats(PaperAccount(), emptyMap()).winRate)
        // risking 1% of 10k with a 5% stop -> $2,000 position, capped by cash
        assertEquals(2000.0, Paper.sizeForRisk(10_000.0, 10_000.0, 1.0, 100.0, 95.0), 1e-9)
        assertEquals(500.0 / (1 + Paper.FEE), Paper.sizeForRisk(10_000.0, 500.0, 1.0, 100.0, 95.0), 1e-9)
        assertEquals(0.0, Paper.sizeForRisk(10_000.0, 500.0, 1.0, 100.0, 100.0), 0.0)
    }

    @Test
    fun jsonRoundTripAndBook() {
        var a = ok(Paper.open(PaperAccount(start = 1000.0, cash = 1000.0), "A", 1, 100.0, 10.0, 9.0, null, 1, "signal")).account
        a = ok(Paper.open(a, "B", -1, 100.0, 10.0, null, 8.0, 1, "manual")).account
        a = Paper.close(a, 1, 11.0, 5, "Manual")
        assertEquals(a, Paper.fromJson(Paper.toJson(a)))
        assertEquals(PaperAccount(), Paper.fromJson("garbage"))
        assertEquals(PaperAccount(), Paper.fromJson(null))

        val kv = MemoryKeyValue()
        val book = PaperBook(kv) { 1000L }
        assertTrue(book.open("A", 1, 100.0, 10.0, 9.0, 11.0, "manual") is Paper.Result.Ok)
        assertTrue(book.hasOpen("A"))
        val closed = book.onPrices(mapOf("A" to 11.5))
        assertEquals("TP", closed.single().reason)
        assertEquals(book.account.value, PaperBook(kv).account.value) // persisted
        book.reset(1000.0)
        assertEquals(PaperAccount(start = 1000.0, cash = 1000.0), book.account.value)
        assertTrue(book.onPrices(mapOf("A" to 1.0)).isEmpty())
    }
}

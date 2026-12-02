package com.smhsignalpro.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class EdgeTest {
    private fun candles(n: Int, seed: Long): List<Candle> {
        val rnd = Random(seed)
        var p = 100.0
        var drift = 0.0
        return List(n) { i ->
            if (i % 150 == 0) drift = (rnd.nextDouble() - .5) * .004
            val o = p
            p *= Math.exp(drift + .006 * rnd.nextGaussian())
            val h = maxOf(o, p) * (1 + .002 * rnd.nextDouble())
            val l = minOf(o, p) * (1 - .002 * rnd.nextDouble())
            val v = 100 + 50 * rnd.nextDouble()
            Candle(i * 900_000L, o, h, l, p, v, v * p, v * (.3 + .4 * rnd.nextDouble()))
        }
    }

    private fun edge(n: Int = 40, wilson: Double = 60.0, hurst: Double = .55, bull: Double = .2, bear: Double = .2, meta: Double? = .6, useful: Boolean = true, dir: Int = 1, dsr: Double = .7) =
        Edge(dir, n, 25, 62.0, wilson, 42.86, .3, dsr, hurst, bull, bear, 1 - bull - bear, .01, .01, meta, useful, 55.0, 62.0, 10, 8.0)

    @Test
    fun gatesInOrder() {
        assertNull(Gates.failure(edge(), FlowEdge(.1, .3)))
        assertTrue(Gates.failure(edge(n = 20), null)!!.startsWith("backtest too small"))
        assertTrue(Gates.failure(edge(wilson = 40.0), null)!!.startsWith("win rate not proven"))
        assertTrue(Gates.failure(edge(dsr = .1), null)!!.startsWith("deflated Sharpe"))
        val all = Gate.entries.toSet()
        // HMM, Hurst and meta-model are information only by default (they did not help out of sample)
        assertNull(Gates.failure(edge(bear = .7), null))
        assertNull(Gates.failure(edge(hurst = .38), null))
        assertNull(Gates.failure(edge(meta = .3), null))
        assertTrue(Gates.failure(edge(bear = .7), null, all)!!.startsWith("HMM regime is bearish"))
        assertNull(Gates.failure(edge(bull = .7), null, all))
        assertTrue(Gates.failure(edge(dir = -1, bull = .7), null, all)!!.startsWith("HMM regime is bullish"))
        assertTrue(Gates.failure(edge(hurst = .38), null, all)!!.startsWith("Hurst"))
        assertTrue(Gates.failure(edge(meta = .3), null, all)!!.startsWith("meta-model rejects"))
        assertNull(Gates.failure(edge(meta = .3, useful = false), null, all))
        assertTrue(Gates.failure(edge(), FlowEdge(-.5, null))!!.startsWith("order flow is selling"))
        assertNull(Gates.failure(edge(dir = -1), FlowEdge(-.5, null)))
        assertNull(Gates.failure(edge(n = 5), null, emptySet()))
    }

    @Test
    fun refineOnlyTouchesSignals() {
        val d = Decision("UP", "", .5, 70.0, 70, 6, 8, null, false)
        assertEquals(d, Gates.refine(d, edge(), null))
        val blocked = Gates.refine(d, edge(n = 3), null)
        assertNull(blocked.dir)
        assertTrue(blocked.why.contains("need 25"))
        val none = d.copy(dir = null, why = "x")
        assertEquals(none, Gates.refine(none, edge(n = 3), null))
        assertEquals(d, Gates.refine(d, null, null))
    }

    @Test
    fun metaLabelFindsRealSignalAndIgnoresNoise() {
        val rnd = Random(11)
        val trades = ArrayList<Trade>(); val feats = ArrayList<DoubleArray>()
        repeat(120) { k ->
            val f = DoubleArray(8) { rnd.nextGaussian() }
            val win = f[1] + .4 * rnd.nextGaussian() > 0
            trades.add(Trade(win, if (win) 1.33 else -1.0, if (win) "TP" else "SL", 1, .4, k.toLong(), k)); feats.add(f)
        }
        val good = EdgeModel.metaLabel(trades, feats)!!
        println("meta OOS base ${good.oosBaseWr} -> taken ${good.oosTakenWr} (${good.oosTakenN})")
        assertTrue(good.useful)
        assertTrue(good.oosTakenWr > good.oosBaseWr + 15)
        assertEquals(100, good.oosN)
        assertNull(EdgeModel.metaLabel(trades.take(10), feats.take(10)))
    }

    @Test
    fun baseAndEdgeOnSyntheticMarket() {
        val k = candles(2000, 21)
        val bt = Backtest.run(k, 16, Plan.BALANCED)
        assertTrue(bt.trades.all { it.i in 210 until k.size })
        val b = EdgeModel.base(bt, 16)
        assertNotNull(b); b!!
        assertEquals(8, b.featUp.size)
        assertEquals(1.0, b.hmmBear + b.hmmSide + b.hmmBull, 1e-9)
        assertTrue(b.hurst in 0.0..1.0)
        assertTrue(b.garchSigma > 0 && b.sampleSigma > 0)
        val e = EdgeModel.edge(b, bt, 1, Plan.BALANCED, 80)
        val cal = bt.calib(1, Math.abs(bt.nowTech))
        assertEquals(cal.n, e.n)
        assertEquals(cal.w, e.wins)
        assertEquals(cal.wr, e.wr, 1e-9)
        assertEquals(1.5 / 3.5 * 100, e.breakEven, 1e-12)
        assertTrue(e.kellyPct in 0.0..10.0)
        assertFalse(e.dsr.isNaN())
        assertNull(EdgeModel.base(Backtest.run(k.take(250), 16, Plan.BALANCED), 16))
    }

    @Test
    fun signalModes() {
        val e = edge(dsr = .1)
        assertTrue(Gates.failure(e, null, SignalMode.STRICT.gates)!!.startsWith("deflated Sharpe"))
        assertNull(Gates.failure(e, null, SignalMode.STANDARD.gates))
        assertTrue(Gates.failure(edge(n = 10), null, SignalMode.STANDARD.gates)!!.startsWith("backtest too small"))
        assertNull(Gates.failure(edge(n = 10, wilson = 1.0), null, SignalMode.CLASSIC.gates))
        assertEquals(SignalMode.STRICT, SignalMode.of("nope"))
        assertEquals(SignalMode.CLASSIC, SignalMode.of("classic"))
    }
}

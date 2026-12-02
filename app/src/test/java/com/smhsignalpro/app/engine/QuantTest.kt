package com.smhsignalpro.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.ln
import kotlin.math.sqrt

/** v1.1 quant formulas checked against known values (Python scipy/statistics/arch). */
class QuantTest {
    @Test
    fun wilson() {
        assertEquals(50.20007846184025, Stats.wilsonLower(60, 100, 1.96), 1e-9)
        assertEquals(65.35785196555254, Stats.wilsonLower(30, 40), 1e-9)
        assertEquals(40.19425097460957, Stats.wilsonLower(7, 12), 1e-9)
        assertEquals(0.0, Stats.wilsonLower(0, 0), 0.0)
        assertEquals(0.0, Stats.wilsonLower(0, 5), 1e-12)
    }

    @Test
    fun normal() {
        assertEquals(0.9750021048517795, Stats.normCdf(1.96), 2e-7)
        assertEquals(0.5, Stats.normCdf(0.0), 2e-7)
        assertEquals(1.9599639845400536, Stats.normInv(0.975), 1e-8)
        assertEquals(-2.3263478740408408, Stats.normInv(0.01), 1e-8)
        assertEquals(3.090232306167813, Stats.normInv(0.999), 1e-8)
    }

    @Test
    fun momentsAndSharpe() {
        val r = listOf(1.3333, -1.0, 1.3333, 1.3333, -1.0, 0.4, -0.2, 1.3333, -1.0, 1.3333)
        val m = Stats.moments(r)
        assertEquals(0.38665, m.mean, 1e-12)
        assertEquals(1.0849199778478287, m.std, 1e-12)
        assertEquals(-0.36309816562659525, m.skew, 1e-12)
        assertEquals(1.356718816676872, m.kurt, 1e-12)
        assertEquals(0.35638573156980957, Stats.sharpe(r), 1e-12)
        assertEquals(0.38754836512290586, Stats.expectedMaxSharpe(80, 1.0 / 40), 1e-8)
        assertEquals(0.8977439958537649, Stats.psr(0.3, 0.1, 50, -0.5, 4.0), 5e-7)
        assertEquals(0.11977746860458272, Stats.deflatedSharpe(r, 80, 1.0 / r.size), 5e-7)
    }

    @Test
    fun lnGamma() {
        assertEquals(3.178053830347945, Stats.lnGamma(5.0), 1e-12)
        assertEquals(0.5723649429247004, Stats.lnGamma(0.5), 1e-12)
        assertEquals(361.4355404677776, Stats.lnGamma(100.5), 1e-9)
    }

    @Test
    fun garchMatchesPythonArch() {
        val cases = J.parse(javaClass.getResource("/garch_ref.json")!!.readText()).arr()
        for ((i, c) in cases.withIndex()) {
            val r = c["r"].arr().map { it.dbl() }
            val ref = c["arch"].arr().map { it.dbl() }
            val f = Garch.fit(r)
            println("GARCH case $i: kotlin a=${f.alpha} b=${f.beta}  arch a=${ref[1]} b=${ref[2]}")
            assertEquals("alpha case $i", ref[1], f.alpha, 0.02)
            assertEquals("beta case $i", ref[2], f.beta, 0.025)
            assertTrue(f.persistence < 1)
            assertTrue(f.sigmaAvg(16) > 0)
        }
    }

    @Test
    fun garchForecastRevertsToLongRun() {
        val f = Garch.Fit(1e-6, 0.1, 0.85, 4e-5, 2e-5, 0.0)
        val s1 = f.sigmaAvg(1)
        assertEquals(sqrt(4e-5), s1, 1e-15)
        assertTrue(f.sigmaAvg(500) < s1 && f.sigmaAvg(500) > sqrt(2e-5))
    }

    private fun ar1(phi: Double, n: Int, seed: Long): List<Double> {
        val rnd = Random(seed)
        var x = 0.0
        return List(n) { x = phi * x + rnd.nextGaussian(); x }
    }

    @Test
    fun hurst() {
        val h0 = (1..5L).map { Hurst.exponent(ar1(0.0, 1024, it)) }.average()
        val hUp = (1..5L).map { Hurst.exponent(ar1(0.5, 1024, it)) }.average()
        val hDn = (1..5L).map { Hurst.exponent(ar1(-0.5, 1024, it)) }.average()
        println("Hurst white=$h0 trending=$hUp reverting=$hDn")
        assertEquals(0.5, h0, 0.06)
        assertTrue(hUp > 0.53)
        assertTrue(hDn < 0.45)
        assertEquals(0.5, Hurst.exponent(listOf(1.0, 2.0)), 0.0)
    }

    @Test
    fun hmmRecoversStates() {
        val rnd = Random(3)
        val mu = doubleArrayOf(-1.0, 0.0, 1.0)
        var st = 1
        val states = ArrayList<Int>(); val x = ArrayList<Double>()
        repeat(3000) {
            if (rnd.nextDouble() > 0.95) st = rnd.nextInt(3)
            states.add(st); x.add(mu[st] + 0.4 * rnd.nextGaussian())
        }
        val m = Hmm.fit(x, 3, 40)
        for (s in 0..2) assertEquals("mean $s", mu[s], m.means[s], 0.12)
        val p = m.filtered(x)
        var ok = 0
        for (t in x.indices) if (p[t].indices.maxByOrNull { p[t][it] } == states[t]) ok++
        val acc = ok.toDouble() / x.size
        println("HMM filtered accuracy $acc")
        assertTrue(acc > 0.85)
        for (row in p) assertEquals(1.0, row.sum(), 1e-9)
    }

    @Test
    fun logistic() {
        val rnd = Random(5)
        val xs = ArrayList<DoubleArray>(); val ys = ArrayList<Boolean>()
        repeat(400) {
            val a = rnd.nextGaussian(); val b = rnd.nextGaussian()
            xs.add(doubleArrayOf(a, b)); ys.add(2 * a - b + 0.5 * rnd.nextGaussian() > 0)
        }
        val m = Logistic.fit(xs, ys, lambda = 0.1)
        assertTrue(m.w[1] > 1 && m.w[2] < -0.5)
        var ok = 0
        for (i in xs.indices) if ((m.prob(xs[i]) >= .5) == ys[i]) ok++
        assertTrue(ok > 360)
        val x = Logistic.solve(arrayOf(doubleArrayOf(2.0, 1.0), doubleArrayOf(1.0, 3.0)), doubleArrayOf(3.0, 5.0))!!
        assertEquals(0.8, x[0], 1e-12); assertEquals(1.4, x[1], 1e-12)
    }

    @Test
    fun kellyAndNelderMead() {
        assertEquals(15.0, Kelly.fraction(0.6, 4.0 / 3.0), 1e-9)
        assertEquals(0.0, Kelly.fraction(0.3, 1.0), 0.0)
        val p = NelderMead.minimize({ v -> (1 - v[0]) * (1 - v[0]) + 100 * (v[1] - v[0] * v[0]) * (v[1] - v[0] * v[0]) }, doubleArrayOf(-1.2, 1.0), doubleArrayOf(0.5, 0.5), 2000)
        assertEquals(1.0, p[0], 1e-3); assertEquals(1.0, p[1], 2e-3)
        assertEquals(ln(24.0), Stats.lnGamma(5.0), 1e-12)
    }
}

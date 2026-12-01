package com.smhsignalpro.app.engine

/** Uniform random source in [0, 1), like Math.random. */
fun interface Rng {
    fun next(): Double
}

/** Default production RNG. */
class SystemRng(seed: Long = System.nanoTime()) : Rng {
    private val r = java.util.SplittableRandom(seed)
    override fun next(): Double = r.nextDouble()
}

/** mulberry32: tiny seeded PRNG used by the mirror tests on both the JS and Kotlin side. */
class Mulberry32(seed: Int) : Rng {
    private var a = seed
    override fun next(): Double {
        a += 0x6D2B79F5
        var t = a
        t = (t xor (t ushr 15)) * (1 or t)
        t = t xor (t + ((t xor (t ushr 7)) * (61 or t)))
        val r = (t xor (t ushr 14)).toLong() and 0xFFFFFFFFL
        return r.toDouble() / 4294967296.0
    }
}

/** Monte Carlo price paths with fat tails (port of JS `gauss`, `tdist`, `mc`). */
object Simulation {

    fun gauss(rng: Rng): Double {
        var u = 0.0
        while (u == 0.0) u = rng.next()
        return Js.sqrt(-2 * Js.ln(u)) * Js.cos(2 * Math.PI * rng.next())
    }

    fun tdist(rng: Rng): Double {
        val z = gauss(rng)
        var c = 0.0
        for (i in 0 until 4) { val q = gauss(rng); c += q * q }
        return z / Js.sqrt(c / 4)
    }

    private val SQRT2 = Js.sqrt(2.0)

    fun paths(last: Double, vol: Double, score: Double, horizon: Int, runs: Int, reg: Regime, rng: Rng): List<DoubleArray> {
        val drift = score * vol * .35
        val v = vol * (1 + .3 * Math.abs(score)) * (if (reg == Regime.HIGH_VOL) 1.25 else 1.0)
        val out = ArrayList<DoubleArray>(runs)
        for (r in 0 until runs) {
            var cum = 0.0
            val a = DoubleArray(horizon + 1)
            a[0] = last
            for (h in 0 until horizon) { cum += drift + tdist(rng) * v / SQRT2; a[h + 1] = last * Js.exp(cum) }
            out.add(a)
        }
        return out
    }

    /** Share of runs (0-100) that finish above the start price. */
    fun upPercent(ind: Ind, score: Double, horizon: Int, reg: Regime, rng: Rng, runs: Int = 600): Double {
        var up = 0
        for (a in paths(ind.last, ind.vol, score, horizon, runs, reg, rng)) if (a[horizon] > a[0]) up++
        return up.toDouble() / runs * 100
    }
}

data class Risk(
    val annVol: Double,
    val var95: Double,
    val cvar: Double,
    val sharpe: Double,
    val beta: Double?,
    val corr: Double?,
    val grade: String,
    val mdd: Double,
    val sims: List<Double>,
)

data class TradePlan(val dir: String, val entry: Double, val stop: Double, val t1: Double, val t2: Double, val rr: Double)

object RiskModel {

    fun risk(ind: Ind, candles: List<Candle>, score: Double, reg: Regime, horizon: Int, ppy: Double, btc: List<Candle>?, rng: Rng): Risk {
        val annVol = ind.vol * Js.sqrt(ppy) * 100
        val sims = Simulation.paths(ind.last, ind.vol, score, horizon, 2000, reg, rng).map { it[horizon] / it[0] - 1 }.sorted()
        val var95 = -Js.q(sims, .05) * 100
        val tail = sims.subList(0, maxOf(1, (sims.size * .05).toInt()))
        val cvar = -Js.avg(tail) * 100
        val sharpe = ind.mean / ind.vol * Js.sqrt(ppy)
        var beta: Double? = null
        var corr: Double? = null
        if (btc != null) {
            val bm = HashMap<Long, Double>()
            for (i in 1 until btc.size) bm[btc[i].t] = Js.ln(btc[i].c / btc[i - 1].c)
            val xs = ArrayList<Double>()
            val ys = ArrayList<Double>()
            for (i in 1 until candles.size) {
                val bx = bm[candles[i].t] ?: continue
                ys.add(Js.ln(candles[i].c / candles[i - 1].c))
                xs.add(bx)
            }
            val x = Js.slice(xs, -200)
            val y = Js.slice(ys, -200)
            if (x.size > 20) {
                val mx = Js.avg(x)
                val my = Js.avg(y)
                var cv = 0.0; var vx = 0.0; var vy = 0.0
                for (i in x.indices) { cv += (x[i] - mx) * (y[i] - my); vx += (x[i] - mx) * (x[i] - mx); vy += (y[i] - my) * (y[i] - my) }
                beta = cv / vx
                corr = cv / Js.sqrt(vx * vy)
            }
        }
        val grade = when {
            annVol < 50 -> "A (low)"
            annVol < 80 -> "B (moderate)"
            annVol < 120 -> "C (high)"
            else -> "D (very high)"
        }
        return Risk(annVol, var95, cvar, sharpe, beta, corr, grade, ind.mdd * 100, sims)
    }

    fun plan(ind: Ind, lastClose: Double, dir: String?, score: Double, plan: Plan, risk: Risk): TradePlan {
        val d = dir ?: if (score >= 0) "UP" else "DOWN"
        val s = if (d == "UP") 1 else -1
        val stop = lastClose - s * plan.sl * ind.atr
        val t1 = lastClose + s * plan.tp * ind.atr
        val t2 = lastClose * (1 + (if (d == "UP") Js.q(risk.sims, .8) else Js.q(risk.sims, .2)))
        return TradePlan(d, lastClose, stop, t1, t2, plan.tp / plan.sl)
    }
}

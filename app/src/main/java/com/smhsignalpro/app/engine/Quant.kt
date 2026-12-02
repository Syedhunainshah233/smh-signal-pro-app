package com.smhsignalpro.app.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Version 1.1 quant toolkit (from the research report): Wilson bound, Probabilistic /
 * Deflated Sharpe, GARCH(1,1), Hurst exponent, Gaussian HMM, logistic meta-labeling
 * and Kelly sizing. Everything here is pure and unit-tested against known answers.
 */
object Stats {
    const val EULER_GAMMA = 0.5772156649015329

    /** Lower Wilson score bound for a win rate, in percent. z = 1.2816 is a one-sided 90% bound. */
    fun wilsonLower(wins: Int, n: Int, z: Double = 1.2816): Double {
        if (n <= 0) return 0.0
        val p = wins.toDouble() / n
        val z2 = z * z
        val centre = p + z2 / (2.0 * n)
        val margin = z * sqrt(p * (1 - p) / n + z2 / (4.0 * n * n))
        return max(0.0, (centre - margin) / (1 + z2 / n)) * 100
    }

    /** Standard normal CDF (W. J. Cody style erfc via Abramowitz–Stegun 7.1.26 is not precise enough; use series/continued fraction). */
    fun normCdf(x: Double): Double = 0.5 * erfc(-x / sqrt(2.0))

    /** Complementary error function, |relative error| < 1.2e-7 (Numerical Recipes erfcc). */
    fun erfc(x: Double): Double {
        val z = abs(x)
        val t = 1.0 / (1.0 + 0.5 * z)
        val r = t * exp(
            -z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418 + t * (-0.18628806 + t * (0.27886807 +
                t * (-1.13520398 + t * (1.48851587 + t * (-0.82215223 + t * 0.17087277)))))))),
        )
        return if (x >= 0) r else 2 - r
    }

    /** Inverse standard normal CDF (Acklam's algorithm, relative error < 1.2e-9). */
    fun normInv(p: Double): Double {
        require(p > 0 && p < 1) { "p must be in (0,1)" }
        val a = doubleArrayOf(-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02, 1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00)
        val b = doubleArrayOf(-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02, 6.680131188771972e+01, -1.328068155288572e+01)
        val c = doubleArrayOf(-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00, -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00)
        val d = doubleArrayOf(7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00, 3.754408661907416e+00)
        val lo = 0.02425
        return when {
            p < lo -> {
                val q = sqrt(-2 * ln(p))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
            }
            p > 1 - lo -> {
                val q = sqrt(-2 * ln(1 - p))
                -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
            }
            else -> {
                val q = p - 0.5
                val r = q * q
                (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1)
            }
        }
    }

    class Moments(val n: Int, val mean: Double, val std: Double, val skew: Double, val kurt: Double)

    /** Sample mean, standard deviation (n-1), skewness and (non-excess) kurtosis. */
    fun moments(x: List<Double>): Moments {
        val n = x.size
        if (n < 2) return Moments(n, x.firstOrNull() ?: 0.0, 0.0, 0.0, 3.0)
        val m = x.sum() / n
        var m2 = 0.0; var m3 = 0.0; var m4 = 0.0
        for (v in x) { val e = v - m; m2 += e * e; m3 += e * e * e; m4 += e * e * e * e }
        m2 /= n; m3 /= n; m4 /= n
        val sd = sqrt(m2 * n / (n - 1))
        val skew = if (m2 > 0) m3 / Math.pow(m2, 1.5) else 0.0
        val kurt = if (m2 > 0) m4 / (m2 * m2) else 3.0
        return Moments(n, m, sd, skew, kurt)
    }

    /** Probabilistic Sharpe Ratio (Bailey & López de Prado): P(true SR > sr0) for per-trade SR. */
    fun psr(sr: Double, sr0: Double, n: Int, skew: Double, kurt: Double): Double {
        if (n < 3) return 0.0
        val den = 1 - skew * sr + (kurt - 1) / 4 * sr * sr
        if (den <= 0) return if (sr > sr0) 1.0 else 0.0
        return normCdf((sr - sr0) * sqrt(n - 1.0) / sqrt(den))
    }

    /** Expected maximum Sharpe among [trials] unskilled strategies whose SR estimates have variance [varSr]. */
    fun expectedMaxSharpe(trials: Int, varSr: Double): Double {
        if (trials < 2 || varSr <= 0) return 0.0
        val g = EULER_GAMMA
        return sqrt(varSr) * ((1 - g) * normInv(1 - 1.0 / trials) + g * normInv(1 - 1.0 / (trials * Math.E)))
    }

    /** Deflated Sharpe Ratio of trade results [r] after [trials] tries with SR variance [varSr]. */
    fun deflatedSharpe(r: List<Double>, trials: Int, varSr: Double): Double {
        val m = moments(r)
        if (m.n < 3 || m.std == 0.0) return 0.0
        val sr = m.mean / m.std
        return psr(sr, expectedMaxSharpe(trials, varSr), m.n, m.skew, m.kurt)
    }

    fun sharpe(r: List<Double>): Double {
        val m = moments(r)
        return if (m.std > 0) m.mean / m.std else 0.0
    }

    /** ln Γ(x) (Lanczos, g = 7). */
    fun lnGamma(x: Double): Double {
        val g = doubleArrayOf(0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7)
        if (x < 0.5) return ln(Math.PI / abs(Math.sin(Math.PI * x))) - lnGamma(1 - x)
        val xx = x - 1
        var a = g[0]
        val t = xx + 7.5
        for (i in 1 until 9) a += g[i] / (xx + i)
        return 0.5 * ln(2 * Math.PI) + (xx + 0.5) * ln(t) - t + ln(a)
    }
}

/** GARCH(1,1) with variance targeting, fitted by maximum likelihood (grid + Nelder–Mead). */
object Garch {
    class Fit(val omega: Double, val alpha: Double, val beta: Double, val nextVar: Double, val longRunVar: Double, val logLik: Double) {
        val persistence: Double get() = alpha + beta

        /** Average per-step volatility over the next [h] steps. */
        fun sigmaAvg(h: Int): Double {
            var s = 0.0
            var v = nextVar
            for (k in 0 until h) {
                s += v
                v = longRunVar + persistence * (v - longRunVar)
            }
            return sqrt(s / h)
        }
    }

    private fun logLik(r: DoubleArray, varT: Double, p: Double, share: Double): Pair<Double, Double> {
        val alpha = p * share
        val beta = p - alpha
        val omega = varT * (1 - p)
        var v = varT
        var ll = 0.0
        for (x in r) {
            ll += -0.5 * (ln(v) + x * x / v)
            v = omega + alpha * x * x + beta * v
        }
        return ll to v
    }

    fun fit(returns: List<Double>): Fit {
        val mean = returns.average()
        val r = DoubleArray(returns.size) { returns[it] - mean }
        var varT = 0.0
        for (x in r) varT += x * x
        varT = max(varT / max(1, r.size), 1e-12)
        fun obj(p: Double, s: Double): Double =
            if (p <= 0.01 || p >= 0.9995 || s <= 0.001 || s >= 0.999) Double.POSITIVE_INFINITY else -logLik(r, varT, p, s).first
        var best = doubleArrayOf(0.9, 0.1)
        var bestV = Double.POSITIVE_INFINITY
        for (p in doubleArrayOf(0.5, 0.8, 0.9, 0.95, 0.98, 0.995)) for (s in doubleArrayOf(0.03, 0.08, 0.15, 0.3, 0.5)) {
            val v = obj(p, s)
            if (v < bestV) { bestV = v; best = doubleArrayOf(p, s) }
        }
        val opt = NelderMead.minimize({ x -> obj(x[0], x[1]) }, best, doubleArrayOf(0.02, 0.03), 300)
        val (ll, next) = logLik(r, varT, opt[0], opt[1])
        val alpha = opt[0] * opt[1]
        return Fit(varT * (1 - opt[0]), alpha, opt[0] - alpha, next, varT, ll)
    }
}

/** Small Nelder–Mead simplex minimiser. */
object NelderMead {
    fun minimize(f: (DoubleArray) -> Double, start: DoubleArray, step: DoubleArray, maxIter: Int): DoubleArray {
        val n = start.size
        val pts = Array(n + 1) { i -> start.copyOf().also { if (i > 0) it[i - 1] += step[i - 1] } }
        val vals = DoubleArray(n + 1) { f(pts[it]) }
        repeat(maxIter) {
            val order = (0..n).sortedBy { vals[it] }
            val sp = order.map { pts[it] }
            val sv = order.map { vals[it] }
            for (i in 0..n) { pts[i] = sp[i]; vals[i] = sv[i] }
            if (abs(vals[n] - vals[0]) < 1e-10 * (1 + abs(vals[0]))) return pts[0]
            val c = DoubleArray(n)
            for (i in 0 until n) for (j in 0 until n) c[j] += pts[i][j] / n
            fun along(t: Double) = DoubleArray(n) { j -> c[j] + t * (pts[n][j] - c[j]) }
            val xr = along(-1.0); val fr = f(xr)
            when {
                fr < vals[0] -> {
                    val xe = along(-2.0); val fe = f(xe)
                    if (fe < fr) { pts[n] = xe; vals[n] = fe } else { pts[n] = xr; vals[n] = fr }
                }
                fr < vals[n - 1] -> { pts[n] = xr; vals[n] = fr }
                else -> {
                    val xc = along(if (fr < vals[n]) -0.5 else 0.5); val fc = f(xc)
                    if (fc < min(fr, vals[n])) { pts[n] = xc; vals[n] = fc } else {
                        for (i in 1..n) { pts[i] = DoubleArray(n) { j -> pts[0][j] + 0.5 * (pts[i][j] - pts[0][j]) }; vals[i] = f(pts[i]) }
                    }
                }
            }
        }
        var bi = 0
        for (i in 1..n) if (vals[i] < vals[bi]) bi = i
        return pts[bi]
    }
}

/** Hurst exponent by rescaled range with the Anis–Lloyd–Peters small-sample correction. */
object Hurst {
    private fun expectedRs(n: Int): Double {
        var s = 0.0
        for (i in 1 until n) s += sqrt((n - i).toDouble() / i)
        val front = if (n <= 340) exp(Stats.lnGamma((n - 1) / 2.0) - Stats.lnGamma(n / 2.0)) / sqrt(Math.PI) else 1 / sqrt(n * Math.PI / 2)
        return (n - 0.5) / n * front * s
    }

    private fun rs(x: List<Double>): Double {
        val m = x.average()
        var cum = 0.0; var hi = Double.NEGATIVE_INFINITY; var lo = Double.POSITIVE_INFINITY; var ss = 0.0
        for (v in x) { cum += v - m; hi = max(hi, cum); lo = min(lo, cum); ss += (v - m) * (v - m) }
        val sd = sqrt(ss / x.size)
        return if (sd > 0) (hi - lo) / sd else Double.NaN
    }

    /** H ≈ 0.5 random walk, > 0.5 trending, < 0.5 mean reverting. Needs 64+ returns. */
    fun exponent(returns: List<Double>): Double {
        val n = returns.size
        if (n < 64) return 0.5
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
        var size = 8
        while (size <= n / 2) {
            val chunks = n / size
            var acc = 0.0; var cnt = 0
            for (c in 0 until chunks) {
                val v = rs(returns.subList(c * size, (c + 1) * size))
                if (!v.isNaN() && v > 0) { acc += v; cnt++ }
            }
            if (cnt > 0) { xs.add(ln(size.toDouble())); ys.add(ln(acc / cnt) - ln(expectedRs(size))) }
            size *= 2
        }
        if (xs.size < 2) return 0.5
        val mx = xs.average(); val my = ys.average()
        var num = 0.0; var den = 0.0
        for (i in xs.indices) { num += (xs[i] - mx) * (ys[i] - my); den += (xs[i] - mx) * (xs[i] - mx) }
        return 0.5 + if (den > 0) num / den else 0.0
    }
}

/**
 * Gaussian hidden Markov model with K states, fitted by Baum–Welch (scaled).
 * States are sorted by mean, so state 0 is the most bearish and K-1 the most bullish.
 */
class Hmm(val means: DoubleArray, val vars: DoubleArray, val trans: Array<DoubleArray>, val start: DoubleArray) {
    val k: Int get() = means.size

    private fun dens(s: Int, x: Double): Double {
        val v = vars[s]
        return max(exp(-(x - means[s]) * (x - means[s]) / (2 * v)) / sqrt(2 * Math.PI * v), 1e-300)
    }

    /** Filtered state probabilities P(state_t | x_1..x_t): no look-ahead. */
    fun filtered(x: List<Double>): Array<DoubleArray> {
        val out = Array(x.size) { DoubleArray(k) }
        var prev = start.copyOf()
        for (t in x.indices) {
            val a = DoubleArray(k)
            var sum = 0.0
            for (j in 0 until k) {
                var p = 0.0
                if (t == 0) p = prev[j] else for (i in 0 until k) p += prev[i] * trans[i][j]
                a[j] = p * dens(j, x[t]); sum += a[j]
            }
            for (j in 0 until k) a[j] = if (sum > 0) a[j] / sum else 1.0 / k
            out[t] = a; prev = a
        }
        return out
    }

    companion object {
        fun fit(x: List<Double>, k: Int = 3, iters: Int = 40): Hmm {
            val n = x.size
            require(n >= k * 10) { "not enough data" }
            val sorted = x.sorted()
            val means = DoubleArray(k) { s -> sorted.subList(s * n / k, (s + 1) * n / k).average() }
            val gv = Stats.moments(x).std.let { it * it }.coerceAtLeast(1e-12)
            val vars = DoubleArray(k) { gv / k + 1e-12 }
            val trans = Array(k) { i -> DoubleArray(k) { j -> if (i == j) 0.9 else 0.1 / (k - 1) } }
            val start = DoubleArray(k) { 1.0 / k }
            var model = Hmm(means, vars, trans, start)
            repeat(iters) { model = model.step(x, gv) }
            val order = (0 until k).sortedBy { model.means[it] }
            return Hmm(
                DoubleArray(k) { model.means[order[it]] }, DoubleArray(k) { model.vars[order[it]] },
                Array(k) { i -> DoubleArray(k) { j -> model.trans[order[i]][order[j]] } }, DoubleArray(k) { model.start[order[it]] },
            )
        }
    }

    private fun step(x: List<Double>, globalVar: Double): Hmm {
        val n = x.size
        val alpha = Array(n) { DoubleArray(k) }
        val scale = DoubleArray(n)
        val b = Array(n) { t -> DoubleArray(k) { dens(it, x[t]) } }
        for (t in 0 until n) {
            var s = 0.0
            for (j in 0 until k) {
                var p = 0.0
                if (t == 0) p = start[j] else for (i in 0 until k) p += alpha[t - 1][i] * trans[i][j]
                alpha[t][j] = p * b[t][j]; s += alpha[t][j]
            }
            scale[t] = if (s > 0) s else 1e-300
            for (j in 0 until k) alpha[t][j] /= scale[t]
        }
        val beta = Array(n) { DoubleArray(k) }
        for (j in 0 until k) beta[n - 1][j] = 1.0
        for (t in n - 2 downTo 0) for (i in 0 until k) {
            var s = 0.0
            for (j in 0 until k) s += trans[i][j] * b[t + 1][j] * beta[t + 1][j]
            beta[t][i] = s / scale[t + 1]
        }
        val gSum = DoubleArray(k); val gx = DoubleArray(k); val xiSum = Array(k) { DoubleArray(k) }; val gFrom = DoubleArray(k)
        val gamma0 = DoubleArray(k)
        val gT = Array(n) { DoubleArray(k) }
        for (t in 0 until n) {
            var s = 0.0
            for (i in 0 until k) { gT[t][i] = alpha[t][i] * beta[t][i]; s += gT[t][i] }
            for (i in 0 until k) {
                val g = if (s > 0) gT[t][i] / s else 1.0 / k
                gT[t][i] = g
                gSum[i] += g; gx[i] += g * x[t]
                if (t == 0) gamma0[i] = g
                if (t < n - 1) gFrom[i] += g
            }
            if (t < n - 1) {
                var z = 0.0
                val xi = Array(k) { DoubleArray(k) }
                for (i in 0 until k) for (j in 0 until k) { xi[i][j] = alpha[t][i] * trans[i][j] * b[t + 1][j] * beta[t + 1][j]; z += xi[i][j] }
                if (z > 0) for (i in 0 until k) for (j in 0 until k) xiSum[i][j] += xi[i][j] / z
            }
        }
        val nm = DoubleArray(k) { if (gSum[it] > 1e-9) gx[it] / gSum[it] else means[it] }
        val nv = DoubleArray(k) { i ->
            var s = 0.0
            for (t in 0 until n) s += gT[t][i] * (x[t] - nm[i]) * (x[t] - nm[i])
            max(if (gSum[i] > 1e-9) s / gSum[i] else vars[i], globalVar * 1e-3)
        }
        val nt = Array(k) { i -> DoubleArray(k) { j -> if (gFrom[i] > 1e-12) xiSum[i][j] / gFrom[i] else trans[i][j] } }
        for (row in nt) { val s = row.sum(); for (j in row.indices) row[j] = max(row[j] / s, 1e-6) }
        return Hmm(nm, nv, nt, DoubleArray(k) { max(gamma0[it], 1e-6) })
    }
}

/** L2-regularised logistic regression fitted by Newton's method (IRLS). */
class Logistic(val w: DoubleArray) {
    fun prob(x: DoubleArray): Double {
        var z = w[0]
        for (i in x.indices) z += w[i + 1] * x[i]
        return 1 / (1 + exp(-z.coerceIn(-30.0, 30.0)))
    }

    companion object {
        fun fit(xs: List<DoubleArray>, ys: List<Boolean>, lambda: Double = 1.0, iters: Int = 25): Logistic {
            val d = xs.first().size + 1
            val w = DoubleArray(d)
            repeat(iters) {
                val g = DoubleArray(d)
                val h = Array(d) { DoubleArray(d) }
                for (r in xs.indices) {
                    val row = DoubleArray(d) { if (it == 0) 1.0 else xs[r][it - 1] }
                    var z = 0.0
                    for (i in 0 until d) z += w[i] * row[i]
                    val p = 1 / (1 + exp(-z.coerceIn(-30.0, 30.0)))
                    val e = p - (if (ys[r]) 1.0 else 0.0)
                    val q = max(p * (1 - p), 1e-9)
                    for (i in 0 until d) { g[i] += e * row[i]; for (j in 0 until d) h[i][j] += q * row[i] * row[j] }
                }
                for (i in 1 until d) { g[i] += lambda * w[i]; h[i][i] += lambda }
                h[0][0] += 1e-6
                val step = solve(h, g) ?: return Logistic(w)
                var big = 0.0
                for (i in 0 until d) { w[i] -= step[i]; big = max(big, abs(step[i])) }
                if (big < 1e-8) return Logistic(w)
            }
            return Logistic(w)
        }

        /** Gaussian elimination with partial pivoting; null when singular. */
        fun solve(a0: Array<DoubleArray>, b0: DoubleArray): DoubleArray? {
            val n = b0.size
            val a = Array(n) { a0[it].copyOf() }
            val b = b0.copyOf()
            for (c in 0 until n) {
                var p = c
                for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
                if (abs(a[p][c]) < 1e-14) return null
                val tr = a[c]; a[c] = a[p]; a[p] = tr
                val tb = b[c]; b[c] = b[p]; b[p] = tb
                for (r in c + 1 until n) {
                    val f = a[r][c] / a[c][c]
                    for (k in c until n) a[r][k] -= f * a[c][k]
                    b[r] -= f * b[c]
                }
            }
            val x = DoubleArray(n)
            for (r in n - 1 downTo 0) {
                var s = b[r]
                for (k in r + 1 until n) s -= a[r][k] * x[k]
                x[r] = s / a[r][r]
            }
            return x
        }
    }
}

object Kelly {
    /** Kelly fraction in percent of capital for win probability [w] (0..1) and payoff ratio [r]; [frac] = 0.5 for half Kelly. */
    fun fraction(w: Double, r: Double, frac: Double = 0.5): Double = max(0.0, frac * (w - (1 - w) / r)) * 100
}

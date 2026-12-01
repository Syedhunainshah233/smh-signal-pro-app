package com.smhsignalpro.app.engine

/**
 * Small helpers that reproduce the exact JavaScript semantics the original
 * browser engine relied on, so the Kotlin port gives the same numbers.
 *
 * StrictMath is used on purpose: it is fdlibm, the same library V8 ports for
 * Math.log / Math.exp / Math.cos, so results match the JS engine bit-for-bit.
 */
internal object Js {
    /** JS `isFinite(x) ? x : 0` then clamp. */
    fun clip(x: Double, a: Double, b: Double): Double {
        val y = if (x.isFinite()) x else 0.0
        return minOf(b, maxOf(a, y))
    }

    /** JS truthiness fallback for numbers: `x || alt` (0 and NaN are falsy). */
    fun or(x: Double, alt: Double): Double = if (x == 0.0 || x.isNaN()) alt else x

    fun sign(x: Double): Double = when {
        x.isNaN() -> Double.NaN
        x > 0 -> 1.0
        x < 0 -> -1.0
        else -> x // keeps +0.0 / -0.0 like Math.sign
    }

    fun ln(x: Double): Double = StrictMath.log(x)
    fun exp(x: Double): Double = StrictMath.exp(x)
    fun sqrt(x: Double): Double = StrictMath.sqrt(x)
    fun cos(x: Double): Double = StrictMath.cos(x)

    /** JS Array.prototype.slice(start, end) with negative-index semantics. */
    fun <T> slice(list: List<T>, start: Int, end: Int = list.size): List<T> {
        val n = list.size
        val s = if (start < 0) maxOf(n + start, 0) else minOf(start, n)
        val e = if (end < 0) maxOf(n + end, 0) else minOf(end, n)
        return if (s >= e) emptyList() else list.subList(s, e)
    }

    /** `a.reduce((x,y)=>x+y,0) / (a.length||1)` */
    fun avg(a: List<Double>): Double {
        var s = 0.0
        for (x in a) s += x
        return s / (if (a.isEmpty()) 1 else a.size)
    }

    fun avg(a: DoubleArray): Double {
        var s = 0.0
        for (x in a) s += x
        return s / (if (a.isEmpty()) 1 else a.size)
    }

    /** Sample standard deviation exactly like the JS `std` helper. */
    fun std(a: List<Double>): Double {
        val m = avg(a)
        var s = 0.0
        for (x in a) { val d = x - m; s += d * d }
        return sqrt(s / maxOf(1, a.size - 1))
    }

    fun ema(a: List<Double>, n: Int): List<Double> {
        if (a.isEmpty()) return emptyList()
        val k = 2.0 / (n + 1)
        var e = a[0]
        val o = ArrayList<Double>(a.size)
        o.add(e)
        for (i in 1 until a.size) { e = a[i] * k + e * (1 - k); o.add(e) }
        return o
    }

    fun rma(a: List<Double>, n: Int): List<Double> {
        val o = ArrayList<Double>(a.size)
        var s = 0.0
        for (i in a.indices) {
            if (i < n) { s += a[i]; o.add(s / (i + 1)) } else o.add((o[i - 1] * (n - 1) + a[i]) / n)
        }
        return o
    }

    /** `sorted[min(len-1, max(0, round(p*(len-1))))]` with JS Math.round (half up). */
    fun q(sorted: List<Double>, p: Double): Double {
        val idx = StrictMath.floor(p * (sorted.size - 1) + 0.5).toInt()
        return sorted[minOf(sorted.size - 1, maxOf(0, idx))]
    }
}

package com.smhsignalpro.app.core

/**
 * Order Flow Imbalance (Cont, Kukanov & Stoikov) from best bid/ask snapshots, over a rolling window.
 * Result is in [-1, 1]: positive means buyers are lifting the book, negative means sellers.
 */
class OfiMeter(private val windowMs: Long = 120_000, private val minEvents: Int = 20) {
    private class E(val t: Long, val e: Double)
    private val events = ArrayDeque<E>()
    private var bp = Double.NaN; private var bq = 0.0; private var ap = Double.NaN; private var aq = 0.0

    @Synchronized
    fun onBook(t: Long, bidP: Double, bidQ: Double, askP: Double, askQ: Double) {
        if (!bp.isNaN()) {
            var e = 0.0
            if (bidP >= bp) e += bidQ
            if (bidP <= bp) e -= bq
            if (askP <= ap) e -= askQ
            if (askP >= ap) e += aq
            // Weight by price so coins with tiny prices and huge quantities compare fairly.
            if (e != 0.0) events.addLast(E(t, e * (bidP + askP) / 2))
        }
        bp = bidP; bq = bidQ; ap = askP; aq = askQ
        while (events.isNotEmpty() && events.first().t < t - windowMs) events.removeFirst()
    }

    @Synchronized
    fun value(now: Long): Double? {
        while (events.isNotEmpty() && events.first().t < now - windowMs) events.removeFirst()
        if (events.size < minEvents) return null
        var s = 0.0; var a = 0.0
        for (x in events) { s += x.e; a += Math.abs(x.e) }
        return if (a > 0) s / a else 0.0
    }
}

/**
 * VPIN (Easley, López de Prado & O'Hara): average buy/sell volume imbalance over the last
 * equal-volume buckets. High values (≈0.5+) mean one-sided, "informed" flow.
 */
class VpinMeter(private val buckets: Int = 30, private val minBuckets: Int = 10) {
    private val done = ArrayDeque<Double>()
    private var buy = 0.0; private var sell = 0.0

    @Synchronized
    fun onTrade(usd: Double, isBuy: Boolean, bucketUsd: Double) {
        var left = usd
        while (left > 0) {
            val room = bucketUsd - buy - sell
            val x = minOf(left, room)
            if (isBuy) buy += x else sell += x
            left -= x
            if (buy + sell >= bucketUsd - 1e-9) {
                done.addLast(Math.abs(buy - sell) / bucketUsd)
                if (done.size > buckets) done.removeFirst()
                buy = 0.0; sell = 0.0
            }
        }
    }

    @Synchronized
    fun value(): Double? = if (done.size < minBuckets) null else done.average()
}

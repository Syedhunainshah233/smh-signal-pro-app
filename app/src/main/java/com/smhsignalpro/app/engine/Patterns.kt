package com.smhsignalpro.app.engine

data class Pattern(val name: String, val dir: Int, val w: Double, val kind: String)

data class PatternResult(val score: Double, val list: List<Pattern>, val idx: Int)

/** Candle, chart and structure rules on the last closed candle (port of JS `patterns`). */
object Patterns {

    data class Pivots(val h: List<Int>, val l: List<Int>)

    fun pivots(k: List<Candle>, w: Int): Pivots {
        val hs = ArrayList<Int>()
        val ls = ArrayList<Int>()
        for (i in w until k.size - w) {
            var ih = true
            var il = true
            for (j in 1..w) {
                if (k[i].h <= k[i - j].h || k[i].h < k[i + j].h) ih = false
                if (k[i].l >= k[i - j].l || k[i].l > k[i + j].l) il = false
            }
            if (ih) hs.add(i)
            if (il) ls.add(i)
        }
        return Pivots(hs, ls)
    }

    fun detect(k: List<Candle>, ind: Ind): PatternResult {
        val n = k.size
        val i = n - 2
        val list = ArrayList<Pattern>()
        if (n < 90) return PatternResult(0.0, list, i)

        fun o(j: Int) = k[j].o
        fun h(j: Int) = k[j].h
        fun l(j: Int) = k[j].l
        fun c(j: Int) = k[j].c
        fun v(j: Int) = k[j].v
        fun body(j: Int) = Math.abs(c(j) - o(j))
        fun rng(j: Int) = Js.or(h(j) - l(j), 1e-12)
        fun bull(j: Int) = c(j) > o(j)
        fun bear(j: Int) = c(j) < o(j)
        fun add(name: String, dir: Int, w: Double, kind: String) = list.add(Pattern(name, dir, w, kind))

        val ctx = Js.sign(c(i - 1) - c(i - 6))
        val atr = Js.or(ind.atr, rng(i))
        var ab = 0.0
        for (j in i - 20 until i) ab += body(j)
        ab /= 20

        if (bull(i) && bear(i - 1) && c(i) >= o(i - 1) && o(i) <= c(i - 1) && body(i) > body(i - 1)) add("Bullish engulfing", 1, .5, "candle")
        if (bear(i) && bull(i - 1) && c(i) <= o(i - 1) && o(i) >= c(i - 1) && body(i) > body(i - 1)) add("Bearish engulfing", -1, .5, "candle")
        val lw = minOf(o(i), c(i)) - l(i)
        val uw = h(i) - maxOf(o(i), c(i))
        if (body(i) > 0 && lw >= 2 * body(i) && uw <= body(i) * .6 && ctx < 0) add("Hammer after a drop", 1, .4, "candle")
        if (body(i) > 0 && uw >= 2 * body(i) && lw <= body(i) * .6 && ctx > 0) add("Shooting star after a rise", -1, .4, "candle")
        if (body(i) <= rng(i) * .1) add("Doji (indecision)", 0, 0.0, "candle")
        if (bear(i - 2) && body(i - 2) > ab && body(i - 1) < body(i - 2) * .4 && bull(i) && c(i) > (o(i - 2) + c(i - 2)) / 2) add("Morning star", 1, .6, "candle")
        if (bull(i - 2) && body(i - 2) > ab && body(i - 1) < body(i - 2) * .4 && bear(i) && c(i) < (o(i - 2) + c(i - 2)) / 2) add("Evening star", -1, .6, "candle")
        if (listOf(i, i - 1, i - 2).all { bull(it) && body(it) > ab * .7 } && c(i) > c(i - 1) && c(i - 1) > c(i - 2)) add("Three white soldiers", 1, .5, "candle")
        if (listOf(i, i - 1, i - 2).all { bear(it) && body(it) > ab * .7 } && c(i) < c(i - 1) && c(i - 1) < c(i - 2)) add("Three black crows", -1, .5, "candle")

        var hh = Double.NEGATIVE_INFINITY
        var ll = Double.POSITIVE_INFINITY
        var va = 0.0
        for (j in i - 20 until i) { hh = maxOf(hh, h(j)); ll = minOf(ll, l(j)); va += v(j) }
        va /= 20
        if (c(i) > hh) {
            val strong = v(i) > 1.5 * va
            add(if (strong) "20-candle breakout on volume" else "20-candle breakout (weak volume)", 1, if (strong) .6 else .25, "chart")
        }
        if (c(i) < ll) {
            val strong = v(i) > 1.5 * va
            add(if (strong) "20-candle breakdown on volume" else "20-candle breakdown (weak volume)", -1, if (strong) .6 else .25, "chart")
        }
        var h50 = Double.NEGATIVE_INFINITY
        var l50 = Double.POSITIVE_INFINITY
        for (j in i - 50 until i) { h50 = maxOf(h50, h(j)); l50 = minOf(l50, l(j)) }
        if (c(i) - l50 < atr * .8 && bull(i)) add("Bounce at 50-candle support", 1, .3, "chart")
        if (h50 - c(i) < atr * .8 && bear(i)) add("Rejection at 50-candle resistance", -1, .3, "chart")

        val off = n - 80
        val p = pivots(k.subList(off, n - 1), 3)
        val hs = Js.slice(p.h, -2).map { it + off }
        val ls = Js.slice(p.l, -2).map { it + off }
        if (hs.size == 2 && ls.size == 2) {
            if (h(hs[1]) > h(hs[0]) && l(ls[1]) > l(ls[0])) add("Higher highs & higher lows", 1, .4, "structure")
            if (h(hs[1]) < h(hs[0]) && l(ls[1]) < l(ls[0])) add("Lower highs & lower lows", -1, .4, "structure")
        }
        if (hs.size == 2 && Math.abs(h(hs[1]) - h(hs[0])) < atr * .5) {
            var neck = Double.POSITIVE_INFINITY
            for (j in hs[0]..hs[1]) neck = minOf(neck, l(j))
            if (c(i) < neck) add("Double top confirmed", -1, .6, "chart")
        }
        if (ls.size == 2 && Math.abs(l(ls[1]) - l(ls[0])) < atr * .5) {
            var neck = Double.NEGATIVE_INFINITY
            for (j in ls[0]..ls[1]) neck = maxOf(neck, h(j))
            if (c(i) > neck) add("Double bottom confirmed", 1, .6, "chart")
        }
        var s = 0.0
        for (x in list) s += x.dir * x.w
        return PatternResult(Js.clip(s, -1.0, 1.0), list, i)
    }
}

package com.smhsignalpro.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Mirror tests: every number the Kotlin engine produces must equal the number
 * the original browser engine (tools/mirror/engine.js) produced for the same
 * input. Fixtures come from `node tools/mirror/gen.js`.
 */
class MirrorTest {

    private companion object {
        val root: J by lazy { J.parse(MirrorTest::class.java.getResource("/mirror.json")!!.readText()) }
        val sets: Map<String, List<Candle>> by lazy { root["sets"].obj().mapValues { (_, v) -> v.arr().map { candle(it) } } }
        fun candle(a: J) = Candle(a[0].lng(), a[1].dbl(), a[2].dbl(), a[3].dbl(), a[4].dbl(), a[5].dbl(), a[6].dbl(), a[7].dbl())
        fun regime(s: String) = when (s) { "Trend" -> Regime.TREND; "High-vol" -> Regime.HIGH_VOL; else -> Regime.RANGE }
    }

    private var compared = 0
    private var exact = 0
    private var bad = 0
    private val failures = ArrayList<String>()

    /**
     * Zero tolerance: both engines use fdlibm math and the same operation order,
     * so every double must be identical to the last bit (+0/-0 and NaN aside).
     */
    private fun near(label: String, expected: Double, actual: Double) {
        compared++
        val ok = (expected.isNaN() && actual.isNaN()) || expected == actual
        if (ok) exact++
        if (!ok) { bad++; if (failures.size < 40) failures.add("$label: expected $expected but was $actual") }
    }

    private fun same(label: String, expected: Any?, actual: Any?) {
        compared++
        if (expected == actual) exact++
        if (expected != actual) { bad++; if (failures.size < 40) failures.add("$label: expected $expected but was $actual") }
    }

    private fun finish(what: String) {
        if (bad > 0) fail("$what: $bad mismatches out of $compared values\n" + failures.joinToString("\n"))
        println("MIRROR OK  $what: $exact/$compared values identical to the browser engine")
    }

    private fun checkInd(e: J, label: String, ind: Ind) {
        val fields = mapOf(
            "n" to ind.n.toDouble(), "last" to ind.last, "vol" to ind.vol, "e20" to ind.e20, "e50" to ind.e50, "e200" to ind.e200,
            "hist" to ind.hist, "rsi" to ind.rsi, "roc" to ind.roc, "z" to ind.z, "bwPct" to ind.bwPct, "adx" to ind.adx, "atr" to ind.atr,
            "pdi" to ind.pdi, "ndi" to ind.ndi, "delta" to ind.delta, "cvdSlope" to ind.cvdSlope, "obvSlope" to ind.obvSlope, "vw" to ind.vw,
            "vwapDev" to ind.vwapDev, "vr" to ind.vr, "rv" to ind.rv, "mdd" to ind.mdd, "ret24" to ind.ret24, "mean" to ind.mean,
        )
        same("$label field names", e.keys.sorted(), fields.keys.sorted())
        for ((k, v) in fields) near("$label.$k", e[k].dbl(), v)
    }

    private fun summary(label: String, e: J, a: BtSummary) {
        same("$label.n", e["n"].int(), a.n); same("$label.w", e["w"].int(), a.w)
        near("$label.wr", e["wr"].dbl(), a.wr); near("$label.avgR", e["avgR"].dbl(), a.avgR); near("$label.pf", e["pf"].dbl(), a.pf)
        same("$label.tp", e["tp"].int(), a.tp); same("$label.sl", e["sl"].int(), a.sl); same("$label.exp", e["exp"].int(), a.exp)
        same("$label.bucket", e["bucket"].bool(), a.bucket)
    }

    @Test fun indicators() {
        for (o in root["indicators"].arr()) {
            val set = o["set"].str(); val m = o["m"].int()
            checkInd(o["ind"], "$set@$m", Indicators.compute(sets[set]!!.subList(0, m)))
        }
        finish("indicators")
    }

    @Test fun vwapAndCvd() {
        for (o in root["vwap"].arr()) {
            val got = Indicators.vwapArr(sets[o["set"].str()]!!, o["win"].int())
            val exp = o["v"].arr()
            same("vwap size", exp.size, got.size)
            exp.forEachIndexed { i, x -> near("vwap[$i]", x.dbl(), got[i]) }
        }
        for (o in root["cvd"].arr()) {
            val got = Indicators.cvdArr(sets[o["set"].str()]!!)
            o["v"].arr().forEachIndexed { i, x -> near("cvd[$i]", x.dbl(), got[i]) }
        }
        finish("vwap/cvd")
    }

    @Test fun patterns() {
        for (o in root["patterns"].arr()) {
            val set = o["set"].str(); val m = o["m"].int()
            val k = sets[set]!!.subList(0, m)
            val p = Patterns.detect(k, Indicators.compute(k))
            val label = "$set@$m"
            near("$label.score", o["score"].dbl(), p.score)
            same("$label.idx", o["idx"].int(), p.idx)
            val exp = o["list"].arr().map { Pattern(it["name"].str(), it["dir"].int(), it["w"].dbl(), it["kind"].str()) }
            same("$label.list", exp, p.list)
        }
        finish("patterns")
    }

    @Test fun weights() {
        for ((name, reg) in listOf("Trend" to Regime.TREND, "High-vol" to Regime.HIGH_VOL, "Range" to Regime.RANGE)) {
            val exp = root["weights"][name]
            val got = Model.weightsFor(reg)
            same("$name keys", exp.keys, got.keys.toList())
            for (k in exp.keys) near("$name.$k", exp[k].dbl(), got[k]!!)
        }
        finish("weights")
    }

    @Test fun factors() {
        for (o in root["factors"].arr()) {
            val set = o["set"].str(); val m = o["m"].int(); val sym = o["sym"].str()
            val inp = o["input"]
            val k = sets[set]!!.subList(0, m)
            val ind = Indicators.compute(k)
            val d = inp["deriv"]
            var wb = 0.0; var ws = 0.0
            for (w in inp["whales"].arr()) if (w[0].str() == "buy") wb += w[1].dbl() else ws += w[1].dbl()
            var lo = 0.0; var sh = 0.0
            for (l in inp["liq"].arr()) if (l[0].str() == "long") lo += l[1].dbl() else sh += l[1].dbl()
            val input = FactorInput(
                symbol = sym, candles = k, ind = ind, pattern = Patterns.detect(k, ind),
                funding = inp["funding"].dblOrNull(),
                deriv = if (d.isNull) null else Deriv(d["oiChg"].dblOrNull(), d["oiVal"].dblOrNull(), d["ls"].dblOrNull(), d["taker"].dblOrNull()),
                whale = Flow(wb, ws, inp["whales"].size), liq = LiqFlow(lo, sh, inp["liq"].size),
                bookScore = inp["book"].dblOrNull(),
                btcRet24 = if (sym == "BTCUSDT") null else inp["btc"].dblOrNull(),
                cpiScore = inp["cpi"].dbl(), fgScore = inp["fg"].dbl(),
            )
            val f = Model.factors(input)
            val label = "$set@$m/case${o["case"].int()}/$sym"
            val ef = o["f"]
            same("$label keys", ef.keys, f.f.keys.toList())
            for (key in ef.keys) near("$label.$key", ef[key].dbl(), f.f[key]!!)
            same("$label.hasFut", o["hasFut"].bool(), f.hasFutures)
            val reg = Model.regimeOf(ind)
            same("$label.reg", o["reg"].str(), reg.label)
            near("$label.score", o["score"].dbl(), Model.scoreOf(f.f, Model.weightsFor(reg)))
        }
        finish("factors")
    }

    @Test fun backtests() {
        for (o in root["backtests"].arr()) {
            val set = o["set"].str(); val h = o["H"].int(); val plan = Plan.of(o["plan"].str())
            val b = Backtest.run(sets[set]!!, h, plan)
            val label = "$set/H$h/${plan.key}"
            summary("$label.all", o["all"], b.all)
            summary("$label.L", o["L"], b.longs)
            summary("$label.S", o["S"], b.shorts)
            near("$label.nowTech", o["nowTech"].dbl(), b.nowTech)
            val span = o["span"]
            same("$label.spanStart", if (span[0].isNull) null else span[0].lng(), b.spanStart)
            same("$label.spanEnd", span[1].lng(), b.spanEnd)
            val trades = o["trades"].arr()
            same("$label.trades", trades.size, b.trades.size)
            trades.forEachIndexed { i, x ->
                val g = b.trades.getOrNull(i) ?: return@forEachIndexed
                same("$label.t$i.win", x["win"].bool(), g.win)
                near("$label.t$i.r", x["r"].dbl(), g.r)
                same("$label.t$i.how", x["how"].str(), g.how)
                same("$label.t$i.dir", x["dir"].int(), g.dir)
                near("$label.t$i.sc", x["sc"].dbl(), g.sc)
                same("$label.t$i.t", x["t"].lng(), g.t)
            }
            for (x in o["calib"].arr()) summary("$label.calib(${x["d"]},${x["s"]})", x["r"], b.calib(x["d"].int(), x["s"].dbl()))
        }
        finish("backtests")
    }

    @Test fun techScores() {
        for (o in root["techScores"].arr()) {
            val s = Backtest.series(sets[o["set"].str()]!!)
            o["v"].arr().forEachIndexed { i, x -> near("${o["set"]}.tech[$i]", x.dbl(), Backtest.techScore(s, i)) }
        }
        finish("techScores")
    }

    @Test fun monteCarlo() {
        for (o in root["mc"].arr()) {
            val rng = Mulberry32(o["seed"].int())
            o["gauss"].arr().forEachIndexed { i, x -> near("gauss[$i]", x.dbl(), Simulation.gauss(rng)) }
            o["tdist"].arr().forEachIndexed { i, x -> near("tdist[$i]", x.dbl(), Simulation.tdist(rng)) }
            val paths = Simulation.paths(o["last"].dbl(), o["vol"].dbl(), o["score"].dbl(), o["H"].int(), 40, regime(o["reg"].str()), rng)
            o["paths"].arr().forEachIndexed { r, p -> p.arr().forEachIndexed { h, x -> near("path[$r][$h]", x.dbl(), paths[r][h]) } }
        }
        finish("monte carlo")
    }

    @Test fun riskAndPlan() {
        for (o in root["risk"].arr()) {
            val set = o["set"].str()
            val k = sets[set]!!
            val ind = Indicators.compute(k)
            val reg = Model.regimeOf(ind)
            same("$set.reg", o["reg"].str(), reg.label)
            val btc = if (o["btc"].isNull) null else sets[o["btc"].str()]!!
            val r = RiskModel.risk(ind, k, o["score"].dbl(), reg, o["H"].int(), o["ppy"].dbl(), btc, Mulberry32(o["seed"].int()))
            val er = o["R"]
            val label = "$set/${o["iv"]}/${o["plan"]}"
            near("$label.annVol", er["annVol"].dbl(), r.annVol); near("$label.var95", er["var95"].dbl(), r.var95)
            near("$label.cvar", er["cvar"].dbl(), r.cvar); near("$label.sharpe", er["sharpe"].dbl(), r.sharpe)
            if (er["beta"].isNull) same("$label.beta", null, r.beta) else near("$label.beta", er["beta"].dbl(), r.beta ?: Double.NaN)
            if (er["corr"].isNull) same("$label.corr", null, r.corr) else near("$label.corr", er["corr"].dbl(), r.corr ?: Double.NaN)
            same("$label.grade", er["grade"].str(), r.grade)
            near("$label.mdd", er["mdd"].dbl(), r.mdd)
            o["sims"].arr().forEachIndexed { i, x -> near("$label.sims[$i]", x.dbl(), r.sims[i]) }
            val p = RiskModel.plan(ind, k.last().c, if (o["dir"].isNull) null else o["dir"].str(), o["score"].dbl(), Plan.of(o["plan"].str()), r)
            val ep = o["P"]
            same("$label.P.dir", ep["dir"].str(), p.dir)
            near("$label.P.entry", ep["entry"].dbl(), p.entry); near("$label.P.stop", ep["stop"].dbl(), p.stop)
            near("$label.P.t1", ep["t1"].dbl(), p.t1); near("$label.P.t2", ep["t2"].dbl(), p.t2); near("$label.P.rr", ep["rr"].dbl(), p.rr)
        }
        finish("risk/plan")
    }

    @Test fun decisions() {
        val bts = root["decisionBacktests"].obj().mapValues { (_, x) ->
            val s = sets[x["set"].str()]!!
            val k = if (x.has("m")) s.subList(0, x["m"].int()) else s
            Backtest.run(k, x["H"].int(), Plan.of(x["plan"].str()))
        }
        for (o in root["decisions"].arr()) {
            val f = o["f"].obj().mapValues { it.value.dbl() }
            val bt = o["bt"].str().let { if (it == "none") null else bts[it]!! }
            val upP = o["upP"].dbl()
            near("upP", o["up"].dbl() / o["R"].dbl() * 100, upP)
            val d = Rules.decide(f, o["score"].dbl(), upP, o["htf"].dblOrNull(), "1h", bt, o["minAcc"].dbl())
            val label = "score=${o["score"]} up=${o["up"]} htf=${o["htf"].v} bt=${o["bt"]} min=${o["minAcc"]}"
            same("$label.dir", if (o["dir"].isNull) null else o["dir"].str(), d.dir)
            same("$label.why", o["why"].str(), d.why)
            same("$label.conv", o["conv"].int(), d.conv)
            same("$label.agree", o["agree"].int(), d.agree)
            same("$label.nf", o["nf"].int(), d.nf)
            same("$label.near", o["near"].bool(), d.belowTarget)
            if (o["cal"].isNull) same("$label.cal", null, d.cal) else summary("$label.cal", o["cal"], d.cal ?: BtSummary(-1, -1, 0.0, 0.0, 0.0, 0, 0, 0))
        }
        finish("decisions")
    }

    @Test fun formatting() {
        for (o in root["fmt"].arr()) {
            val x = o["x"].dbl()
            same("fixed($x,0)", o["f0"].str(), Fmt.fixed(x, 0))
            same("fixed($x,2)", o["f2"].str(), Fmt.fixed(x, 2))
            same("fixed($x,3)", o["f3"].str(), Fmt.fixed(x, 3))
            if (!o["p4"].isNull) same("precision($x,4)", o["p4"].str(), Fmt.precision(x, 4))
            same("sgn($x)", o["sgn"].str(), Fmt.sgn(x))
            same("pct($x)", o["pct"].str(), Fmt.pct(x))
            same("pct($x,1)", o["pct1"].str(), Fmt.pct(x, 1))
            if (o.has("fmtP")) same("price($x)", o["fmtP"].str(), Fmt.price(x))
            if (o.has("money")) same("money(${x * 1e3})", o["money"].str(), Fmt.money(x * 1e3))
        }
        finish("formatting")
    }

    @Test fun smallFormulas() {
        for (o in root["book"].arr()) {
            val bids = o["bids"].arr().map { it[0].str().toDouble() to it[1].str().toDouble() }
            val asks = o["asks"].arr().map { it[0].str().toDouble() to it[1].str().toDouble() }
            val b = Model.book(bids, asks)
            near("book.b", o["b"].dbl(), b.bid); near("book.a", o["a"].dbl(), b.ask)
            near("book.spread", o["spread"].dbl(), b.spreadBps); near("book.score", o["score"].dbl(), b.score)
        }
        for (o in root["cpi"].arr()) near("cpi", o["score"].dbl(), Model.cpiScore(o["prev"].dblOrNull(), o["yoy"].dbl(), o["mom"].dblOrNull()))
        for (o in root["fg"].arr()) near("fg", o["score"].dbl(), Model.fgScore(o["v"].dbl()))
        for (o in root["htf"].arr()) near("htf", o["score"].dbl(), Indicators.htfScore(Indicators.compute(sets[o["set"].str()]!!.subList(0, 200))))
        finish("book/cpi/fg/htf")
    }

    @Test fun fixtureIsComplete() {
        assertEquals(15, root["sets"].size)
        assertTrue(root["patterns"].size > 5000)
        assertTrue(root["decisions"].size > 4000)
        val names = root["patterns"].arr().flatMap { p -> p["list"].arr().map { it["name"].str() } }.toSet()
        assertEquals("every pattern rule must be exercised", 19, names.size)
        val whys = root["decisions"].arr().map { d -> if (d["dir"].isNull) d["why"].str().replace(Regex("[0-9.%()/+−-]+"), "#").trim() else d["dir"].str() }.toSet()
        val required = setOf(
            "UP", "DOWN", "", "factors disagree #", "higher timeframe not checked yet", "#h trend disagrees #",
            "technical score points the other way", "backtest too small # trades#", "backtest # < # target", "no backtest data",
        )
        assertTrue("every decision branch must be exercised, missing ${required - whys}", whys.containsAll(required))
    }
}

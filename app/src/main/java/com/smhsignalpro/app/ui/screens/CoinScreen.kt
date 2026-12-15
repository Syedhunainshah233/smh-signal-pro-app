package com.smhsignalpro.app.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.smhsignalpro.app.core.Words
import com.smhsignalpro.app.ui.components.SmhOutlineButton
import com.smhsignalpro.app.ui.components.SmhField
import com.smhsignalpro.app.ui.components.SmhButton
import com.smhsignalpro.app.ui.components.FieldLabel
import com.smhsignalpro.app.ui.components.Dimens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.Modifier
import com.smhsignalpro.app.ui.components.SignalTimelineCard
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.ads.AdIds
import com.smhsignalpro.app.ads.BannerAd
import com.smhsignalpro.app.core.CoinView
import com.smhsignalpro.app.core.Timeframe
import com.smhsignalpro.app.data.Paper
import com.smhsignalpro.app.data.Settings
import com.smhsignalpro.app.engine.BtSummary
import com.smhsignalpro.app.engine.Edge
import com.smhsignalpro.app.engine.EdgeModel
import com.smhsignalpro.app.engine.FlowEdge
import com.smhsignalpro.app.engine.Gates
import com.smhsignalpro.app.engine.Factor
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.engine.Js
import com.smhsignalpro.app.engine.Risk
import com.smhsignalpro.app.engine.RiskModel
import com.smhsignalpro.app.engine.Simulation
import com.smhsignalpro.app.engine.SystemRng
import com.smhsignalpro.app.engine.TradePlan
import com.smhsignalpro.app.ui.components.CandleChart
import com.smhsignalpro.app.ui.components.KeyValues
import com.smhsignalpro.app.ui.components.Panel
import com.smhsignalpro.app.ui.components.PlanLines
import com.smhsignalpro.app.ui.components.ScoreBar
import com.smhsignalpro.app.ui.components.SectionTitle
import com.smhsignalpro.app.ui.components.SimDraw
import com.smhsignalpro.app.ui.theme.Smh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class SimResult(val paths: List<DoubleArray>, val upPct: Double, val median: Double, val p20: Double, val p80: Double, val start: Double)

@Composable
fun CoinScreen(g: AppGraph, symbol: String, onBack: () -> Unit, onOpenPro: (String) -> Unit = {}) {
    val signalHistory by g.scanner.history.collectAsStateWithLifecycle()
    val openSignal = signalHistory.firstOrNull { it.symbol == symbol && it.isOpen }
    val livePrices by g.scanner.livePrice.collectAsStateWithLifecycle()
    val livePx = livePrices[symbol]
    val activity = LocalActivity.current
    val st by g.scanner.state.collectAsStateWithLifecycle()
    val settings by g.scanner.settings.collectAsStateWithLifecycle()
    val live by g.scanner.live.collectAsStateWithLifecycle()
    val selected by g.scanner.selected.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    DisposableEffect(symbol) {
        g.scanner.select(symbol)
        onDispose { g.scanner.select(null) }
    }

    val view = st.coins.firstOrNull { it.symbol == symbol }
    val tf = Timeframe.of(settings.iv)
    val candles = if (selected == symbol && live.size >= 2) live else view?.candles ?: emptyList()

    var sim by remember(symbol, settings.iv) { mutableStateOf<SimResult?>(null) }
    val progress = remember(symbol, settings.iv) { Animatable(0f) }
    var running by remember(symbol, settings.iv) { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }

    val risk by produceState<Pair<Risk, TradePlan>?>(null, view?.score, view?.candles?.size, settings.plan, settings.iv) {
        val v = view ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val btc = if (v.symbol == "BTCUSDT") null else st.coins.firstOrNull { it.symbol == "BTCUSDT" }?.candles
            val r = RiskModel.risk(v.ind.copy(vol = v.simVol), v.candles, v.score, v.reg, tf.horizon, tf.periodsPerYear, btc, SystemRng())
            r to RiskModel.plan(v.ind, v.candles.last().c, v.decision.dir, v.score, settings.plan, r)
        }
    }

    fun startSim() {
        val v = view ?: return
        if (running) return
        running = true
        scope.launch {
            val res = withContext(Dispatchers.Default) {
                val last = (if (candles.isNotEmpty()) candles.last().c else v.ind.last)
                val rng = SystemRng()
                val paths = Simulation.paths(last, v.simVol, v.score, tf.horizon, 20, v.reg, rng)
                val big = Simulation.paths(last, v.simVol, v.score, tf.horizon, 1000, v.reg, rng).map { it[tf.horizon] }.sorted()
                SimResult(paths, big.count { it > last } / 10.0, Js.q(big, .5), Js.q(big, .2), Js.q(big, .8), last)
            }
            sim = res
            progress.snapTo(0f)
            g.logs.add(com.smhsignalpro.app.data.LogKind.INFO, "$symbol: running the market 20 times over the ${tf.label} (score ${Fmt.sgn(v.score)}, ${v.reg.label} regime)…")
            progress.animateTo(20f, tween(20 * 420, easing = LinearEasing))
            running = false
            val up = res.paths.count { it[tf.horizon] > it[0] }
            g.logs.add(com.smhsignalpro.app.data.LogKind.SIG, "$symbol: 20 runs done → $up up, ${20 - up} down · 1000-run check: ${Fmt.fixed(res.upPct, 0)}% up")
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(end = Dimens.screen), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Smh.ink) }
            Text("${symbol.removeSuffix("USDT")}/USDT", color = Smh.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("${settings.iv} · ${tf.label}", color = Smh.mute, fontSize = 12.sp, maxLines = 1)
        }
        Column(Modifier.weight(1f).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.screen)) {
            if (view == null) {
                Spacer(Modifier.height(24.dp))
                Text("Loading $symbol…", color = Smh.mute)
                Spacer(Modifier.height(12.dp))
                SmhOutlineButton("Pro chart & draw", { onOpenPro(symbol) }, Modifier.fillMaxWidth().testTag("openPro"))
            } else {
            CallHeader(view, candles.lastOrNull()?.c ?: view.ind.last)
            openSignal?.let {
                Spacer(Modifier.height(10.dp))
                SignalTimelineCard(it, livePx ?: candles.lastOrNull()?.c)
            }
            Spacer(Modifier.height(10.dp))
            SmhButton(
                if (running) "Simulating…" else if (sim == null) "Watch ad & simulate 20 runs" else "Watch ad & simulate again",
                { if (activity != null) g.ads.showRewarded(activity) { startSim() } else startSim() },
                Modifier.fillMaxWidth().testTag("simulate"), enabled = !running,
                icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null); Spacer(Modifier.width(6.dp)) },
            )
            run {
                val r = sim
                val done = if (running) progress.value.toInt().coerceAtMost(20) else if (r != null) 20 else 0
                val ups = r?.paths?.take(done)?.count { it[tf.horizon] > it[0] } ?: 0
                Text(
                    if (r == null) "See 20 possible futures" else "Run ${minOf(done + if (running) 1 else 0, 20)}/20 · $ups up · ${done - ups} down",
                    color = Smh.mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            val plan = risk?.second
            CandleChart(
                candles = candles,
                horizon = tf.horizon,
                futureLabel = tf.label,
                longFormat = settings.iv == "1h" || settings.iv == "4h",
                sim = sim?.let { SimDraw(it.paths, progress.value, running, if (running) null else it.median, it.start) },
                plan = if (view.decision.dir != null && plan != null) PlanLines(plan.stop, plan.t1) else null,
                patternLabel = view.pattern.list.firstOrNull { it.dir != 0 }?.name,
                patternBullish = view.pattern.score >= 0,
            )
            Legend()
            ProActions(g, view, settings, onOpenPro)
            val r = sim
            if (r != null && !running) {
                val isUp = r.upPct >= 50
                val bad = if (isUp) r.p20 else r.p80
                val up20 = r.paths.count { it[tf.horizon] > it[0] }
                ResultCards(
                    listOf(
                        "20 runs" to "$up20 up / ${20 - up20} down",
                        "1000 runs" to "${Fmt.fixed(r.upPct, 0)}% up",
                        "Median target" to "${Fmt.price(r.median)} (${Fmt.pct((r.median / r.start - 1) * 100)})",
                        (if (isUp) "Bad case (20th pct)" else "Bad case (80th pct)") to "${Fmt.price(bad)} (${Fmt.pct((bad / r.start - 1) * 100)})",
                    ),
                )
            }
            Tabs(listOf("Report", "Backtest", "Indicators"), tab) { t -> tab = t }
            AnimatedContent(targetState = tab, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "tab") { t ->
                Column {
                    when (t) {
                        0 -> Report(view, risk, settings) { cap, rk -> g.scanner.update { it.copy(capital = cap, riskPct = rk) } }
                        1 -> BacktestTab(view, settings)
                        else -> IndicatorsTab(view, st.coins.firstOrNull { it.symbol == "BTCUSDT" }, st.macro.cpi?.yoy, st.macro.fg?.let { "${Fmt.fixed(it.value, 0)} ${it.label} (7d ${Fmt.fixed(it.avg7, 0)})" })
                    }
                }
            }
            Text(
                "This engine estimates probabilities from indicators, futures data, backtests and simulation. It cannot guarantee any result, and past accuracy does not promise future accuracy. Not financial advice.",
                color = Smh.mute, fontSize = 11.sp, modifier = Modifier.padding(vertical = 16.dp),
            )
            }
        }
        BannerAd(g.ads, AdIds.bannerBottom)
    }
}

@Composable
private fun CallHeader(v: CoinView, price: Double) {
    val d = v.decision
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(Fmt.price(price), color = Smh.amber, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            val chg = v.tick?.changePct
            val fr = v.funding
            Text(
                listOfNotNull(
                    chg?.let { "24h ${Fmt.pct(it)}" },
                    fr?.let {
                        val mins = ((it.nextTime - System.currentTimeMillis()) / 60000).coerceAtLeast(0)
                        "funding ${Fmt.fixed(it.rate * 100, 4)}%" + if (it.nextTime > 0) " in ${mins / 60}h ${mins % 60}m" else ""
                    },
                    "${v.reg.label} regime",
                ).joinToString(" · "),
                color = Smh.mute, fontSize = 12.sp,
            )
        }
        Spacer(Modifier.width(Dimens.gap))
        val cal = d.cal
        val lean = d.dir ?: if (v.score >= 0) "UP" else "DOWN"
        val col = if (d.dir != null) Smh.dir(d.dir) else Smh.dir(lean).copy(alpha = .6f)
        Column(horizontalAlignment = Alignment.End) {
            Text(
                if (d.dir != null) Words.call(d.dir) else if (v.checking) "CHECKING…" else "NO SIGNAL",
                color = if (d.dir != null) col else Smh.mute, fontSize = if (d.dir != null) 28.sp else 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.testTag("call"),
            )
            Text(
                cal?.let { "${Fmt.fixed(it.wr, 0)}%" } ?: "${Fmt.fixed(if (v.score >= 0) v.upP else 100 - v.upP, 0)}%",
                color = if (d.dir != null) col else Smh.dim, fontSize = if (d.dir != null) 30.sp else 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
        }
    }
    val cal = d.cal
    Text(
        if (cal != null) "Backtest win rate ${Fmt.fixed(cal.wr, 0)}% · ${cal.n} trades · conviction ${d.conv}" +
            (if (d.dir == null) " · leaning ${Words.lean(v.score).lowercase()}" else "")
        else "${Fmt.fixed(v.upP, 0)}% model chance of a bullish move",
        color = Smh.mute, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
    if (v.risk.isNotEmpty()) {
        Text(
            "⚠ High risk (${v.risk.joinToString(", ") { it.label.lowercase() }}). Signals are blocked for this coin. " +
                "This app cannot detect rug pulls; only trade coins you have researched.",
            color = Smh.amber, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("riskNote"),
        )
    }
}

@Composable
private fun ProActions(g: AppGraph, v: CoinView, s: Settings, onOpenPro: (String) -> Unit) {
    var msg by remember(v.symbol) { mutableStateOf<String?>(null) }
    val account by g.paper.account.collectAsStateWithLifecycle()
    fun trade(d: Int) {
        val e = v.candles.last().c
        val a = v.ind.atr
        val sl = e - d * s.plan.sl * a
        val tp = e + d * s.plan.tp * a
        val eq = Paper.stats(account, mapOf(v.symbol to e)).equity
        val usd = Paper.sizeForRisk(eq, account.cash, s.riskPct, e, sl)
        val word = if (d > 0) "Bullish" else "Bearish"
        msg = when (val r = g.paper.open(v.symbol, d, usd, e, sl, tp, if (v.decision.dir != null) "signal" else "manual")) {
            is Paper.Result.Ok -> "Paper $word trade opened: $${Fmt.fixed(usd, 0)} (risk ${Fmt.fixed(s.riskPct, 1)}%). See the Paper tab."
            is Paper.Result.Error -> r.message
        }
    }
    Column(Modifier.fillMaxWidth().background(Smh.panel, RoundedCornerShape(Dimens.radius)).border(1.dp, Smh.line, RoundedCornerShape(Dimens.radius)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Paper trading", color = Smh.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text("Balance $${Fmt.fixed(account.cash, 2)}", color = Smh.mute, fontSize = 12.sp, maxLines = 1)
        }
        Text("Virtual money. TP/SL from the ${s.plan.title} plan, risking ${Fmt.fixed(s.riskPct, 1)}% per trade.", color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.gap), modifier = Modifier.fillMaxWidth()) {
            SmhButton("Bullish ▲", { trade(1) }, Modifier.weight(1f).testTag("paperBull"), color = Smh.up, content = Smh.bg)
            SmhButton("Bearish ▼", { trade(-1) }, Modifier.weight(1f).testTag("paperBear"), color = Smh.down, content = Smh.bg)
        }
        msg?.let { Text(it, color = Smh.blue2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        SmhOutlineButton("Pro chart, drawing tools & live trade", { onOpenPro(v.symbol) }, Modifier.fillMaxWidth().padding(top = Dimens.gap).testTag("openPro"))
    }
}

@Composable
private fun Legend() {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((label, color) in listOf("EMA 20" to Smh.blue2, "EMA 50" to Smh.violet, "VWAP" to Smh.cyan, "Price" to Smh.amber, "CVD" to Color.White)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(14.dp).height(3.dp).background(color, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(4.dp))
                Text(label, color = Smh.mute, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ResultCards(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp).testTag("simResult")) {
        for (row in items.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, v) in row) {
                    Column(Modifier.weight(1f).background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp)).padding(10.dp)) {
                        Text(k, color = Smh.mute, fontSize = 11.sp)
                        Text(v, color = Smh.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun Tabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        labels.forEachIndexed { i, l ->
            Column(Modifier.weight(1f).clickable { onSelect(i) }.padding(vertical = 10.dp).testTag("tab_$l"), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(l, color = if (i == selected) Smh.ink else Smh.mute, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(.7f).height(2.dp).background(if (i == selected) Smh.blue2 else Color.Transparent))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Smh.line))
}

private fun sc(x: Double) = Smh.sign(x)

@Composable
private fun Report(v: CoinView, risk: Pair<Risk, TradePlan>?, s: Settings, onCalc: (Double, Double) -> Unit) {
    val d = v.decision
    SectionTitle("Summary")
    KeyValues(
        listOf(
            Triple("Call", Words.call(d.dir), Smh.dir(d.dir)),
            Triple("Backtest win rate", d.cal?.let { "${Fmt.fixed(it.wr, 0)}% (${it.n})" } ?: "–", Smh.ink),
            Triple("Conviction", "${d.conv}/100", Smh.ink),
            Triple("Factors aligned", "${d.agree}/${d.nf}", Smh.ink),
            Triple("Market regime", v.reg.label, Smh.ink),
            Triple("${Timeframe.of(s.iv).htf} confirmation", v.htf?.let { Fmt.sgn(it) } ?: "n/a", v.htf?.let { sc(it) } ?: Smh.mute),
        ) + (if (d.dir == null && d.why.isNotEmpty()) listOf(Triple("Why no signal", d.why, Smh.mute)) else emptyList()),
    )
    val be = s.plan.sl / (s.plan.tp + s.plan.sl) * 100
    Panel(Modifier.padding(top = 12.dp)) {
        Text("With the ${s.plan.title} plan (TP ${Fmt.fixed(s.plan.tp, 0)} ATR / SL ${Fmt.fixed(s.plan.sl, 1)} ATR) the break-even win rate is ${Fmt.fixed(be, 0)}%. Profit needs a win rate above that, not just a high one.", color = Smh.mute, fontSize = 13.sp)
    }
    EdgeChecks(v.edge, v.flow)
    SectionTitle("Multi-factor model (weights adapt to the regime)")
    for (k in Factor.ORDER) {
        val f = v.factors.f[k] ?: 0.0
        val w = v.weights[k] ?: 0.0
        val (title, sub) = Factor.TITLES.getValue(k)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Smh.ink, fontSize = 14.sp)
                Text("$sub · weight ${Fmt.fixed(w * 100, 0)}%", color = Smh.dim, fontSize = 11.sp)
            }
            ScoreBar(f)
            Spacer(Modifier.width(8.dp))
            Text(Fmt.sgn(f), color = sc(f), fontSize = 13.sp, modifier = Modifier.width(48.dp))
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text("Final score", color = Smh.ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(Fmt.sgn(v.score), color = sc(v.score), fontWeight = FontWeight.Bold)
    }
    SectionTitle("Patterns on the last closed candle")
    Text(
        if (v.pattern.list.isEmpty()) "No pattern right now" else v.pattern.list.joinToString("\n") { (if (it.dir > 0) "▲ " else if (it.dir < 0) "▼ " else "• ") + it.name },
        color = Smh.ink, fontSize = 13.sp,
    )
    val pair = risk
    if (pair == null) {
        SectionTitle("Risk metrics")
        Text("Calculating…", color = Smh.mute)
        return
    }
    val (r, p) = pair
    SectionTitle("Risk metrics")
    val t = v.tick
    KeyValues(
        listOf(
            Triple("Annualized volatility", Fmt.fixed(r.annVol, 0) + "%", Smh.ink),
            Triple("VaR 95% (${Timeframe.of(s.iv).label})", "−" + Fmt.fixed(r.var95, 2) + "%", Smh.down),
            Triple("CVaR 95% (expected shortfall)", "−" + Fmt.fixed(r.cvar, 2) + "%", Smh.down),
            Triple("Max drawdown (window)", Fmt.pct(r.mdd), Smh.ink),
            Triple("Sharpe (annualized)", Fmt.fixed(r.sharpe, 2), Smh.ink),
            Triple("Beta vs BTC", r.beta?.let { Fmt.fixed(it, 2) } ?: "–", Smh.ink),
            Triple("Correlation vs BTC", r.corr?.let { Fmt.fixed(it, 2) } ?: "–", Smh.ink),
            Triple("ATR (14)", Fmt.price(v.ind.atr), Smh.ink),
            Triple("Spread", v.book?.let { Fmt.fixed(it.spreadBps, 1) + " bps" } ?: "–", Smh.ink),
            Triple("24h volume", t?.let { Fmt.money(it.quoteVolume) } ?: "–", Smh.ink),
            Triple("24h range", t?.let { Fmt.price(it.low) + " – " + Fmt.price(it.high) } ?: "–", Smh.ink),
            Triple("Open interest", v.deriv?.oiVal?.let { Fmt.money(it) } ?: "–", Smh.ink),
            Triple("Risk grade", r.grade, Smh.ink),
        ),
    )
    SectionTitle("Trade plan (${p.dir}, ${s.plan.title})")
    val ev = d.cal?.let { it.wr / 100 * s.plan.tp / s.plan.sl - (1 - it.wr / 100) }
    KeyValues(
        listOf(
            Triple("Entry (now)", Fmt.price(p.entry), Smh.ink),
            Triple("Stop (${Fmt.fixed(s.plan.sl, 1)} ATR)", "${Fmt.price(p.stop)} (${Fmt.pct((p.stop / p.entry - 1) * 100)})", Smh.down),
            Triple("Target (${Fmt.fixed(s.plan.tp, 0)} ATR)", "${Fmt.price(p.t1)} (${Fmt.pct((p.t1 / p.entry - 1) * 100)})", Smh.up),
            Triple("Stretch target (sim 80%)", "${Fmt.price(p.t2)} (${Fmt.pct((p.t2 / p.entry - 1) * 100)})", Smh.up),
            Triple("Risk : reward", "1 : ${Fmt.fixed(p.rr, 2)}", Smh.ink),
            Triple("Expected value / trade", ev?.let { Fmt.fixed(it, 2) + " R" } ?: "–", ev?.let { sc(it) } ?: Smh.mute),
        ),
    )
    SectionTitle("Position size calculator")
    var capText by remember(s.capital) { mutableStateOf(Fmt.fixed(s.capital, 0)) }
    var riskText by remember(s.riskPct) { mutableStateOf(Fmt.fixed(s.riskPct, 1)) }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.gap)) {
        NumberField("Capital ($)", capText, Modifier.weight(1f)) { capText = it; it.toDoubleOrNull()?.takeIf { x -> x > 0 }?.let { c -> onCalc(c, s.riskPct) } }
        NumberField("Risk per trade (%)", riskText, Modifier.weight(1f)) { riskText = it; it.toDoubleOrNull()?.takeIf { x -> x > 0 && x <= 10 }?.let { rk -> onCalc(s.capital, rk) } }
    }
    val loss = s.capital * s.riskPct / 100
    val qty = loss / Math.abs(p.entry - p.stop)
    val notional = qty * p.entry
    Panel(Modifier.padding(top = 8.dp)) {
        Text(
            "Loss if stopped: $${Fmt.fixed(loss, 2)} · Quantity ${if (qty < 1) Fmt.precision(qty, 4) else Fmt.fixed(qty, 3)} · Position $${Fmt.fixed(notional, 2)}" +
                if (notional > s.capital) " (exceeds capital: ${Fmt.fixed(notional / s.capital, 1)}x leverage)" else "",
            color = Smh.ink, fontSize = 13.sp,
        )
        v.edge?.let { e ->
            Text(
                "Suggested risk (half Kelly on the worst-case win rate): ${Fmt.fixed(e.kellyPct, 1)}% of capital" +
                    if (e.kellyPct <= 0.0) " (no proven edge: skip or paper-trade)" else "",
                color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun EdgeChecks(e: Edge?, flow: FlowEdge?) {
    SectionTitle("Edge checks (v1.1)")
    if (e == null) {
        Text("Needs 300+ candles of history. Checks appear after the next scan.", color = Smh.mute, fontSize = 13.sp)
        return
    }
    val ok = Smh.up
    val bad = Smh.down
    val info = Smh.ink
    fun mark(pass: Boolean) = if (pass) "✓ " else "✗ "
    val meta = e.metaProb
    val hurstWord = when {
        e.hurst >= 0.55 -> "trending"
        e.hurst >= Gates.HURST_MIN -> "random walk"
        else -> "choppy, mean-reverting"
    }
    val ofi = flow?.ofi
    val vpin = flow?.vpin
    KeyValues(
        listOf(
            Triple(mark(e.n >= Gates.MIN_TRADES) + "Backtest trades", "${e.n} (need ${Gates.MIN_TRADES})", if (e.n >= Gates.MIN_TRADES) ok else bad),
            Triple(mark(e.wilson >= e.breakEven) + "Worst-case win rate (Wilson 90%)", "${Fmt.fixed(e.wilson, 0)}% vs break-even ${Fmt.fixed(e.breakEven, 0)}%", if (e.wilson >= e.breakEven) ok else bad),
            Triple(mark(e.dsr >= Gates.DSR_MIN) + "Deflated Sharpe", "${Fmt.fixed(e.dsr * 100, 0)}% chance the edge is not luck (need ${Fmt.fixed(Gates.DSR_MIN * 100, 0)}%)", if (e.dsr >= Gates.DSR_MIN) ok else bad),
            Triple("• HMM regime (info)", "Bull ${Fmt.fixed(e.hmmBull * 100, 0)}% · Side ${Fmt.fixed(e.hmmSide * 100, 0)}% · Bear ${Fmt.fixed(e.hmmBear * 100, 0)}%", info),
            Triple("• Hurst exponent (info)", "${Fmt.fixed(e.hurst, 2)} ($hurstWord)", info),
            Triple("GARCH volatility (next candles)", "${Fmt.fixed(e.garchSigma * 100, 2)}% vs normal ${Fmt.fixed(e.sampleSigma * 100, 2)}%", info),
            Triple(
                "• Meta-model (info)",
                when {
                    meta == null -> "learning (needs ${EdgeModel.META_MIN_TRADES} trades)"
                    !e.metaUseful -> "${Fmt.fixed(meta * 100, 0)}% · not better than the backtest yet, ignored"
                    else -> "${Fmt.fixed(meta * 100, 0)}% win chance · tested ${Fmt.fixed(e.metaOosBase ?: 0.0, 0)}% → ${Fmt.fixed(e.metaOosTaken ?: 0.0, 0)}% (${e.metaOosTakenN})"
                },
                if (!e.metaUseful || meta == null) Smh.mute else info,
            ),
            Triple(
                (if (ofi != null) mark(ofi * e.dir >= -Gates.OFI_AGAINST) else "• ") + "Order flow (OFI, 2 min)",
                ofi?.let { Fmt.sgn(it) + if (it > 0.1) " buyers" else if (it < -0.1) " sellers" else " balanced" } ?: "warming up (live streams)",
                if (ofi == null) Smh.mute else if (ofi * e.dir >= -Gates.OFI_AGAINST) ok else bad,
            ),
            Triple("VPIN (flow toxicity)", vpin?.let { Fmt.fixed(it, 2) + if (it >= 0.5) " one-sided, careful" else " normal" } ?: "warming up (live streams)", if (vpin != null && vpin >= 0.5) Smh.amber else Smh.mute),
            Triple("Half-Kelly risk", "${Fmt.fixed(e.kellyPct, 1)}% of capital", info),
        ),
    )
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    Column(modifier) {
        FieldLabel(label)
        SmhField(value, onChange, label, Modifier.fillMaxWidth(), number = true)
    }
}

@Composable
private fun BacktestTab(v: CoinView, s: Settings) {
    val b = v.bt
    if (b == null) {
        Text("Not enough history to backtest this coin yet (needs 300 candles).", color = Smh.mute, modifier = Modifier.padding(vertical = 16.dp))
        return
    }
    val tf = Timeframe.of(s.iv)
    Panel(Modifier.padding(top = 12.dp)) {
        Text(
            "Walk-forward test on ${v.candles.size} ${s.iv} candles. At each candle the model only saw the past; a trade opened when its score passed 0.25, then ran to target ${Fmt.fixed(s.plan.tp, 0)} ATR, stop ${Fmt.fixed(s.plan.sl, 1)} ATR or expiry after ${tf.horizon} candles. Trades never overlap. A candle that touched both target and stop counts as a loss.",
            color = Smh.mute, fontSize = 13.sp,
        )
    }
    SectionTitle("Equity curve (R)")
    var eq = 0.0
    val pts = listOf(0.0) + b.trades.map { eq += it.r; eq }
    Canvas(Modifier.fillMaxWidth().height(110.dp).background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp)).testTag("equity")) {
        val mn = pts.min()
        val mx = pts.max()
        val rng = Js.or(mx - mn, 1.0)
        val pad = 10.dp.toPx()
        fun x(i: Int) = pad + i * (size.width - 2 * pad) / maxOf(1, pts.size - 1)
        fun y(value: Double) = (pad + (1 - (value - mn) / rng) * (size.height - 2 * pad)).toFloat()
        drawLine(Smh.mute.copy(alpha = .3f), Offset(pad, y(0.0)), Offset(size.width - pad, y(0.0)), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        val path = Path()
        pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(i), y(p)) else path.lineTo(x(i), y(p)) }
        drawPath(path, if (pts.last() >= 0) Smh.up else Smh.down, style = Stroke(width = 2.dp.toPx()))
    }
    Text("${if (pts.last() >= 0) "+" else ""}${Fmt.fixed(pts.last(), 1)} R over ${b.trades.size} trades", color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    SectionTitle("Results")
    @Composable
    fun row(name: String, x: BtSummary) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(name, color = Smh.ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.4f))
            Text("${x.n}", color = Smh.mute, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(.6f))
            Text(Fmt.fixed(x.wr, 1) + "%", color = if (x.wr >= s.minAcc) Smh.up else Smh.ink, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(.9f))
            Text("${x.tp}/${x.sl}/${x.exp}", color = Smh.mute, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(Fmt.fixed(x.avgR, 2), color = sc(x.avgR), fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(.7f))
            Text(if (x.pf.isInfinite()) "∞" else Fmt.fixed(x.pf, 2), color = Smh.mute, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(.7f))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Smh.line))
    }
    Row(Modifier.fillMaxWidth()) {
        for ((h, w) in listOf("Side" to 1.4f, "Trades" to .6f, "Win" to .9f, "TP/SL/Exp" to 1f, "Avg R" to .7f, "PF" to .7f)) Text(h, color = Smh.dim, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(w))
    }
    row("All", b.all)
    row("Longs", b.longs)
    row("Shorts", b.shorts)
    v.decision.cal?.let { row(if (it.bucket) "This setup (similar)" else "This setup (side)", it) }
    Text("Futures, whale, order book, CPI and sentiment have no free history, so the backtest uses the four technical factors. The live signal adds the rest on top.", color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
}

@Composable
private fun IndicatorsTab(v: CoinView, btc: CoinView?, cpiYoy: Double?, fg: String?) {
    val i = v.ind
    val d = v.deriv
    fun grp(title: String, rows: List<Triple<String, String, Color>>) = title to rows
    val groups = listOf(
        grp("Trend", listOf(
            Triple("EMA 20", Fmt.price(i.e20), sc(i.last - i.e20)),
            Triple("EMA 50", Fmt.price(i.e50), sc(i.last - i.e50)),
            Triple("EMA 200", Fmt.price(i.e200), sc(i.last - i.e200)),
            Triple("ADX (14)", Fmt.fixed(i.adx, 1) + if (i.adx >= 25) " strong trend" else " weak trend", Smh.ink),
            Triple("+DI / −DI", Fmt.fixed(i.pdi, 1) + " / " + Fmt.fixed(i.ndi, 1), sc(i.pdi - i.ndi)),
        )),
        grp("Momentum", listOf(
            Triple("RSI (14)", Fmt.fixed(i.rsi, 1), if (i.rsi > 70) Smh.down else if (i.rsi < 30) Smh.up else Smh.ink),
            Triple("MACD histogram", Fmt.precision(i.hist, 3), sc(i.hist)),
            Triple("ROC 10 (vol-adjusted)", Fmt.fixed(i.roc, 2), sc(i.roc)),
            Triple("Bollinger z-score", Fmt.fixed(i.z, 2), Smh.ink),
            Triple("Bollinger width percentile", Fmt.fixed(i.bwPct, 0) + "%", Smh.ink),
        )),
        grp("Volume", listOf(
            Triple("Volume delta (20 candles)", Fmt.pct(i.delta * 100, 1), sc(i.delta)),
            Triple("CVD slope", Fmt.fixed(i.cvdSlope, 3), sc(i.cvdSlope)),
            Triple("OBV slope", Fmt.fixed(i.obvSlope, 3), sc(i.obvSlope)),
            Triple("VWAP", Fmt.price(i.vw), sc(i.last - i.vw)),
            Triple("Volume spike (3 vs 20)", "×" + Fmt.fixed(i.vr, 2), Smh.ink),
            Triple("Relative volume (5 vs 100)", "×" + Fmt.fixed(i.rv, 2), Smh.ink),
        )),
        grp("Futures / funding", if (v.funding != null) listOf(
            Triple("Funding rate", Fmt.fixed(v.funding.rate * 100, 4) + "%", sc(-v.funding.rate)),
            Triple("Open interest change", d?.oiChg?.let { Fmt.pct(it * 100) } ?: "–", d?.oiChg?.let { sc(it) } ?: Smh.mute),
            Triple("Open interest value", d?.oiVal?.let { Fmt.money(it) } ?: "–", Smh.ink),
            Triple("Long/short accounts", d?.ls?.let { Fmt.fixed(it, 2) } ?: "–", Smh.ink),
            Triple("Taker buy/sell ratio", d?.taker?.let { Fmt.fixed(it, 3) } ?: "–", d?.taker?.let { sc(it - 1) } ?: Smh.mute),
            Triple("Liquidations 15m", "longs ${Fmt.money(v.liq.longs)} / shorts ${Fmt.money(v.liq.shorts)}", Smh.ink),
        ) else listOf(Triple("Futures", "No Binance futures market for this coin", Smh.mute))),
        grp("Flow & macro", listOf(
            Triple("Whale buy / sell (15m)", if (v.whale.n > 0) "${Fmt.money(v.whale.buy)} / ${Fmt.money(v.whale.sell)}" else "none yet", sc(v.whale.buy - v.whale.sell)),
            Triple("Order book ±1%", v.book?.let { "${Fmt.money(it.bid)} bid / ${Fmt.money(it.ask)} ask" } ?: "–", v.book?.let { sc(it.bid - it.ask) } ?: Smh.mute),
            Triple("24-candle return vs BTC", btc?.let { Fmt.pct((i.ret24 - it.ind.ret24) * 100) } ?: "–", Smh.ink),
            Triple("US CPI", cpiYoy?.let { Fmt.fixed(it, 2) + "% YoY" } ?: "n/a", Smh.ink),
            Triple("Fear & Greed", fg ?: "n/a", Smh.ink),
        )),
    )
    for ((title, rows) in groups) {
        SectionTitle(title)
        KeyValues(rows)
    }
}

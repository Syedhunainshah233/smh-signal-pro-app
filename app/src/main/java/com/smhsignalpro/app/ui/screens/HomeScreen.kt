package com.smhsignalpro.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.FastOutSlowInEasing
import com.smhsignalpro.app.core.Words
import com.smhsignalpro.app.ui.components.SmhField
import com.smhsignalpro.app.ui.components.Segmented
import com.smhsignalpro.app.ui.components.Dimens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import com.smhsignalpro.app.ui.components.timelineLine
import com.smhsignalpro.app.ui.components.stageColor
import com.smhsignalpro.app.ui.components.rememberNow
import com.smhsignalpro.app.data.Hist
import com.smhsignalpro.app.core.SignalTimeline
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.ads.AdIds
import com.smhsignalpro.app.ads.Ads
import com.smhsignalpro.app.ads.BannerAd
import com.smhsignalpro.app.ads.NativeAdCard
import com.smhsignalpro.app.core.CoinView
import com.smhsignalpro.app.core.Scanner
import com.smhsignalpro.app.core.Timeframe
import com.smhsignalpro.app.data.Settings
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.ui.components.LogoMark
import com.smhsignalpro.app.ui.components.StatusChip
import com.smhsignalpro.app.ui.theme.Smh
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(g: AppGraph, onOpen: (String) -> Unit) {
    val natives by g.ads.natives.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { g.ads.loadNatives() }
    val st by g.scanner.state.collectAsStateWithLifecycle()
    val settings by g.scanner.settings.collectAsStateWithLifecycle()
    val history by g.scanner.history.collectAsStateWithLifecycle()
    val prices by g.scanner.livePrice.collectAsStateWithLifecycle()
    val openBySymbol = remember(history) { history.filter { it.isOpen }.associateBy { it.symbol } }
    var query by rememberSaveable { mutableStateOf("") }
    var onlySignals by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    val live = g.scanner.liveStats(history)
    val q = query.trim().uppercase()
    var coins = st.coins
    if (onlySignals) coins = coins.filter { it.isSignal }
    if (q.isNotEmpty()) coins = coins.filter { it.symbol.contains(q) }

    Column(Modifier.fillMaxSize()) {
        // header
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = Dimens.screen, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LogoMark(30.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) { append("SMH ") }
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Medium)) { append("Signal ") }
                    withStyle(SpanStyle(color = Smh.blue2, fontWeight = FontWeight.Bold)) { append("Pro") }
                },
                fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            val left = ((st.nextScanAt - now) / 1000).coerceAtLeast(0)
            Text(
                when {
                    st.scanning -> "Scanning…"
                    settings.autoScan -> "Next scan ${left}s"
                    else -> "Auto-scan off"
                },
                color = Smh.mute, fontSize = 12.sp, maxLines = 1,
            )
            IconButton(onClick = { g.scanner.scanNow() }, modifier = Modifier.testTag("scanNow")) {
                Icon(Icons.Filled.Refresh, contentDescription = "Scan now", tint = Smh.blue2)
            }
        }
        // status chips
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.screen, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val cpi = st.macro.cpi
            StatusChip("CPI", if (cpi != null) Fmt.fixed(cpi.yoy, 1) + "% " + Scanner.monthName(cpi.date) else "…")
            StatusChip("Fear & Greed", st.macro.fg?.let { Fmt.fixed(it.value, 0) } ?: "…")
            StatusChip("Market", st.breadth?.let { "▲${Math.round(it.up * 100)}% ▼${Math.round(it.down * 100)}%" } ?: "…")
            StatusChip("Whales 15m", st.whales15m.toString(), live = st.streams.whale)
            StatusChip("Liq 15m", "L ${Fmt.money(st.liqLong15m)} / S ${Fmt.money(st.liqShort15m)}", live = st.streams.liq)
            StatusChip("BTC 100+", st.onchain30m.toString(), live = st.streams.chain)
            StatusChip("Live accuracy", live.winRate?.let { Fmt.fixed(it, 0) + "% (${live.wins}/${live.closed})" } ?: "–")
        }
        Segmented(
            Settings.TIMEFRAMES, settings.iv, { it }, { iv -> g.scanner.update { s -> s.copy(iv = iv) } },
            Modifier.fillMaxWidth().padding(horizontal = Dimens.screen, vertical = 4.dp), tagPrefix = "Timeframe", height = 44.dp,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.screen, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SmhField(
                query, { query = it }, "Search coin", Modifier.weight(1f).testTag("search"),
                leading = { Icon(Icons.Filled.Search, contentDescription = null, tint = Smh.mute) },
            )
            Spacer(Modifier.width(Dimens.gap))
            Segmented(listOf(false, true), onlySignals, { if (it) "Signals" else "All" }, { onlySignals = it }, Modifier.width(148.dp), tagPrefix = "Filter")
        }
        st.error?.let { err ->
            Text(err, color = Smh.bg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.screen).background(Smh.down, RoundedCornerShape(10.dp)).padding(10.dp))
        }
        Text(
            "${st.signals.size} signal${if (st.signals.size == 1) "" else "s"} · ${st.coins.size} coins · signal at ${settings.minAcc}%+ · ${Timeframe.of(settings.iv).label}",
            color = Smh.mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = Dimens.screen, vertical = 4.dp),
        )
        // Only spin after a pull, and always stop when that scan ends (or if no scan could start).
        var pulled by remember { mutableStateOf(false) }
        LaunchedEffect(st.scanning) { if (!st.scanning) pulled = false }
        LaunchedEffect(pulled) { if (pulled) { delay(1200); if (!g.scanner.state.value.scanning) pulled = false } }
        BannerAd(g.ads, AdIds.bannerTop, Modifier.testTag("bannerTop"))
        PullToRefreshBox(isRefreshing = pulled, onRefresh = { pulled = true; g.scanner.scanNow() }, modifier = Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("coinList"), contentPadding = PaddingValues(horizontal = Dimens.screen, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (coins.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            when {
                                st.coins.isEmpty() && st.error == null -> "Loading the market and backtesting every coin…"
                                st.coins.isEmpty() -> "No data yet. Pull down to try again."
                                onlySignals -> "No coin passes the ${settings.mode.title} filter at ${settings.minAcc}%+ right now. Each card shows what is missing. For more signals, choose Standard or Classic in Settings."
                                else -> "No coin matches your search."
                            },
                        )
                    }
                }
                // a native ad after every 10 coins (only when one has loaded)
                coins.forEachIndexed { i, c ->
                    item(key = c.symbol) { CoinRow(c, prices[c.symbol], openBySymbol[c.symbol], Modifier.animateItem()) { onOpen(c.symbol) } }
                    if ((i + 1) % Ads.NATIVE_EVERY == 0 && natives.isNotEmpty()) {
                        val n = (i + 1) / Ads.NATIVE_EVERY - 1
                        item(key = "ad$n") { NativeAdCard(natives[n % natives.size], Modifier.animateItem()) }
                    }
                }
            }
        }
        BannerAd(g.ads, AdIds.bannerBottom)
    }
}

/** One short line saying what is missing for a signal (full reason is in the coin report). */
fun shortWhy(why: String): String = when {
    why.isEmpty() -> "no clear edge"
    why.startsWith("backtest too small") -> "needs more trades"
    why.startsWith("win rate not proven") -> "win rate not proven"
    why.startsWith("deflated Sharpe") -> "edge may be luck"
    why.startsWith("backtest ") && why.contains("target") -> "below your accuracy"
    why.contains("trend disagrees") -> "higher timeframe disagrees"
    why.startsWith("factors disagree") -> "factors disagree"
    why.startsWith("higher timeframe not checked") -> "checking…"
    why.startsWith("risky coin: ") -> why.removePrefix("risky coin: ")
    why == "against BTC trend" -> "against BTC trend"
    why.startsWith("market not with this move") -> "market against"
    why.startsWith("technical score") -> "technicals disagree"
    why.startsWith("order flow") -> "order flow against"
    why.startsWith("HMM") -> "regime against"
    why.startsWith("Hurst") -> "choppy market"
    why.startsWith("meta-model") -> "meta-model says no"
    else -> why
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().border(1.dp, Smh.line, RoundedCornerShape(14.dp)).padding(18.dp)) {
        Text(text, color = Smh.mute, fontSize = 14.sp)
    }
}

@Composable
private fun CoinRow(v: CoinView, livePrice: Double?, open: Hist?, modifier: Modifier, onClick: () -> Unit) {
    val price = livePrice ?: v.candles.last().c
    var prev by remember { mutableDoubleStateOf(price) }
    val flash by animateColorAsState(
        targetValue = if (price > prev) Smh.up else if (price < prev) Smh.down else Smh.ink,
        animationSpec = tween(400), label = "flash",
    )
    LaunchedEffect(price) { delay(600); prev = price }
    val signal = v.decision.dir
    val pulse = rememberInfiniteTransition(label = "pulse")
    val glow by pulse.animateFloat(.55f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "glow")
    // Slow "breathing" neon border for bullish (green) / bearish (red) signals.
    val breath by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val glowColor = if (signal != null) Smh.dir(signal) else Color.Transparent
    Row(
        modifier
            .fillMaxWidth()
            .then(
                if (signal != null) Modifier.drawBehind {
                    val r = 14.dp.toPx()
                    // soft outer glow: a few widening, fading strokes around the card
                    for (k in 1..8) {
                        val spread = k * 1.6.dp.toPx() * (0.6f + 0.4f * breath)
                        drawRoundRect(
                            color = glowColor.copy(alpha = (0.13f - k * 0.015f) * (0.45f + 0.55f * breath)),
                            topLeft = Offset(-spread, -spread),
                            size = Size(size.width + 2 * spread, size.height + 2 * spread),
                            cornerRadius = CornerRadius(r + spread),
                            style = Stroke(width = 2.4.dp.toPx()),
                        )
                    }
                } else Modifier,
            )
            .then(
                // signal cards: soft colour wash from the right, where the call sits
                if (signal != null) Modifier.background(
                    Brush.horizontalGradient(listOf(Smh.panel2, Smh.panel2, glowColor.copy(alpha = 0.10f + 0.06f * breath))),
                    RoundedCornerShape(14.dp),
                ) else Modifier.background(Smh.panel, RoundedCornerShape(14.dp)),
            )
            .border(
                if (signal != null) (1.2f + 0.8f * breath).dp else 1.dp,
                if (signal != null) glowColor.copy(alpha = 0.45f + 0.55f * breath) else Smh.line,
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("coin_${v.symbol}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(v.base, color = Smh.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text(Fmt.price(price), color = flash, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val chg = v.tick?.changePct ?: 0.0
            Text(
                "${v.reg.label} · 24h ${Fmt.pct(chg, 1)}" + (v.decision.cal?.let { " · ${it.n} tested" } ?: ""),
                color = Smh.mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (v.risk.isNotEmpty()) {
                Text(
                    "⚠ High risk: " + v.risk.joinToString(", ") { it.label.lowercase() },
                    color = Smh.amber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("risk_${v.symbol}"),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (signal != null) {
                // A real signal: tag, call and win rate in one tidy right-aligned block.
                val c = Smh.dir(signal)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(c.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .testTag("signalTag"),
                ) {
                    Box(Modifier.size(6.dp).alpha(glow).background(c, CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text("SIGNAL", color = c, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.sp, maxLines = 1)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(if (signal == "UP") "▲" else "▼", color = c, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(bottom = 5.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(Words.call(signal), color = c, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("${Fmt.fixed(v.rate ?: 0.0, 0)}%", color = c, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 28.sp, maxLines = 1)
                }
                Text("backtest win rate", color = Smh.mute, fontSize = 11.sp, maxLines = 1)
                if (open != null) {
                    // when to enter, and when not to any more
                    val now = rememberNow()
                    val stage = SignalTimeline.stage(open, now, livePrice)
                    Text(
                        timelineLine(open, now, livePrice), color = stageColor(stage), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp).testTag("cardTimeline"),
                    )
                }
            } else {
                // Not a signal: plain grey text, so it can never be mistaken for one.
                Text(
                    if (v.checking) "Checking…" else "No signal",
                    color = Smh.mute, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
                    modifier = Modifier.testTag("noSignal"),
                )
                val lean = "Leans ${Words.lean(v.score).lowercase()}" + (v.rate?.let { " ${Fmt.fixed(it, 0)}%" } ?: "")
                Text(
                    if (v.checking) lean else "$lean · ${shortWhy(v.decision.why)}",
                    color = Smh.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 190.dp),
                )
            }
        }
    }
}

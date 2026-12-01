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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.ads.AdIds
import com.smhsignalpro.app.ads.BannerAd
import com.smhsignalpro.app.ads.NativeAdCard
import com.smhsignalpro.app.core.CoinView
import com.smhsignalpro.app.core.Scanner
import com.smhsignalpro.app.core.Timeframe
import com.smhsignalpro.app.data.Settings
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.ui.components.ChoiceRow
import com.smhsignalpro.app.ui.components.LogoMark
import com.smhsignalpro.app.ui.components.StatusChip
import com.smhsignalpro.app.ui.theme.Smh
import kotlinx.coroutines.delay

private sealed interface Row0 {
    data class Coin(val v: CoinView) : Row0
    data class Ad(val index: Int) : Row0
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(g: AppGraph, onOpen: (String) -> Unit) {
    val st by g.scanner.state.collectAsStateWithLifecycle()
    val settings by g.scanner.settings.collectAsStateWithLifecycle()
    val history by g.scanner.history.collectAsStateWithLifecycle()
    val natives by g.ads.natives.collectAsStateWithLifecycle()
    val prices by g.scanner.livePrice.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var onlySignals by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    LaunchedEffect(Unit) { g.ads.loadNatives() }

    val live = g.scanner.liveStats(history)
    val q = query.trim().uppercase()
    var coins = st.coins
    if (onlySignals) coins = coins.filter { it.isSignal }
    if (q.isNotEmpty()) coins = coins.filter { it.symbol.contains(q) }
    val rows = ArrayList<Row0>()
    coins.forEachIndexed { i, c ->
        rows.add(Row0.Coin(c))
        if ((i + 1) % 8 == 0 && natives.isNotEmpty()) rows.add(Row0.Ad((i + 1) / 8 - 1))
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // header
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LogoMark(30.dp)
            Spacer(Modifier.width(10.dp))
            Text("SMH", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            Text(" Signal", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 19.sp)
            Text(" Pro", color = Smh.blue2, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            Spacer(Modifier.weight(1f))
            val left = ((st.nextScanAt - now) / 1000).coerceAtLeast(0)
            Text(
                when {
                    st.scanning -> "Scanning…"
                    settings.autoScan -> "Next scan ${left}s"
                    else -> "Auto-scan off"
                },
                color = Smh.mute, fontSize = 12.sp,
            )
            IconButton(onClick = { g.scanner.scanNow() }, modifier = Modifier.testTag("scanNow")) {
                Icon(Icons.Filled.Refresh, contentDescription = "Scan now", tint = Smh.blue2)
            }
        }
        // status chips
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val cpi = st.macro.cpi
            StatusChip("CPI", if (cpi != null) Fmt.fixed(cpi.yoy, 1) + "% " + Scanner.monthName(cpi.date) else "…")
            StatusChip("Fear & Greed", st.macro.fg?.let { Fmt.fixed(it.value, 0) } ?: "…")
            StatusChip("Whales 15m", st.whales15m.toString(), live = st.streams.whale)
            StatusChip("Liq 15m", "L ${Fmt.money(st.liqLong15m)} / S ${Fmt.money(st.liqShort15m)}", live = st.streams.liq)
            StatusChip("BTC 100+", st.onchain30m.toString(), live = st.streams.chain)
            StatusChip("Live accuracy", live.winRate?.let { Fmt.fixed(it, 0) + "% (${live.wins}/${live.closed})" } ?: "–")
        }
        ChoiceRow(Settings.TIMEFRAMES, settings.iv, { it }, { iv -> g.scanner.update { s -> s.copy(iv = iv) } }, Modifier.padding(horizontal = 16.dp), tagPrefix = "Timeframe")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search coin") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Smh.mute) },
                modifier = Modifier.weight(1f).testTag("search"),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Smh.blue2, unfocusedBorderColor = Smh.line, focusedContainerColor = Smh.panel, unfocusedContainerColor = Smh.panel),
            )
            Spacer(Modifier.width(8.dp))
            ChoiceRow(listOf(false, true), onlySignals, { if (it) "Signals" else "All" }, { onlySignals = it }, tagPrefix = "Filter")
        }
        st.error?.let { err ->
            Text(err, color = Smh.bg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Smh.down, RoundedCornerShape(10.dp)).padding(10.dp))
        }
        Text(
            "${st.signals.size} signal${if (st.signals.size == 1) "" else "s"} · ${st.coins.size} coins · signal at ${settings.minAcc}%+ · ${Timeframe.of(settings.iv).label}",
            color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        PullToRefreshBox(isRefreshing = st.scanning && st.coins.isEmpty(), onRefresh = { g.scanner.scanNow() }, modifier = Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("coinList"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rows.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            when {
                                st.coins.isEmpty() && st.error == null -> "Loading the market and backtesting every coin…"
                                st.coins.isEmpty() -> "No data yet. Pull down to try again."
                                onlySignals -> "No coin is above ${settings.minAcc}% right now. The engine keeps scanning; waiting is part of the strategy."
                                else -> "No coin matches your search."
                            },
                        )
                    }
                }
                items(rows, key = { r -> when (r) { is Row0.Coin -> r.v.symbol; is Row0.Ad -> "ad${r.index}" } }) { r ->
                    when (r) {
                        is Row0.Coin -> CoinRow(r.v, prices[r.v.symbol], Modifier.animateItem()) { onOpen(r.v.symbol) }
                        is Row0.Ad -> natives.getOrNull(r.index % natives.size.coerceAtLeast(1))?.let { NativeAdCard(it, Modifier.animateItem()) }
                    }
                }
            }
        }
        BannerAd(g.ads, AdIds.bannerHome)
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().border(1.dp, Smh.line, RoundedCornerShape(14.dp)).padding(18.dp)) {
        Text(text, color = Smh.mute, fontSize = 14.sp)
    }
}

@Composable
private fun CoinRow(v: CoinView, livePrice: Double?, modifier: Modifier, onClick: () -> Unit) {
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
    Row(
        modifier
            .fillMaxWidth()
            .background(if (signal != null) Smh.panel2 else Smh.panel, RoundedCornerShape(14.dp))
            .border(1.dp, if (signal != null) Smh.dir(signal).copy(alpha = .55f) else Smh.line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("coin_${v.symbol}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(v.base, color = Smh.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Text(Fmt.price(price), color = flash, fontSize = 14.sp)
            }
            val chg = v.tick?.changePct ?: 0.0
            Text(
                "${v.reg.label} · 24h ${Fmt.pct(chg, 1)}" + (v.decision.cal?.let { " · ${it.n} tested" } ?: ""),
                color = Smh.mute, fontSize = 12.sp,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (signal != null) {
                Text(signal, color = Smh.dir(signal), fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.alpha(glow))
                Text("${Fmt.fixed(v.rate ?: 0.0, 0)}% acc", color = Smh.mute, fontSize = 11.sp)
            } else {
                Text("—", color = Smh.mute, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(v.rate?.let { "${Fmt.fixed(it, 0)}% ${if (v.score >= 0) "↑" else "↓"}" } ?: "no data", color = Smh.dim, fontSize = 11.sp)
            }
        }
    }
}

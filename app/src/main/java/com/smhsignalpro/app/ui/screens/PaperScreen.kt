package com.smhsignalpro.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.data.Paper
import com.smhsignalpro.app.data.PaperAccount
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.ui.theme.Smh
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Equity after each closed trade, oldest first (pure, unit-tested). */
fun equityCurve(a: PaperAccount): List<Double> {
    var e = a.start
    val out = arrayListOf(e)
    for (t in a.history.asReversed()) { e += t.pnl; out.add(e) }
    return out
}

private fun money(x: Double) = (if (x >= 0) "+" else "−") + "$" + Fmt.fixed(Math.abs(x), 2)

@Composable
fun PaperScreen(g: AppGraph, onOpenPro: (String) -> Unit) {
    val account by g.paper.account.collectAsStateWithLifecycle()
    val prices by g.scanner.livePrice.collectAsStateWithLifecycle()
    val settings by g.scanner.settings.collectAsStateWithLifecycle()
    val stats = Paper.stats(account, prices)
    var reset by rememberSaveable { mutableStateOf(false) }
    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)

    LazyColumn(
        Modifier.fillMaxSize().testTag("paperList"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Paper trading", color = Smh.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                TextButton(onClick = { reset = true }, modifier = Modifier.testTag("paperReset")) { Text("Reset", color = Smh.down) }
            }
            Text("Virtual money only. Fees 0.1% per side like Binance spot. Trades close at TP, SL or when you tap Close.", color = Smh.mute, fontSize = 12.sp)
        }
        item(key = "stats") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card("Equity", "$" + Fmt.fixed(stats.equity, 2), Modifier.weight(1f), if (stats.returnPct >= 0) Smh.up else Smh.down, "paperEquity")
                    Card("Return", Fmt.pct(stats.returnPct, 2), Modifier.weight(1f), if (stats.returnPct >= 0) Smh.up else Smh.down)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card("Win / loss", "${stats.wins} / ${stats.losses}", Modifier.weight(1f), Smh.ink, "paperWinLoss")
                    Card("Win rate", stats.winRate?.let { Fmt.fixed(it, 1) + "%" } ?: "–", Modifier.weight(1f), Smh.ink)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card("Realized P&L", money(stats.realized), Modifier.weight(1f), if (stats.realized >= 0) Smh.up else Smh.down)
                    Card("Open P&L", money(stats.openPnl), Modifier.weight(1f), if (stats.openPnl >= 0) Smh.up else Smh.down)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card("Profit factor", stats.profitFactor?.let { if (it.isInfinite()) "∞" else Fmt.fixed(it, 2) } ?: "–", Modifier.weight(1f), Smh.ink)
                    Card("Best / worst", (stats.best?.let { money(it) } ?: "–") + " / " + (stats.worst?.let { money(it) } ?: "–"), Modifier.weight(1f), Smh.ink)
                }
            }
        }
        item(key = "auto") {
            Row(Modifier.fillMaxWidth().background(Smh.panel, RoundedCornerShape(12.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Auto paper-trade every signal", color = Smh.ink, fontSize = 14.sp)
                    Text("Opens each new bullish or bearish signal with the plan's TP/SL, risking ${Fmt.fixed(settings.riskPct, 1)}% of paper equity", color = Smh.mute, fontSize = 12.sp)
                }
                Switch(
                    checked = settings.autoPaper, onCheckedChange = { v -> g.scanner.update { it.copy(autoPaper = v) } }, modifier = Modifier.testTag("autoPaper"),
                    colors = SwitchDefaults.colors(checkedTrackColor = Smh.blue, checkedThumbColor = Smh.ink, uncheckedThumbColor = Smh.mute, uncheckedTrackColor = Smh.panel2, uncheckedBorderColor = Smh.line),
                )
            }
        }
        item(key = "curve") {
            val pts = equityCurve(account)
            if (pts.size >= 2) {
                Canvas(Modifier.fillMaxWidth().height(120.dp).background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp))) {
                    val mn = pts.min(); val mx = pts.max(); val rng = if (mx - mn > 0) mx - mn else 1.0
                    val pad = 10.dp.toPx()
                    fun x(i: Int) = pad + i * (size.width - 2 * pad) / (pts.size - 1)
                    fun y(v: Double) = (pad + (1 - (v - mn) / rng) * (size.height - 2 * pad)).toFloat()
                    drawLine(Smh.mute.copy(alpha = .3f), Offset(pad, y(account.start)), Offset(size.width - pad, y(account.start)), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                    val path = Path()
                    pts.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
                    drawPath(path, if (pts.last() >= account.start) Smh.up else Smh.down, style = Stroke(width = 2.dp.toPx()))
                }
            }
        }
        item(key = "openTitle") { Text("Open positions (${account.open.size})", color = Smh.blue2, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        if (account.open.isEmpty()) item(key = "noOpen") { Text("No open trades. Open a coin → Pro chart → BUY or SELL, or turn on auto paper-trading.", color = Smh.mute, fontSize = 13.sp) }
        items(account.open, key = { "o${it.id}" }) { p ->
            val px = prices[p.symbol] ?: g.scanner.priceOf(p.symbol)
            val pnl = px?.let { p.pnlAt(it) }
            Row(
                Modifier.fillMaxWidth().animateItem().background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp)).clickable { onOpenPro(p.symbol) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${p.symbol.removeSuffix("USDT")} ${if (p.side > 0) "LONG" else "SHORT"} · $${Fmt.fixed(p.usd, 0)}", color = Smh.ink, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("Entry ${Fmt.price(p.entry)}" + (p.tp?.let { " · TP ${Fmt.price(it)}" } ?: "") + (p.sl?.let { " · SL ${Fmt.price(it)}" } ?: "") + " · ${p.source}", color = Smh.mute, fontSize = 11.sp)
                }
                Text(pnl?.let { money(it) } ?: "…", color = if ((pnl ?: 0.0) >= 0) Smh.up else Smh.down, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { px?.let { g.paper.close(p.id, it) } }, enabled = px != null, modifier = Modifier.testTag("close_${p.id}")) { Text("Close", color = Smh.blue2) }
            }
        }
        item(key = "histTitle") { Text("Closed trades (${account.history.size})", color = Smh.blue2, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        items(account.history.take(200), key = { "h${it.pos.id}" }) { t ->
            Row(
                Modifier.fillMaxWidth().background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${t.pos.symbol.removeSuffix("USDT")} ${if (t.pos.side > 0) "LONG" else "SHORT"} · ${t.reason}", color = Smh.ink, fontWeight = FontWeight.SemiBold)
                    Text("${Fmt.price(t.pos.entry)} → ${Fmt.price(t.exit)} · ${fmt.format(Date(t.closedAt))}", color = Smh.mute, fontSize = 11.sp)
                }
                Text(money(t.pnl), color = if (t.win) Smh.up else Smh.down, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (reset) {
        AlertDialog(
            onDismissRequest = { reset = false },
            title = { Text("Reset paper account?") },
            text = { Text("Closes the account and deletes all paper trades. Choose a new starting balance.") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    for (s in Paper.STARTS) TextButton(onClick = { g.paper.reset(s); reset = false }, modifier = Modifier.testTag("reset_${s.toInt()}")) { Text("Start with $" + Fmt.fixed(s, 0)) }
                }
            },
            dismissButton = { TextButton(onClick = { reset = false }) { Text("Cancel") } },
            containerColor = Smh.panel,
        )
    }
}

@Composable
private fun Card(label: String, value: String, modifier: Modifier, color: androidx.compose.ui.graphics.Color, tag: String? = null) {
    Column(modifier.background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp)).padding(12.dp).let { if (tag != null) it.testTag(tag) else it }) {
        Text(label, color = Smh.mute, fontSize = 11.sp)
        Text(value, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

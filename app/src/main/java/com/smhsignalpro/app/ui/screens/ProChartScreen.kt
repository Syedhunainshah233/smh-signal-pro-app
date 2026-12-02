package com.smhsignalpro.app.ui.screens

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.smhsignalpro.app.core.Words
import com.smhsignalpro.app.ui.components.SmhField
import com.smhsignalpro.app.ui.components.SmhButton
import com.smhsignalpro.app.ui.components.Segmented
import com.smhsignalpro.app.ui.components.Dimens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.data.LiveSocket
import com.smhsignalpro.app.data.Paper
import com.smhsignalpro.app.data.PaperAccount
import com.smhsignalpro.app.data.Parse
import com.smhsignalpro.app.engine.Candle
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.engine.Indicators
import com.smhsignalpro.app.ui.theme.Smh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Builds the JSON the chart page expects (pure, unit-tested). */
object ChartJson {
    val TIMEFRAMES = listOf("1m", "5m", "15m", "1h", "4h", "1d")

    fun barSec(tf: String): Long = when (tf) {
        "1m" -> 60L; "5m" -> 300L; "15m" -> 900L; "1h" -> 3600L; "4h" -> 14400L; "1d" -> 86400L; else -> 900L
    }

    private fun candle(c: Candle) = JSONObject().put("t", c.t).put("o", c.o).put("h", c.h).put("l", c.l).put("c", c.c).put("v", c.v)

    fun data(candles: List<Candle>, tf: String): String {
        val a = JSONArray()
        for (c in candles) a.put(candle(c))
        return JSONObject().put("candles", a).put("barSec", barSec(tf)).toString()
    }

    fun update(c: Candle): String = candle(c).toString()

    data class Line(val price: Double, val color: String, val title: String, val dashed: Boolean = false, val width: Int = 1)

    /** Entry/TP/SL of open paper positions plus the current signal's plan (dashed). */
    fun lines(account: PaperAccount, symbol: String, signal: Triple<String, Double, Double>?): List<Line> {
        val out = ArrayList<Line>()
        for (p in account.open.filter { it.symbol == symbol }) {
            out.add(Line(p.entry, "#4C8DFF", "${if (p.side > 0) "LONG" else "SHORT"} #${p.id}", width = 2))
            p.tp?.let { out.add(Line(it, "#2EE59D", "TP #${p.id}")) }
            p.sl?.let { out.add(Line(it, "#FF6B7A", "SL #${p.id}")) }
        }
        signal?.let { (dir, tp, sl) ->
            out.add(Line(tp, "#2EE59D", "Signal ${Words.call(dir)} TP", dashed = true))
            out.add(Line(sl, "#FF6B7A", "Signal SL", dashed = true))
        }
        return out
    }

    fun linesJson(lines: List<Line>): String {
        val a = JSONArray()
        for (l in lines) a.put(JSONObject().put("price", l.price).put("color", l.color).put("title", l.title).put("dashed", l.dashed).put("width", l.width))
        return a.toString()
    }

    /** Arrows for paper entries and exits of this coin. */
    fun markers(account: PaperAccount, symbol: String, fromMs: Long): String {
        val a = JSONArray()
        fun add(t: Long, up: Boolean, color: String, text: String) {
            if (t >= fromMs) a.put(JSONObject().put("t", t).put("up", up).put("below", up).put("color", color).put("text", text))
        }
        for (p in account.open.filter { it.symbol == symbol }) add(p.openedAt, p.side > 0, "#4C8DFF", if (p.side > 0) "Buy" else "Sell")
        for (tr in account.history.filter { it.pos.symbol == symbol }.take(60)) {
            add(tr.pos.openedAt, tr.pos.side > 0, "#4C8DFF", if (tr.pos.side > 0) "Buy" else "Sell")
            add(tr.closedAt, tr.pos.side < 0, if (tr.win) "#2EE59D" else "#FF6B7A", tr.reason + " " + (if (tr.pnl >= 0) "+" else "-") + Fmt.fixed(Math.abs(tr.pnl), 2))
        }
        return a.toString()
    }
}

/** Hooks for UI tests: the live chart WebView and the last image it reported. */
object ChartDebug {
    @Volatile var web: java.lang.ref.WeakReference<WebView>? = null
    @Volatile var snapshot: String? = null
    val errors: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
}

private class ChartBridge(
    private val ready: () -> Unit,
    private val drawings: (String) -> Unit,
    private val toolDone: () -> Unit,
    private val crosshair: (Double) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface fun onReady() { main.post(ready) }
    @JavascriptInterface fun onDrawings(json: String) { main.post { drawings(json) } }
    @JavascriptInterface fun onToolDone() { main.post(toolDone) }
    @JavascriptInterface fun onCrosshair(price: Double) { main.post { crosshair(price) } }
    @JavascriptInterface fun onSnapshot(dataUrl: String) { ChartDebug.snapshot = dataUrl }
}

private val TOOLS = listOf("none" to "Cursor", "trend" to "Trend", "ray" to "Ray", "hline" to "H-line", "rect" to "Box", "fib" to "Fib", "erase" to "Erase")

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ProChartScreen(g: AppGraph, symbol: String, onBack: () -> Unit) {
    val cfg by g.scanner.settings.collectAsStateWithLifecycle()
    val account by g.paper.account.collectAsStateWithLifecycle()
    val st by g.scanner.state.collectAsStateWithLifecycle()
    var tf by rememberSaveable { mutableStateOf(cfg.iv) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var candles by remember(symbol, tf) { mutableStateOf<List<Candle>>(emptyList()) }
    var price by remember { mutableDoubleStateOf(0.0) }
    var cross by remember { mutableDoubleStateOf(0.0) }
    var tool by remember { mutableStateOf("none") }
    var ind by rememberSaveable { mutableStateOf(Triple(true, true, true)) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reloadKey by remember { mutableStateOf(0) }
    var engineSlow by remember { mutableStateOf(false) }
    // Use the scanner's live price until the chart's own candles arrive, so trading works at once.
    LaunchedEffect(symbol) { if (price <= 0) g.scanner.priceOf(symbol)?.let { price = it } }
    var confirmClear by remember { mutableStateOf(false) }
    // WebView must only be touched on its own (main) thread, whatever thread asks.
    fun js(code: String) { web?.let { w -> w.post { w.evaluateJavascript(code, null) } } }

    // history
    LaunchedEffect(ready, reloadKey) {
        if (ready) return@LaunchedEffect
        engineSlow = false
        kotlinx.coroutines.delay(8_000)
        if (!ready) engineSlow = true
    }
    LaunchedEffect(symbol, tf, ready, reloadKey) {
        if (!ready) return@LaunchedEffect
        error = null
        loading = true
        try {
            val k = withContext(Dispatchers.IO) { g.api.klinesHistory(symbol, tf, 1500) }
            candles = k
            if (k.isNotEmpty()) price = k.last().c
            js("SMH.setData(${JSONObject.quote(ChartJson.data(k, tf))})")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline: fall back to the candles the scanner already has for this timeframe.
            val cached = if (tf == cfg.iv) g.scanner.state.value.coins.firstOrNull { it.symbol == symbol }?.candles else null
            if (!cached.isNullOrEmpty()) {
                candles = cached.takeLast(1500)
                price = cached.last().c
                js("SMH.setData(${JSONObject.quote(ChartJson.data(candles, tf))})")
                error = "Offline: showing the last scanned candles."
            } else {
                error = "Could not load $symbol $tf candles (${e.message ?: "network error"})."
            }
        } finally {
            loading = false
        }
    }
    // live candles
    DisposableEffect(symbol, tf, ready) {
        val sock = if (ready) LiveSocket(
            g.scanner.httpClient, g.scope, LiveSocket.spot("/ws/${symbol.lowercase()}@kline_$tf"),
            onText = { txt ->
                Parse.klineEvent(txt)?.let { c ->
                    web?.post {
                        js("SMH.update(${JSONObject.quote(ChartJson.update(c))})")
                        price = c.c
                        val last = candles.lastOrNull()
                        candles = when {
                            last == null -> candles
                            c.t == last.t -> candles.dropLast(1) + c
                            c.t > last.t -> (candles + c).takeLast(1500)
                            else -> candles
                        }
                    }
                    g.paper.onPrices(mapOf(symbol to c.c))
                }
            },
        ).also { it.start() } else null
        onDispose { sock?.close() }
    }
    LaunchedEffect(ready, ind) {
        if (ready) js("SMH.setIndicators({ema:${ind.first},vwap:${ind.second},volume:${ind.third}})")
    }
    val view = st.coins.firstOrNull { it.symbol == symbol }
    val signal = view?.decision?.dir?.let { d ->
        val e = view.candles.last().c
        val a = view.ind.atr
        val s = if (d == "UP") 1 else -1
        Triple(d, e + s * cfg.plan.tp * a, e - s * cfg.plan.sl * a)
    }
    LaunchedEffect(ready, account, signal, candles.size) {
        if (!ready || candles.isEmpty()) return@LaunchedEffect
        js("SMH.setLines(${JSONObject.quote(ChartJson.linesJson(ChartJson.lines(account, symbol, signal)))})")
        js("SMH.setMarkers(${JSONObject.quote(ChartJson.markers(account, symbol, candles.first().t))})")
    }
    LaunchedEffect(ready, tool) { if (ready) js("SMH.setTool('$tool')") }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.clearFocus(); keyboard?.hide() }

    // The whole screen scrolls, so nothing is ever pushed off the top on short phones or with the keyboard open.
    val chartHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.5f).coerceIn(260f, 560f).dp
    // While a drawing tool is active the page must not scroll, or it steals the finger from the chart.
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState(), enabled = tool == "none")) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(end = Dimens.screen), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("proBack")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Smh.ink) }
            Text("${symbol.removeSuffix("USDT")}/USDT", color = Smh.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(10.dp))
            Text(if (price > 0) Fmt.price(price) else "…", color = Smh.amber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.testTag("proPrice"))
            Spacer(Modifier.weight(1f))
            if (ready) Text("Live", color = Smh.up, fontSize = 11.sp, modifier = Modifier.testTag("chartReady"))
        }
        Segmented(ChartJson.TIMEFRAMES, tf, { it }, { tf = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.screen), tagPrefix = "tf", height = 40.dp)
        val status = when {
            engineSlow && !ready -> "Chart engine is taking long to start."
            error != null -> error
            loading -> "Loading $tf candles…"
            else -> null
        }
        if (status != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.screen, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(status, color = if (error != null || engineSlow) Smh.down else Smh.mute, fontSize = 12.sp, modifier = Modifier.weight(1f).testTag("chartStatus"))
                if (error != null || engineSlow) {
                    TextButton(onClick = {
                        if (!ready) { web?.reload() }
                        reloadKey++
                    }, modifier = Modifier.testTag("chartRetry")) { Text("Retry", color = Smh.blue2) }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(chartHeight).padding(top = 4.dp)) {
            AndroidView(
                modifier = Modifier.fillMaxSize().testTag("proChart"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setBackgroundColor(android.graphics.Color.parseColor("#04060B"))
                        // Not focusable: a focused WebView makes the screen jump-scroll to it. Touch still reaches the chart.
                        isFocusable = false
                        isFocusableInTouchMode = false
                        this.settings.javaScriptEnabled = true
                        this.settings.domStorageEnabled = false
                        this.settings.allowFileAccess = false
                        this.settings.allowContentAccess = false
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                                    val text = "Chart JS: ${m.message()} (line ${m.lineNumber()})"
                                    ChartDebug.errors.add(text)
                                    g.logs.add(com.smhsignalpro.app.data.LogKind.ERR, text)
                                }
                                return true
                            }
                        }
                        addJavascriptInterface(
                            ChartBridge(
                                ready = { ready = true; js("SMH.setDrawings(${JSONObject.quote(g.store.loadDrawings(symbol))})") },
                                drawings = { json -> g.store.saveDrawings(symbol, json) },
                                toolDone = { tool = "none" },
                                crosshair = { p -> cross = p },
                            ),
                            "Android",
                        )
                        addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or2, ob ->
                            if (r - l != or2 - ol || b - t != ob - ot) (v as WebView).evaluateJavascript("window.SMH && SMH.resize()", null)
                        }
                        loadUrl("file:///android_asset/chart/index.html")
                        web = this
                        ChartDebug.web = java.lang.ref.WeakReference(this)
                    }
                },
                onRelease = { it.destroy() },
            )
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.screen, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((k, label) in TOOLS) Chip(label, tool == k, "tool_$k") { tool = if (tool == k && k != "none") "none" else k }
            Chip("Clear", false, "tool_clear") { confirmClear = true }
            Spacer(Modifier.width(6.dp))
            Chip("EMA", ind.first, "ind_ema") { ind = ind.copy(first = !ind.first) }
            Chip("VWAP", ind.second, "ind_vwap") { ind = ind.copy(second = !ind.second) }
            Chip("Volume", ind.third, "ind_vol") { ind = ind.copy(third = !ind.third) }
        }
        if (tool != "none") {
            Text(
                when (tool) {
                    "hline" -> "Tap the chart to place a horizontal line"
                    "erase" -> "Tap a drawing to delete it"
                    else -> "Drag on the chart to draw"
                },
                color = Smh.blue2, fontSize = 12.sp, modifier = Modifier.padding(horizontal = Dimens.screen),
            )
        }
        PaperPanel(g, symbol, price, cross, candles, account)
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear drawings?") },
            text = { Text("Removes every line and shape on $symbol.") },
            confirmButton = { TextButton(onClick = { js("SMH.clearDrawings()"); confirmClear = false }, modifier = Modifier.testTag("confirmClearDrawings")) { Text("Clear", color = Smh.down) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
            containerColor = Smh.panel,
        )
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label, fontSize = 12.sp) }, modifier = Modifier.testTag(tag),
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Smh.blue, selectedLabelColor = Color.White, labelColor = Smh.mute),
    )
}

@Composable
private fun PaperPanel(g: AppGraph, symbol: String, price: Double, cross: Double, candles: List<Candle>, account: PaperAccount) {
    val settings by g.scanner.settings.collectAsStateWithLifecycle()
    var amount by rememberSaveable { mutableStateOf("100") }
    var auto by rememberSaveable { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scanAtr = g.scanner.state.collectAsStateWithLifecycle().value.coins.firstOrNull { it.symbol == symbol }?.ind?.atr ?: 0.0
    val atr = remember(candles.size, candles.lastOrNull()?.t, scanAtr) { if (candles.size >= 30) Indicators.compute(candles).atr else scanAtr }
    val plan = settings.plan
    val mine = account.open.filter { it.symbol == symbol }
    fun trade(side: Int) {
        val usd = amount.toDoubleOrNull() ?: 0.0
        val sl = if (auto && atr > 0) price - side * plan.sl * atr else null
        val tp = if (auto && atr > 0) price + side * plan.tp * atr else null
        msg = when (val r = g.paper.open(symbol, side, usd, price, sl, tp, "manual")) {
            is Paper.Result.Ok -> "${if (side > 0) "Bought" else "Sold"} ${Fmt.precision(r.position.qty, 4)} ${symbol.removeSuffix("USDT")} at ${Fmt.price(price)}"
            is Paper.Result.Error -> r.message
        }
    }
    Column(
        Modifier.fillMaxWidth().background(Smh.panel).padding(horizontal = Dimens.screen, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Paper trading", color = Smh.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text("Balance $${Fmt.fixed(maxOf(0.0, account.cash), 2)}", color = Smh.mute, fontSize = 12.sp, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.gap), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            SmhField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) }, "Amount", Modifier.weight(1.1f).testTag("paperAmount"), number = true, prefix = "$")
            SmhButton(if (price > 0) "BUY" else "…", { trade(1) }, Modifier.weight(1f).testTag("paperBuy"), color = Smh.up, content = Smh.bg, enabled = price > 0)
            SmhButton(if (price > 0) "SELL" else "…", { trade(-1) }, Modifier.weight(1f).testTag("paperSell"), color = Smh.down, content = Smh.bg, enabled = price > 0)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = auto, onCheckedChange = { auto = it }, colors = CheckboxDefaults.colors(checkedColor = Smh.blue), modifier = Modifier.testTag("paperAutoTpSl"))
            Text(
                if (atr > 0) "Auto TP/SL (${plan.title}: TP ${Fmt.fixed(plan.tp, 0)} ATR, SL ${Fmt.fixed(plan.sl, 1)} ATR)" else "Auto TP/SL (waiting for candles)",
                color = Smh.mute, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (cross > 0) Text("Crosshair ${Fmt.price(cross)}", color = Smh.dim, fontSize = 11.sp)
        msg?.let { Text(it, color = Smh.blue2, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp).testTag("paperMsg")) }
        for (p in mine) {
            val pnl = if (price > 0) p.pnlAt(price) else 0.0
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).border(1.dp, Smh.line, RoundedCornerShape(10.dp)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${if (p.side > 0) "LONG" else "SHORT"} $${Fmt.fixed(p.usd, 0)} @ ${Fmt.price(p.entry)}", color = Smh.ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(p.tp?.let { "TP ${Fmt.price(it)}" }, p.sl?.let { "SL ${Fmt.price(it)}" }).joinToString(" · ").ifEmpty { "no TP/SL" }, color = Smh.mute, fontSize = 11.sp)
                }
                Text((if (pnl >= 0) "+" else "−") + "$" + Fmt.fixed(Math.abs(pnl), 2), color = if (pnl >= 0) Smh.up else Smh.down, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                TextButton(onClick = { if (price > 0) g.paper.close(p.id, price) }, modifier = Modifier.testTag("paperClose_${p.id}")) { Text("Close", color = Smh.blue2) }
            }
        }
        Text("Charts by TradingView Lightweight Charts™. Paper trading uses virtual money only.", color = Smh.dim, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

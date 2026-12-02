package com.smhsignalpro.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smhsignalpro.app.engine.Candle
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.engine.Indicators
import com.smhsignalpro.app.engine.Js
import com.smhsignalpro.app.ui.theme.Smh
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The 20-run animation state shown in the chart's future zone. */
data class SimDraw(val paths: List<DoubleArray>, val progress: Float, val running: Boolean, val median: Double?, val start: Double)

data class PlanLines(val stop: Double, val target: Double)

/**
 * Live candle chart: EMA 20/50, VWAP, a volume + CVD pane, the future zone with
 * simulated paths, plan lines, a live price tag and a touch crosshair.
 */
@Composable
fun CandleChart(
    candles: List<Candle>,
    horizon: Int,
    futureLabel: String,
    longFormat: Boolean,
    sim: SimDraw?,
    plan: PlanLines?,
    patternLabel: String?,
    patternBullish: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 380.dp,
) {
    val measurer = rememberTextMeasurer()
    var touch by remember { mutableStateOf<Offset?>(null) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF081124), Smh.bg)))
            .border(1.dp, Smh.line, RoundedCornerShape(14.dp))
            .testTag("chart")
            .semantics { contentDescription = "Live candle chart with volume and simulated paths" }
            .pointerInput(Unit) {
                // Horizontal drags move the crosshair; vertical drags go to the page so it scrolls.
                detectHorizontalDragGestures(
                    onDragStart = { touch = it },
                    onDragEnd = { touch = null },
                    onDragCancel = { touch = null },
                    onHorizontalDrag = { change, _ -> touch = change.position },
                )
            }
            .pointerInput(Unit) { detectTapGestures(onPress = { touch = it; tryAwaitRelease(); touch = null }) },
    ) {
        if (candles.size < 2) {
            text(measurer, "Loading chart…", Offset(size.width / 2, size.height / 2), Smh.mute, 14f, center = true)
            return@Canvas
        }
        drawChart(measurer, candles, horizon, futureLabel, longFormat, sim, plan, patternLabel, patternBullish, touch)
    }
}

private fun DrawScope.text(m: TextMeasurer, s: String, at: Offset, color: Color, sizeSp: Float, center: Boolean = false, bold: Boolean = false, bottom: Boolean = false) {
    val layout = m.measure(s, TextStyle(color = color, fontSize = sizeSp.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal))
    val x = if (center) at.x - layout.size.width / 2f else at.x
    val y = if (bottom) at.y - layout.size.height else if (center) at.y - layout.size.height / 2f else at.y
    drawText(layout, topLeft = Offset(x, y))
}

private fun DrawScope.drawChart(
    m: TextMeasurer,
    all0: List<Candle>,
    horizon: Int,
    futureLabel: String,
    longFormat: Boolean,
    sim: SimDraw?,
    plan: PlanLines?,
    patternLabel: String?,
    patternBullish: Boolean,
    touch: Offset?,
) {
    val w = size.width
    val h = size.height
    val narrow = w < 560.dp.toPx()
    val n = if (narrow) 50 else 90
    val all = if (all0.size > 400) all0.subList(all0.size - 400, all0.size) else all0
    val off = maxOf(0, all.size - n)
    val ks = all.subList(off, all.size)
    val closes = all.map { it.c }
    val e20 = Js.ema(closes, 20).let { it.subList(off, it.size) }
    val e50 = Js.ema(closes, 50).let { it.subList(off, it.size) }
    val vw = Indicators.vwapArr(all, minOf(all.size, 96)).let { it.subList(off, it.size) }
    val cvd = Indicators.cvdArr(all).let { it.subList(off, it.size) }

    val px = 1.dp.toPx()
    val left = 8 * px
    val right = (if (narrow) 62 else 80) * px
    val top = 14 * px
    val bottomPad = 22 * px
    val pw = w - left - right
    val ph = h - top - bottomPad
    val pph = ph * .74f
    val gap = 10 * px
    val vTop = top + pph + gap
    val vH = ph - pph - gap
    val cw = pw * (if (narrow) .64f else .74f)
    val fw = pw - cw
    val step = cw / ks.size

    val paths = sim?.paths ?: emptyList()
    var lo = Double.POSITIVE_INFINITY
    var hi = Double.NEGATIVE_INFINITY
    ks.forEachIndexed { i, r -> lo = minOf(lo, r.l, e20[i], e50[i]); hi = maxOf(hi, r.h, e20[i], e50[i]) }
    for (p in paths) for (v in p) { lo = minOf(lo, v); hi = maxOf(hi, v) }
    val pad = Js.or((hi - lo) * .06, hi * .01)
    lo -= pad; hi += pad
    fun y(v: Double) = (top + (1 - (v - lo) / (hi - lo)) * pph).toFloat()
    fun x(i: Int) = left + i * step + step / 2

    // grid + price axis
    for (i in 0..4) {
        val v = lo + (hi - lo) * i / 4
        val yy = y(v)
        drawLine(Smh.blue2.copy(alpha = .08f), Offset(left, yy), Offset(left + pw, yy), strokeWidth = px)
        text(m, Fmt.price(v), Offset(left + pw + 6 * px, yy - 7 * px), Color(0xFF6F86A8), 10f)
    }
    // candles
    val bw = maxOf(px, step * .62f)
    ks.forEachIndexed { i, r ->
        val up = r.c >= r.o
        val col = if (up) Smh.up else Smh.down
        val xx = x(i)
        drawLine(col, Offset(xx, y(r.h)), Offset(xx, y(r.l)), strokeWidth = px)
        val y1 = y(maxOf(r.o, r.c))
        val y2 = y(minOf(r.o, r.c))
        drawRect(col, topLeft = Offset(xx - bw / 2, y1), size = Size(bw, maxOf(px, y2 - y1)))
    }
    fun line(vals: List<Double>, color: Color, width: Float, dash: Boolean = false) {
        val path = Path()
        vals.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
        drawPath(path, color, style = Stroke(width = width * px, pathEffect = if (dash) PathEffect.dashPathEffect(floatArrayOf(4 * px, 3 * px)) else null))
    }
    line(vw, Smh.cyan.copy(alpha = .8f), 1.2f, dash = true)
    line(e50, Smh.violet.copy(alpha = .9f), 1.4f)
    line(e20, Smh.blue2.copy(alpha = .95f), 1.4f)

    // volume pane with CVD
    var maxV = 0.0
    for (r in ks) maxV = maxOf(maxV, r.v)
    if (maxV <= 0) maxV = 1.0
    ks.forEachIndexed { i, r ->
        val hh = (r.v / maxV * (vH - 4 * px)).toFloat()
        val buy = 2 * r.tb - r.v >= 0
        drawRect((if (buy) Smh.up else Smh.down).copy(alpha = .45f), topLeft = Offset(x(i) - bw / 2, vTop + vH - hh), size = Size(bw, hh))
    }
    var cmin = Double.POSITIVE_INFINITY
    var cmax = Double.NEGATIVE_INFINITY
    for (c in cvd) { cmin = minOf(cmin, c); cmax = maxOf(cmax, c) }
    val cr = Js.or(cmax - cmin, 1.0)
    val cvdPath = Path()
    cvd.forEachIndexed { i, c ->
        val yy = (vTop + 4 * px + (1 - (c - cmin) / cr) * (vH - 8 * px)).toFloat()
        if (i == 0) cvdPath.moveTo(x(i), yy) else cvdPath.lineTo(x(i), yy)
    }
    drawPath(cvdPath, Color.White.copy(alpha = .75f), style = Stroke(width = 1.2f * px))
    text(m, "Vol", Offset(left + pw + 6 * px, vTop), Color(0xFF6F86A8), 10f)
    text(m, "CVD", Offset(left + pw + 6 * px, vTop + 14 * px), Color(0xFF6F86A8), 10f)
    drawLine(Smh.blue2.copy(alpha = .12f), Offset(left, vTop - gap / 2), Offset(left + pw, vTop - gap / 2), strokeWidth = px)

    // future zone
    val x0 = left + cw
    drawRect(Brush.horizontalGradient(listOf(Smh.blue.copy(alpha = .10f), Smh.blue.copy(alpha = .02f)), startX = x0, endX = x0 + fw), topLeft = Offset(x0, top), size = Size(fw, pph))
    drawLine(Smh.blue2.copy(alpha = .45f), Offset(x0, top), Offset(x0, top + ph), strokeWidth = px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * px, 4 * px)))
    text(m, if (narrow) "Future" else "Future · $futureLabel", Offset(x0 + fw / 2, top + 4 * px), Smh.mute, 10f, center = false)
    text(m, timeLabel(ks.first().t, longFormat), Offset(left, h - bottomPad + 5 * px), Smh.mute, 10f)
    text(m, "Now", Offset(x0 - 10 * px, h - bottomPad + 5 * px), Smh.mute, 10f)
    if (paths.isEmpty()) text(m, "▶ Tap Simulate", Offset(x0 + fw / 2, top + pph / 2), Smh.blue2, 12f, center = true, bold = true)

    fun fx(hIdx: Float) = x0 + hIdx / horizon * fw
    if (paths.isNotEmpty() && sim != null) {
        clipRect(x0, top, x0 + fw + 2 * px, top + pph) {
            val done = if (sim.running) sim.progress.toInt() else paths.size
            val frac = sim.progress - sim.progress.toInt()
            paths.forEachIndexed { i, p ->
                if (i > done || (i == done && !sim.running)) return@forEachIndexed
                val active = sim.running && i == done
                val upP = p[horizon] > p[0]
                val col = if (active) Color.White else (if (upP) Smh.up else Smh.down).copy(alpha = .55f)
                val path = Path().apply { moveTo(fx(0f), y(p[0])) }
                val lim = if (active) frac * horizon else horizon.toFloat()
                val f = lim.toInt()
                for (k in 1..minOf(f, horizon)) path.lineTo(fx(k.toFloat()), y(p[k]))
                if (active && f < horizon) {
                    val t = lim - f
                    val v = p[f] + (p[f + 1] - p[f]) * t
                    path.lineTo(fx(f + t), y(v))
                    drawPath(path, col, style = Stroke(width = 2.4f * px, join = StrokeJoin.Round))
                    drawCircle(Color.White, radius = 3.5f * px, center = Offset(fx(f + t), y(v)))
                } else drawPath(path, col, style = Stroke(width = 1.4f * px, join = StrokeJoin.Round))
            }
            if (!sim.running && sim.median != null) {
                drawLine(Smh.blue2, Offset(fx(0f), y(sim.start)), Offset(fx(horizon.toFloat()), y(sim.median)), strokeWidth = 2.4f * px)
                drawCircle(Smh.blue2, radius = 4 * px, center = Offset(fx(horizon.toFloat()), y(sim.median)))
            }
        }
    }

    // plan lines
    if (plan != null) {
        for ((v, col, label) in listOf(Triple(plan.stop, Smh.down, "SL"), Triple(plan.target, Smh.up, "TP"))) {
            val yy = y(v)
            if (yy < top || yy > top + pph) continue
            drawLine(col.copy(alpha = .7f), Offset(left + cw * .55f, yy), Offset(left + pw, yy), strokeWidth = px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * px, 4 * px)))
            text(m, label, Offset(left + cw * .55f, yy - 2 * px), col, 10f, bold = true, bottom = true)
        }
    }

    // pattern marker on the last closed candle
    if (patternLabel != null && ks.size >= 2) {
        val i = ks.size - 2
        val r = ks[i]
        val xx = x(i)
        val col = if (patternBullish) Smh.up else Smh.down
        val tri = Path()
        if (patternBullish) { val yy = y(r.l) + 8 * px; tri.moveTo(xx, yy); tri.lineTo(xx - 5 * px, yy + 8 * px); tri.lineTo(xx + 5 * px, yy + 8 * px) }
        else { val yy = y(r.h) - 8 * px; tri.moveTo(xx, yy); tri.lineTo(xx - 5 * px, yy - 8 * px); tri.lineTo(xx + 5 * px, yy - 8 * px) }
        tri.close()
        drawPath(tri, col)
        val lx = (xx - 60 * px).coerceIn(left, left + cw - 120 * px)
        text(m, patternLabel, Offset(lx, if (patternBullish) y(r.l) + 18 * px else y(r.h) - 18 * px), col, 10f, bold = true, bottom = !patternBullish)
    }

    // live price tag
    val lp = ks.last().c
    val yp = y(lp)
    drawLine(Smh.amber, Offset(left, yp), Offset(left + pw, yp), strokeWidth = px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * px, 3 * px)))
    drawRect(Smh.amber, topLeft = Offset(left + pw + 2 * px, yp - 9 * px), size = Size(right - 4 * px, 18 * px))
    text(m, Fmt.price(lp), Offset(left + pw + 5 * px, yp - 7 * px), Smh.bg, 10f, bold = true)

    // crosshair
    if (touch != null && touch.x > left && touch.x < left + cw && touch.y > top && touch.y < top + ph) {
        val i = ((touch.x - left) / step).toInt().coerceIn(0, ks.size - 1)
        val r = ks[i]
        val xx = x(i)
        drawLine(Smh.ink.copy(alpha = .35f), Offset(xx, top), Offset(xx, top + ph), strokeWidth = px)
        if (touch.y < top + pph) {
            drawLine(Smh.ink.copy(alpha = .35f), Offset(left, touch.y), Offset(left + pw, touch.y), strokeWidth = px)
            val v = lo + (1 - (touch.y - top) / pph) * (hi - lo)
            drawRect(Smh.blue, topLeft = Offset(left + pw + 2 * px, touch.y - 9 * px), size = Size(right - 4 * px, 18 * px))
            text(m, Fmt.price(v), Offset(left + pw + 5 * px, touch.y - 7 * px), Color.White, 10f)
        }
        val dl = 2 * r.tb - r.v
        val lines = listOf(
            timeLabel(r.t, longFormat),
            "O ${Fmt.price(r.o)}  H ${Fmt.price(r.h)}",
            "L ${Fmt.price(r.l)}  C ${Fmt.price(r.c)}",
            "Vol ${Fmt.money(r.qv)}  Δ ${Fmt.pct(dl / Js.or(r.v, 1.0) * 100, 0)}",
        )
        val layouts = lines.map { m.measure(it, TextStyle(color = Smh.ink, fontSize = 11.sp)) }
        val boxW = (layouts.maxOf { it.size.width } + 16 * px)
        val lineH = layouts.first().size.height.toFloat()
        val boxH = lines.size * lineH + 10 * px
        val bx = if (touch.x + 14 * px + boxW > left + pw) touch.x - 14 * px - boxW else touch.x + 14 * px
        val rect = Rect(Offset(bx, top + 8 * px), Size(boxW, boxH))
        drawRect(Color(0xF00A1120), topLeft = rect.topLeft, size = rect.size)
        drawRect(Smh.line, topLeft = rect.topLeft, size = rect.size, style = Stroke(px))
        layouts.forEachIndexed { j, l -> drawText(l, topLeft = Offset(bx + 8 * px, top + 13 * px + j * lineH)) }
    }
}

private val shortTime = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val longTime = DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.US)

fun timeLabel(t: Long, long: Boolean): String =
    (if (long) longTime else shortTime).format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()))

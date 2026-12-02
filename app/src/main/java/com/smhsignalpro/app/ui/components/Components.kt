package com.smhsignalpro.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smhsignalpro.app.ui.theme.Smh

/**
 * The SMH Signal Pro mark: three rising bars, the tallest in blue with an up arrow.
 * [progress] 0..1 animates the bars growing in (used by the splash screen).
 */
@Composable
fun LogoMark(size: Dp, modifier: Modifier = Modifier, progress: Float = 1f, background: Boolean = true) {
    Canvas(modifier.size(size).semantics { contentDescription = "SMH Signal Pro logo" }) {
        val u = this.size.width / 100f
        if (background) drawRoundRect(Smh.panel, cornerRadius = CornerRadius(23 * u))
        val bars = listOf(Triple(24f, 64f, 18f), Triple(43.5f, 50f, 32f), Triple(63f, 34f, 48f))
        bars.forEachIndexed { i, (x, y, h) ->
            val p = ((progress * 1.6f) - i * 0.25f).coerceIn(0f, 1f)
            val hh = h * p
            val top = y + (h - hh)
            drawRoundRect(
                color = if (i == 2) Smh.blue else Color.White,
                topLeft = Offset(x * u, top * u),
                size = Size(13 * u, hh * u),
                cornerRadius = CornerRadius(3 * u),
            )
        }
        val a = ((progress - 0.7f) / 0.3f).coerceIn(0f, 1f)
        if (a > 0f) {
            val path = Path().apply { moveTo(61 * u, 26 * u); lineTo(69.5f * u, 17.5f * u); lineTo(78 * u, 26 * u) }
            drawPath(path, Smh.blue.copy(alpha = a), style = Stroke(width = 5 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun StatusChip(label: String, value: String, modifier: Modifier = Modifier, live: Boolean? = null, valueColor: Color = Smh.ink) {
    Row(
        modifier
            .background(Smh.panel, RoundedCornerShape(50))
            .border(1.dp, Smh.line, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (live != null) {
            Box(Modifier.size(7.dp).background(if (live) Smh.up else Smh.down, CircleShape))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = Smh.mute, fontSize = 12.sp)
        Spacer(Modifier.width(5.dp))
        Text(value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A row of selectable chips (single choice). */
@Composable
fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, tagPrefix: String = "choice") {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (o in options) {
            FilterChip(
                selected = o == selected,
                onClick = { onSelect(o) },
                label = { Text(label(o)) },
                modifier = Modifier.testTag("${tagPrefix}_$o"),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Smh.panel,
                    labelColor = Smh.ink,
                    selectedContainerColor = Smh.blue,
                    selectedLabelColor = Color.White,
                ),
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Smh.mute, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Smh.panel, RoundedCornerShape(14.dp))
            .border(1.dp, Smh.line, RoundedCornerShape(14.dp))
            .padding(12.dp),
    ) { content() }
}

/** Two-column list of label/value pairs. */
@Composable
fun KeyValues(rows: List<Triple<String, String, Color>>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        for ((k, v, c) in rows) {
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(k, color = Smh.mute, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Text(
                    v, color = c, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1.1f, fill = false),
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Smh.line))
        }
    }
}

/** Centered bar showing a score from -1 to +1. */
@Composable
fun ScoreBar(value: Double, modifier: Modifier = Modifier) {
    Canvas(modifier.width(90.dp).height(8.dp)) {
        drawRoundRect(Smh.panel2, cornerRadius = CornerRadius(4.dp.toPx()))
        val mid = size.width / 2
        val w = (value.coerceIn(-1.0, 1.0) * mid).toFloat()
        val color = if (value >= 0) Smh.up else Smh.down
        if (w >= 0) drawRoundRect(color, topLeft = Offset(mid, 0f), size = Size(w, size.height), cornerRadius = CornerRadius(4.dp.toPx()))
        else drawRoundRect(color, topLeft = Offset(mid + w, 0f), size = Size(-w, size.height), cornerRadius = CornerRadius(4.dp.toPx()))
        drawLine(Smh.mute, Offset(mid, -2f), Offset(mid, size.height + 2f), strokeWidth = 1f)
    }
}

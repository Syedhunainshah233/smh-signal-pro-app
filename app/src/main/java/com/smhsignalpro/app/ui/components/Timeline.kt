package com.smhsignalpro.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.core.SignalTimeline
import com.smhsignalpro.app.core.SignalTimeline.Stage
import com.smhsignalpro.app.data.Hist
import com.smhsignalpro.app.ui.theme.Smh
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Current time that updates every [periodMs], for countdowns. */
@Composable
fun rememberNow(periodMs: Long = 1_000): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) { delay(periodMs); now = System.currentTimeMillis() }
    }
    return now
}

fun stageColor(s: Stage): Color = when (s) {
    Stage.ENTER_NOW -> Smh.up
    Stage.DONT_CHASE -> Smh.amber
    Stage.ENTRY_CLOSED, Stage.FINISHED -> Smh.mute
}

/** One short line for a list or card: "Enter now · 12 min left", "Entry closed · ends 18:00". */
fun timelineLine(h: Hist, now: Long, price: Double?): String {
    val t = SignalTimeline.times(h)
    val at = SimpleDateFormat("HH:mm", Locale.US)
    return when (SignalTimeline.stage(h, now, price)) {
        Stage.ENTER_NOW -> "Enter now · ${SignalTimeline.left(t.enterUntil - now)} left"
        Stage.DONT_CHASE -> "Don't chase · price left the entry zone"
        Stage.ENTRY_CLOSED -> "Entry closed · don't enter · ends ${at.format(Date(t.endsAt))}"
        Stage.FINISHED -> "Finished"
    }
}

/**
 * Signal → entry window → end, with the current stage on top. Tells the user exactly
 * when to enter, at what price, and when not to enter any more.
 */
@Composable
fun SignalTimelineCard(h: Hist, price: Double?, modifier: Modifier = Modifier) {
    val now = rememberNow()
    val t = SignalTimeline.times(h)
    val stage = SignalTimeline.stage(h, now, price)
    val at = SimpleDateFormat("HH:mm", Locale.US)
    val c = stageColor(stage)
    Column(
        modifier.fillMaxWidth()
            .background(Smh.panel, RoundedCornerShape(14.dp))
            .border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("signalTimeline"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Trade timeline", color = Smh.ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(
                stage.label.uppercase(), color = c, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1,
                modifier = Modifier.background(c.copy(alpha = 0.14f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp).testTag("timelineStage"),
            )
        }
        Spacer(Modifier.height(10.dp))
        val enterDone = now >= t.enterUntil
        Step(at.format(Date(t.signalAt)), "Signal", "${Fmt.price(h.entry)} · ${h.iv}", Smh.mute, done = true)
        Step(
            at.format(Date(t.enterUntil)), "Enter until",
            "Only between ${Fmt.price(t.zoneLo)} and ${Fmt.price(t.zoneHi)}" + if (!enterDone && stage != Stage.FINISHED) " · ${SignalTimeline.left(t.enterUntil - now)} left" else "",
            if (stage == Stage.ENTER_NOW) Smh.up else if (stage == Stage.DONT_CHASE) Smh.amber else Smh.mute, done = enterDone,
        )
        Step(
            at.format(Date(t.endsAt)), "Trade ends",
            "Target ${Fmt.price(h.tp)} · stop ${Fmt.price(h.sl)}, or close at this time", Smh.mute, done = stage == Stage.FINISHED, last = true,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when (stage) {
                Stage.ENTER_NOW -> "Price is in the entry zone. If you trade, enter now with the target and stop above."
                Stage.DONT_CHASE -> "Price moved away from the signal price. Entering here changes the risk, so wait for it to come back into the zone or skip."
                Stage.ENTRY_CLOSED -> "The entry window has passed. Don't open a new trade on this signal. If you are already in, keep the target and stop."
                Stage.FINISHED -> "This signal is over."
            },
            color = Smh.mute, fontSize = 12.sp,
        )
    }
}

@Composable
private fun Step(time: String, title: String, sub: String, color: Color, done: Boolean, last: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(bottom = if (last) 0.dp else 8.dp)) {
        Box(Modifier.padding(top = 4.dp).size(10.dp).background(if (done) Smh.dim else color, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(time, color = Smh.ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.width(48.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (done) Smh.mute else color.takeIf { it != Smh.mute } ?: Smh.ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(sub, color = Smh.mute, fontSize = 12.sp)
        }
    }
}

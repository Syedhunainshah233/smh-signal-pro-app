package com.smhsignalpro.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.smhsignalpro.app.core.Words
import androidx.compose.ui.Modifier
import com.smhsignalpro.app.ui.components.timelineLine
import com.smhsignalpro.app.ui.components.stageColor
import com.smhsignalpro.app.ui.components.rememberNow
import com.smhsignalpro.app.core.SignalTimeline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.data.Hist
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.ui.theme.Smh
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** CSV export of the signal history (pure, unit-tested). */
object HistoryCsv {
    fun build(list: List<Hist>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder("time,coin,timeframe,call,accuracy,conviction,entry,target,stop,status,exit\n")
        for (h in list) {
            sb.append(fmt.format(Date(h.t))).append(',').append(h.symbol).append(',').append(h.iv).append(',')
                .append(Words.call(h.dir)).append(',').append(h.acc).append(',').append(h.conv).append(',')
                .append(h.entry).append(',').append(h.tp).append(',').append(h.sl).append(',')
                .append(h.status).append(',').append(h.exitP?.toString() ?: "").append('\n')
        }
        return sb.toString()
    }
}

@Composable
fun TrackScreen(g: AppGraph) {
    val history by g.scanner.history.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var confirm by rememberSaveable { mutableStateOf(false) }
    val live = g.scanner.liveStats(history)
    val timeFmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)
    val prices by g.scanner.livePrice.collectAsStateWithLifecycle()
    val now = rememberNow(5_000)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Live track record", color = Smh.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "SMH Signal Pro history")
                    putExtra(Intent.EXTRA_TEXT, HistoryCsv.build(history))
                }
                ctx.startActivity(Intent.createChooser(send, "Share history (CSV)"))
            }, enabled = history.isNotEmpty(), modifier = Modifier.testTag("share")) {
                Icon(Icons.Filled.Share, contentDescription = "Share CSV", tint = if (history.isNotEmpty()) Smh.blue2 else Smh.dim)
            }
            IconButton(onClick = { confirm = true }, enabled = history.isNotEmpty(), modifier = Modifier.testTag("clearHistory")) {
                Icon(Icons.Filled.Delete, contentDescription = "Clear history", tint = if (history.isNotEmpty()) Smh.down else Smh.dim)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("Win rate", live.winRate?.let { Fmt.fixed(it, 0) + "%" } ?: "–", Modifier.weight(1f))
            Stat("Wins", "${live.wins}/${live.closed}", Modifier.weight(1f))
            Stat("Open", "${live.open}", Modifier.weight(1f))
        }
        Text(
            "Every signal is saved here and checked against the real price until it hits the target, the stop, or expires. This is the honest live result.",
            color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyColumn(Modifier.fillMaxSize().testTag("history"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (history.isEmpty()) {
                item(key = "empty") { Text("No signals yet. They appear here as soon as the engine finds one above your accuracy target.", color = Smh.mute, fontSize = 14.sp) }
            }
            items(history, key = { "${it.t}_${it.symbol}_${it.iv}" }) { h ->
                val color = when {
                    h.isOpen -> Smh.amber
                    h.isWin -> Smh.up
                    else -> Smh.down
                }
                Row(
                    Modifier.fillMaxWidth().animateItem().background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(h.symbol.removeSuffix("USDT"), color = Smh.ink, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text(Words.call(h.dir), color = Smh.dir(h.dir), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text("${h.iv} · ${h.acc}%", color = Smh.mute, fontSize = 12.sp)
                        }
                        Text("${timeFmt.format(Date(h.t))} · entry ${Fmt.price(h.entry)} · TP ${Fmt.price(h.tp)} · SL ${Fmt.price(h.sl)}", color = Smh.mute, fontSize = 11.sp, maxLines = 2)
                        if (h.isOpen) {
                            val px = prices[h.symbol]
                            Text(timelineLine(h, now, px), color = stageColor(SignalTimeline.stage(h, now, px)), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(h.status, color = color, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear history?") },
            text = { Text("This deletes the saved track record on this phone. It cannot be undone.") },
            confirmButton = { TextButton(onClick = { g.scanner.clearHistory(); confirm = false }, modifier = Modifier.testTag("confirmClear")) { Text("Clear", color = Smh.down) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
            containerColor = Smh.panel,
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.background(Smh.panel, RoundedCornerShape(12.dp)).border(1.dp, Smh.line, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Text(label, color = Smh.mute, fontSize = 11.sp)
        Text(value, color = Smh.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

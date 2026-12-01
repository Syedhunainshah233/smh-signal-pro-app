package com.smhsignalpro.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.data.LogKind
import com.smhsignalpro.app.data.LogLine
import com.smhsignalpro.app.ui.theme.Smh
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun logColor(k: LogKind): Color = when (k) {
    LogKind.INFO -> Smh.ink
    LogKind.CPI -> Smh.amber
    LogKind.WHALE -> Smh.cyan
    LogKind.LIQ -> Smh.orange
    LogKind.BT -> Smh.violet
    LogKind.SIG -> Smh.up
    LogKind.ERR -> Smh.down
    LogKind.DIM -> Smh.mute
}

@Composable
fun LogsScreen(g: AppGraph) {
    val all by g.logs.lines.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<LogLine>>(emptyList()) }
    val source = if (paused) frozen else all
    val kind = filter?.let { f -> LogKind.entries.firstOrNull { it.name == f } }
    val lines = if (kind == null) source else source.filter { it.kind == kind }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Engine logs", color = Smh.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${all.size} lines", color = Smh.mute, fontSize = 12.sp)
            TextButton(onClick = { if (!paused) frozen = all; paused = !paused }, modifier = Modifier.testTag("pauseLogs")) {
                Text(if (paused) "Resume" else "Pause", color = Smh.blue2)
            }
            IconButton(onClick = { g.logs.clear(); frozen = emptyList() }, modifier = Modifier.testTag("clearLogs")) {
                Icon(Icons.Filled.Delete, contentDescription = "Clear logs", tint = Smh.mute)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val opts = listOf<LogKind?>(null) + LogKind.entries
            for (k in opts) {
                FilterChip(
                    selected = kind == k,
                    onClick = { filter = k?.name },
                    label = { Text(k?.label ?: "All", fontSize = 12.sp) },
                    modifier = Modifier.testTag("log_${k?.name ?: "ALL"}"),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Smh.blue, selectedLabelColor = Color.White, labelColor = Smh.mute),
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize().testTag("logList"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (lines.isEmpty()) item(key = "empty") { Text("Nothing logged yet.", color = Smh.mute) }
            items(lines, key = { it.id }) { l ->
                Row(Modifier.animateItem()) {
                    Text(fmt.format(Date(l.time)), color = Smh.dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(end = 8.dp))
                    Text(l.text, color = logColor(l.kind), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

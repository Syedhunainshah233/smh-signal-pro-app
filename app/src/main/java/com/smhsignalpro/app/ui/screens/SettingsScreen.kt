package com.smhsignalpro.app.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smhsignalpro.app.AppGraph
import com.smhsignalpro.app.BuildConfig
import com.smhsignalpro.app.Notifier
import com.smhsignalpro.app.data.Settings
import com.smhsignalpro.app.engine.Plan
import com.smhsignalpro.app.ui.components.ChoiceRow
import com.smhsignalpro.app.ui.components.SectionTitle
import com.smhsignalpro.app.ui.theme.Smh

const val SITE = "https://syedhunainshah233.github.io/smh-signal-pro-policy/"

@Composable
fun SettingsScreen(g: AppGraph) {
    val s by g.scanner.settings.collectAsStateWithLifecycle()
    val privacyRequired by g.ads.privacyOptionsRequired.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val activity = LocalActivity.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        g.scanner.update { it.copy(alerts = granted) }
    }
    fun open(url: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } catch (_: Exception) { }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("Settings", color = Smh.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))

        SectionTitle("Coins to scan (by 24h volume)")
        ChoiceRow(Settings.TOP_N, s.topN, { "Top $it" }, { n -> g.scanner.update { it.copy(topN = n) } }, tagPrefix = "TopN")

        SectionTitle("Signal only at backtest accuracy")
        Row(Modifier.fillMaxWidth()) {
            ChoiceRow(Settings.MIN_ACC.take(4), s.minAcc, { "$it%+" }, { a -> g.scanner.update { it.copy(minAcc = a) } }, tagPrefix = "MinAcc")
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            ChoiceRow(Settings.MIN_ACC.drop(4), s.minAcc, { "$it%+" }, { a -> g.scanner.update { it.copy(minAcc = a) } }, tagPrefix = "MinAcc")
        }
        Text("A higher target means fewer signals. All coins stay listed either way.", color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

        SectionTitle("Trade plan")
        ChoiceRow(Plan.entries.toList(), s.plan, { it.title }, { p -> g.scanner.update { it.copy(plan = p) } }, tagPrefix = "Plan")
        Text("Target ${s.plan.tp} ATR, stop ${s.plan.sl} ATR. Changing it re-runs the backtests.", color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

        SectionTitle("Engine")
        Toggle("Auto-scan", "Rescan the market on every timeframe tick", s.autoScan, "autoScan") { v -> g.scanner.update { it.copy(autoScan = v) } }
        Toggle("Live streams", "Whale trades, liquidations and on-chain BTC in real time", s.liveStreams, "liveStreams") { v -> g.scanner.update { it.copy(liveStreams = v) } }
        Toggle("Signal alerts", "Notify me when a new UP or DOWN signal appears", s.alerts, "alerts") { v ->
            if (v && Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(ctx)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else g.scanner.update { it.copy(alerts = v) }
        }

        SectionTitle("About")
        if (privacyRequired && activity != null) {
            TextButton(onClick = { g.ads.showPrivacyOptions(activity) }, modifier = Modifier.testTag("privacyOptions")) { Text("Ad privacy choices", color = Smh.blue2) }
        }
        TextButton(onClick = { open(SITE + "privacy.html") }) { Text("Privacy policy", color = Smh.blue2) }
        TextButton(onClick = { open(SITE + "terms.html") }) { Text("Terms of use", color = Smh.blue2) }
        TextButton(onClick = { open(SITE + "disclaimer.html") }) { Text("Risk disclaimer", color = Smh.blue2) }
        TextButton(onClick = { open("mailto:syedhunainshah120@gmail.com") }) { Text("Contact support", color = Smh.blue2) }
        TextButton(onClick = { open("https://www.tradingview.com/") }) { Text("Charts by TradingView Lightweight Charts™", color = Smh.blue2) }
        HorizontalDivider(color = Smh.line, modifier = Modifier.padding(vertical = 10.dp))
        Text(
            "SMH Signal Pro ${BuildConfig.VERSION_NAME} · free with ads. Market data from Binance public APIs, CPI from the US BLS, sentiment from alternative.me, on-chain from blockchain.info. Pro chart: TradingView Lightweight Charts™, Copyright (c) 2026 TradingView, Inc., Apache License 2.0. Paper trading uses virtual money. Signals are estimates, not financial advice.",
            color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun Toggle(title: String, sub: String, value: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Smh.ink, fontSize = 15.sp)
            Text(sub, color = Smh.mute, fontSize = 12.sp)
        }
        Switch(
            checked = value, onCheckedChange = onChange, modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(checkedTrackColor = Smh.blue, checkedThumbColor = Smh.ink),
        )
    }
}

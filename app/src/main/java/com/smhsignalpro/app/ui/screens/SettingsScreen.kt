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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import com.smhsignalpro.app.ui.components.Segmented
import com.smhsignalpro.app.ui.components.Dimens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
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
import com.smhsignalpro.app.engine.SignalMode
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.screen)) {
        Text("Settings", color = Smh.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.height(52.dp).wrapContentHeight())

        SectionTitle("Coins to scan (by 24h volume)")
        Segmented(Settings.TOP_N, s.topN, { "Top $it" }, { n -> g.scanner.update { it.copy(topN = n) } }, Modifier.fillMaxWidth(), tagPrefix = "TopN", height = 48.dp)

        SectionTitle("Signal only at backtest accuracy")
        Segmented(Settings.MIN_ACC.take(4), s.minAcc, { "$it%+" }, { a -> g.scanner.update { it.copy(minAcc = a) } }, Modifier.fillMaxWidth(), tagPrefix = "MinAcc", height = 48.dp)
        Segmented(Settings.MIN_ACC.drop(4), s.minAcc, { "$it%+" }, { a -> g.scanner.update { it.copy(minAcc = a) } }, Modifier.fillMaxWidth().padding(top = Dimens.gap), tagPrefix = "MinAcc", height = 48.dp)
        Text("A higher target means fewer signals. All coins stay listed either way.", color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

        SectionTitle("Signal filter")
        Segmented(SignalMode.entries.toList(), s.mode, { it.title }, { m -> g.scanner.update { it.copy(mode = m) } }, Modifier.fillMaxWidth(), tagPrefix = "Mode", height = 48.dp)
        Text(
            when (s.mode) {
                SignalMode.STRICT -> "Strict: every check, including Deflated Sharpe, never against BTC's trend, and only when most coins move the same way. Very few signals, too few in our tests to judge reliably."
                SignalMode.STANDARD -> "Standard: all checks except Deflated Sharpe, never against BTC's trend, and only when most coins move the same way. More signals; in our latest test on past data it made a small profit, but nothing is guaranteed."
                SignalMode.CLASSIC -> "Classic: the original v1.0 rules. Most signals, but in our test it lost money. Use with care."
            },
            color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
        )

        SectionTitle("Trade plan")
        Segmented(Plan.entries.toList(), s.plan, { it.title }, { p -> g.scanner.update { it.copy(plan = p) } }, Modifier.fillMaxWidth(), tagPrefix = "Plan", height = 48.dp)
        Text("Target ${s.plan.tp} ATR, stop ${s.plan.sl} ATR. Changing it re-runs the backtests.", color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

        SectionTitle("Engine")
        Toggle("Auto-scan", "Rescan the market on every timeframe tick", s.autoScan, "autoScan") { v -> g.scanner.update { it.copy(autoScan = v) } }
        Toggle("Live streams", "Whale trades, liquidations and on-chain BTC in real time", s.liveStreams, "liveStreams") { v -> g.scanner.update { it.copy(liveStreams = v) } }
        Toggle("Signal sound", "Ring when a new bullish or bearish signal appears while the app is open", s.sound, "sound") { v -> g.scanner.update { it.copy(sound = v) } }
        Toggle("Signal alerts", "Notify me when a new bullish or bearish signal appears", s.alerts, "alerts") { v ->
            if (v && Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(ctx)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else g.scanner.update { it.copy(alerts = v) }
        }

        SectionTitle("About")
        if (privacyRequired && activity != null) {
            LinkRow("Ad privacy choices", Modifier.testTag("privacyOptions")) { g.ads.showPrivacyOptions(activity) }
        }
        LinkRow("Privacy policy") { open(SITE + "privacy.html") }
        LinkRow("Terms of use") { open(SITE + "terms.html") }
        LinkRow("Risk disclaimer") { open(SITE + "disclaimer.html") }
        LinkRow("Contact support") { open("mailto:syedhunainshah120@gmail.com") }
        LinkRow("Charts by TradingView Lightweight Charts™") { open("https://www.tradingview.com/") }
        HorizontalDivider(color = Smh.line, modifier = Modifier.padding(vertical = 10.dp))
        Text(
            "SMH Signal Pro ${BuildConfig.VERSION_NAME} · free with ads. Market data from Binance public APIs, CPI from the US BLS, sentiment from alternative.me, on-chain from blockchain.info. Pro chart: TradingView Lightweight Charts™, Copyright (c) 2026 TradingView, Inc., Apache License 2.0. Paper trading uses virtual money. Signals are estimates, not financial advice.",
            color = Smh.mute, fontSize = 12.sp, modifier = Modifier.padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun LinkRow(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick).then(modifier), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Smh.blue2, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("›", color = Smh.mute, fontSize = 20.sp)
    }
}

@Composable
private fun Toggle(title: String, sub: String, value: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Dimens.gap)) {
            Text(title, color = Smh.ink, fontSize = 15.sp)
            Text(sub, color = Smh.mute, fontSize = 12.sp)
        }
        Switch(
            checked = value, onCheckedChange = onChange, modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(checkedTrackColor = Smh.blue, checkedThumbColor = Smh.ink, uncheckedThumbColor = Smh.mute, uncheckedTrackColor = Smh.panel2, uncheckedBorderColor = Smh.line),
        )
    }
}

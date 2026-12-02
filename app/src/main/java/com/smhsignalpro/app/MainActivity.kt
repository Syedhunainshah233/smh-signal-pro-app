package com.smhsignalpro.app

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smhsignalpro.app.ui.components.LogoMark
import com.smhsignalpro.app.ui.screens.CoinScreen
import com.smhsignalpro.app.ui.screens.HomeScreen
import com.smhsignalpro.app.ui.screens.LogsScreen
import com.smhsignalpro.app.ui.screens.PaperScreen
import com.smhsignalpro.app.ui.screens.ProChartScreen
import com.smhsignalpro.app.ui.screens.SettingsScreen
import com.smhsignalpro.app.ui.screens.TrackScreen
import com.smhsignalpro.app.ui.theme.Smh
import com.smhsignalpro.app.ui.theme.SmhTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle

class MainActivity : ComponentActivity() {

    private val pendingSymbol = mutableStateOf<String?>(null)
    private var stoppedAt = 0L
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val g = graph
        g.scanner.start()
        pendingSymbol.value = intent?.getStringExtra(EXTRA_SYMBOL)

        val consentDone = mutableStateOf(false)
        g.ads.gatherConsent(this) { consentDone.value = true }

        setContent {
            SmhTheme {
                var splash by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    val t0 = SystemClock.elapsedRealtime()
                    // Wait for the intro animation and the consent check (max 6 s), then the app-open ad if one is ready.
                    while (SystemClock.elapsedRealtime() - t0 < 1600 || (!consentDone.value && SystemClock.elapsedRealtime() - t0 < 6000)) delay(100)
                    if (g.ads.ready.value) {
                        val waitUntil = SystemClock.elapsedRealtime() + 2500
                        while (!g.ads.appOpenReady() && SystemClock.elapsedRealtime() < waitUntil) delay(100)
                        // Show the ad only once this screen is really in front, otherwise the app can end up above the ad.
                        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                        g.ads.showAppOpen(this@MainActivity) { splash = false }
                    } else {
                        splash = false
                    }
                }
                Box(Modifier.fillMaxSize().background(Smh.bg)) {
                    AppRoot(pendingSymbol.value) { pendingSymbol.value = null }
                    AnimatedVisibility(visible = splash, enter = fadeIn(), exit = fadeOut(tween(450))) { IntroSplash() }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_SYMBOL)?.let { pendingSymbol.value = it }
    }

    override fun onResume() {
        super.onResume()
        // App-open ad when returning after at least 30 s away (not on the very first start), once we are in front.
        if (started && stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > 30_000) {
            stoppedAt = 0
            graph.ads.showAppOpen(this) {}
        }
        started = true
    }

    override fun onStop() {
        super.onStop()
        // Ignore stops caused by our own full-screen ads (the ad activity covers this one).
        if (!graph.ads.isShowingFullScreen) stoppedAt = SystemClock.elapsedRealtime()
    }

    companion object {
        const val EXTRA_SYMBOL = "symbol"
    }
}

@Composable
private fun IntroSplash() {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(1300, easing = FastOutSlowInEasing)) }
    Box(Modifier.fillMaxSize().background(Smh.bg).testTag("splash"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LogoMark(120.dp, progress = p.value)
            Spacer(Modifier.height(22.dp))
            Row(Modifier.alpha(((p.value - .45f) / .55f).coerceIn(0f, 1f)), verticalAlignment = Alignment.Bottom) {
                Text("SMH", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text("Signal", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                Text("Pro", color = Smh.blue2, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Text("Crypto signals, 100% free", color = Smh.mute, fontSize = 14.sp, modifier = Modifier.alpha(((p.value - .7f) / .3f).coerceIn(0f, 1f)))
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

/** Bottom navigation with a round highlight that never touches the screen edges. */
@Composable
private fun BottomBar(route: String?, onSelect: (Tab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Smh.panel).navigationBarsPadding().height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (t in TABS) {
            val on = route == t.route
            val bg by androidx.compose.animation.animateColorAsState(if (on) Smh.blue else Color.Transparent, androidx.compose.animation.core.tween(200), label = "tab")
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(bounded = false, radius = 28.dp),
                ) { onSelect(t) }.testTag("tab_${t.route}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(36.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(t.icon, contentDescription = t.label, tint = if (on) Color.White else Smh.mute, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.height(2.dp))
                Text(t.label, fontSize = 11.sp, color = if (on) Smh.ink else Smh.mute, maxLines = 1, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

private val TABS = listOf(
    Tab("home", "Signals", Icons.Filled.Home),
    Tab("paper", "Paper", Icons.Filled.ShoppingCart),
    Tab("track", "Track", Icons.AutoMirrored.Filled.List),
    Tab("logs", "Logs", Icons.Filled.Info),
    Tab("settings", "Settings", Icons.Filled.Settings),
)

@Composable
private fun AppRoot(pendingSymbol: String?, consumed: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val g = LocalContext.current.graph
    val activity = LocalActivity.current

    LaunchedEffect(pendingSymbol) {
        if (pendingSymbol != null) { openCoin(nav, pendingSymbol); consumed() }
    }

    Scaffold(
        containerColor = Smh.bg,
        bottomBar = {
            if (route in TABS.map { it.route }) {
                BottomBar(route) { t ->
                    if (route != t.route) {
                        g.ads.onUserAction(activity)
                        nav.navigate(t.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
                    }
                }
            }
        },
    ) { pad ->
        NavHost(
            navController = nav,
            startDestination = "home",
            modifier = Modifier.padding(pad),
            enterTransition = { fadeIn(tween(220)) },
            exitTransition = { fadeOut(tween(180)) },
        ) {
            composable("home") {
                HomeScreen(g, onOpen = { s -> g.ads.onUserAction(activity); openCoin(nav, s) })
            }
            composable(
                "coin/{symbol}",
                arguments = listOf(navArgument("symbol") { type = NavType.StringType }),
                enterTransition = { slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260)) },
                popExitTransition = { slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(220)) },
            ) { back ->
                val symbol = back.arguments?.getString("symbol") ?: return@composable
                CoinScreen(g, symbol, onBack = { nav.popBackStack() }, onOpenPro = { s -> g.ads.onUserAction(activity); nav.navigate("pro/$s") { launchSingleTop = true } })
            }
            composable(
                "pro/{symbol}",
                arguments = listOf(navArgument("symbol") { type = NavType.StringType }),
                enterTransition = { slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260)) },
                popExitTransition = { slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(220)) },
            ) { back ->
                val symbol = back.arguments?.getString("symbol") ?: return@composable
                ProChartScreen(g, symbol, onBack = { nav.popBackStack() })
            }
            composable("paper") { PaperScreen(g, onOpenPro = { s -> g.ads.onUserAction(activity); nav.navigate("pro/$s") { launchSingleTop = true } }) }
            composable("track") { TrackScreen(g) }
            composable("logs") { LogsScreen(g) }
            composable("settings") { SettingsScreen(g) }
        }
    }
}

private fun openCoin(nav: NavHostController, symbol: String) {
    nav.navigate("coin/$symbol") { launchSingleTop = true }
}

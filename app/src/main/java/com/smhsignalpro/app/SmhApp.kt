package com.smhsignalpro.app

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.smhsignalpro.app.ads.Ads
import com.smhsignalpro.app.core.Scanner
import com.smhsignalpro.app.data.Api
import com.smhsignalpro.app.data.Hist
import com.smhsignalpro.app.data.Logs
import com.smhsignalpro.app.data.Net
import com.smhsignalpro.app.data.PaperBook
import com.smhsignalpro.app.data.PrefsKeyValue
import com.smhsignalpro.app.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Application: owns the long-lived engine, ads and storage. */
class SmhApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        Notifier.createChannel(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = graph.scanner.setForeground(true)
            override fun onStop(owner: LifecycleOwner) = graph.scanner.setForeground(false)
        })
    }
}

class AppGraph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val logs = Logs()
    val net = Net()
    val store = Store(PrefsKeyValue(app))
    val ads = Ads(app, scope, logs)
    val api = Api(net)
    val paper = PaperBook(store.kv)
    val scanner = Scanner(api, net.client, store, logs, scope, onNewSignal = { Notifier.signal(app, it) }, paper = paper, onSignalInApp = { SignalSound.play(app) })
}

/** Short ring for a new signal while the app is open (uses the phone's notification sound). */
object SignalSound {
    private var last = 0L
    /** Times the sound was triggered (read by UI tests). */
    @Volatile var plays = 0
        private set

    fun play(context: Context) {
        val now = System.currentTimeMillis()
        if (now - last < 4_000) return // several signals at once: ring once
        last = now
        plays++
        try {
            val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION) ?: return
            android.media.RingtoneManager.getRingtone(context, uri)?.play()
        } catch (e: RuntimeException) {
            return
        }
    }
}

val Context.graph: AppGraph get() = (applicationContext as SmhApp).graph

object Notifier {
    private const val CHANNEL = "signals"

    fun createChannel(context: Context) {
        val ch = NotificationChannel(CHANNEL, context.getString(R.string.channel_signals), NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = context.getString(R.string.channel_signals_desc)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun signal(context: Context, h: Hist) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(MainActivity.EXTRA_SYMBOL, h.symbol),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("${h.symbol.removeSuffix("USDT")} ${com.smhsignalpro.app.core.Words.call(h.dir)}")
            .setContentText("Enter by ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(com.smhsignalpro.app.core.SignalTimeline.times(h).enterUntil))} near ${com.smhsignalpro.app.engine.Fmt.price(h.entry)} · backtest ${h.acc}% · ${h.iv}")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(h.symbol.hashCode(), n)
        } catch (e: SecurityException) {
            return
        }
    }
}

package com.smhsignalpro.app.data

import android.content.Context
import com.smhsignalpro.app.engine.Plan
import com.smhsignalpro.app.engine.SignalMode
import org.json.JSONArray
import org.json.JSONObject

/** Tiny key-value abstraction so storage logic is testable without Android. */
interface KeyValue {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

class PrefsKeyValue(context: Context) : KeyValue {
    private val prefs = context.getSharedPreferences("smh_signal_pro", Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

class MemoryKeyValue : KeyValue {
    private val map = HashMap<String, String>()
    override fun get(key: String): String? = map[key]
    override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
}

data class Settings(
    val iv: String = "15m",
    val topN: Int = 40,
    val minAcc: Int = 60,
    val plan: Plan = Plan.BALANCED,
    val autoScan: Boolean = true,
    val alerts: Boolean = false,
    val liveStreams: Boolean = true,
    val capital: Double = 1000.0,
    val riskPct: Double = 1.0,
    /** Open a paper trade automatically for every new signal (v1.2). */
    val autoPaper: Boolean = false,
    /** Signal filter strictness (v1.2.2). */
    val mode: SignalMode = SignalMode.STRICT,
    /** Play a sound for a new signal while the app is open. */
    val sound: Boolean = true,
) {
    fun toJson(): String = JSONObject()
        .put("iv", iv).put("topN", topN).put("minAcc", minAcc).put("plan", plan.key)
        .put("autoScan", autoScan).put("alerts", alerts).put("liveStreams", liveStreams)
        .put("capital", capital).put("riskPct", riskPct).put("autoPaper", autoPaper).put("mode", mode.key).put("sound", sound).toString()

    companion object {
        val TIMEFRAMES = listOf("1m", "5m", "15m", "1h", "4h")
        val TOP_N = listOf(20, 40, 80)
        val MIN_ACC = listOf(55, 60, 65, 70, 75, 80, 85, 90)

        fun fromJson(s: String?): Settings {
            if (s.isNullOrBlank()) return Settings()
            return try {
                val o = JSONObject(s)
                val d = Settings()
                Settings(
                    iv = o.optString("iv", d.iv).takeIf { it in TIMEFRAMES } ?: d.iv,
                    topN = o.optInt("topN", d.topN).takeIf { it in TOP_N } ?: d.topN,
                    minAcc = o.optInt("minAcc", d.minAcc).takeIf { it in MIN_ACC } ?: d.minAcc,
                    plan = Plan.of(o.optString("plan", d.plan.key)),
                    autoScan = o.optBoolean("autoScan", d.autoScan),
                    alerts = o.optBoolean("alerts", d.alerts),
                    liveStreams = o.optBoolean("liveStreams", d.liveStreams),
                    capital = o.optDouble("capital", d.capital).takeIf { it.isFinite() && it > 0 } ?: d.capital,
                    riskPct = o.optDouble("riskPct", d.riskPct).takeIf { it.isFinite() && it > 0 && it <= 10 } ?: d.riskPct,
                    autoPaper = o.optBoolean("autoPaper", d.autoPaper),
                    mode = SignalMode.of(o.optString("mode", d.mode.key)),
                    sound = o.optBoolean("sound", d.sound),
                )
            } catch (e: org.json.JSONException) {
                Settings()
            }
        }
    }
}

/** One recorded signal, followed to target, stop or expiry. */
data class Hist(
    val t: Long,
    val symbol: String,
    val dir: String,
    val acc: Int,
    val conv: Int,
    val entry: Double,
    val tp: Double,
    val sl: Double,
    val exp: Long,
    val iv: String,
    val plan: String,
    val status: String = "OPEN",
    val exitP: Double? = null,
    val exitT: Long? = null,
) {
    val isOpen: Boolean get() = status == "OPEN"
    val isWin: Boolean get() = status.contains("WIN")

    fun toJson(): JSONObject = JSONObject()
        .put("t", t).put("s", symbol).put("dir", dir).put("acc", acc).put("conv", conv)
        .put("entry", entry).put("tp", tp).put("sl", sl).put("exp", exp).put("iv", iv).put("plan", plan)
        .put("status", status).apply { exitP?.let { put("exitP", it) }; exitT?.let { put("exitT", it) } }

    companion object {
        fun fromJson(o: JSONObject): Hist = Hist(
            t = o.getLong("t"), symbol = o.getString("s"), dir = o.getString("dir"), acc = o.getInt("acc"), conv = o.optInt("conv"),
            entry = o.getDouble("entry"), tp = o.getDouble("tp"), sl = o.getDouble("sl"), exp = o.getLong("exp"),
            iv = o.optString("iv", "15m"), plan = o.optString("plan", "bal"), status = o.optString("status", "OPEN"),
            exitP = if (o.has("exitP")) o.getDouble("exitP") else null, exitT = if (o.has("exitT")) o.getLong("exitT") else null,
        )
    }
}

data class CpiCache(val json: String, val at: Long)

class Store(val kv: KeyValue) {
    /** Chart drawings per coin (JSON array written by the Pro chart). */
    fun loadDrawings(symbol: String): String = kv.get("draw.$symbol") ?: "[]"
    fun saveDrawings(symbol: String, json: String) = kv.put("draw.$symbol", if (json == "[]") null else json)

    fun loadSettings(): Settings = Settings.fromJson(kv.get("settings"))
    fun saveSettings(s: Settings) = kv.put("settings", s.toJson())

    fun loadHistory(): List<Hist> = try {
        val a = JSONArray(kv.get("history") ?: "[]")
        (0 until a.length()).mapNotNull { i -> runCatching { Hist.fromJson(a.getJSONObject(i)) }.getOrNull() }
    } catch (e: org.json.JSONException) {
        emptyList()
    }

    fun saveHistory(h: List<Hist>) {
        val a = JSONArray()
        for (x in h) a.put(x.toJson())
        kv.put("history", a.toString())
    }

    fun loadCpi(): CpiCache? {
        val s = kv.get("cpi") ?: return null
        return try { JSONObject(s).let { CpiCache(it.getString("json"), it.getLong("at")) } } catch (e: org.json.JSONException) { null }
    }

    fun saveCpi(json: String, at: Long) = kv.put("cpi", JSONObject().put("json", json).put("at", at).toString())

    var firstRunDone: Boolean
        get() = kv.get("firstRun") == "1"
        set(v) = kv.put("firstRun", if (v) "1" else null)
}

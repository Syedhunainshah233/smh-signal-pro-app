package com.smhsignalpro.app.data

import com.smhsignalpro.app.engine.Candle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One open paper position. side = 1 long, -1 short. usd = margin locked (no leverage). */
data class PaperPosition(
    val id: Long,
    val symbol: String,
    val side: Int,
    val usd: Double,
    val qty: Double,
    val entry: Double,
    val sl: Double?,
    val tp: Double?,
    val openedAt: Long,
    val source: String,
    val feeOpen: Double,
) {
    fun pnlAt(price: Double): Double = side * (price - entry) * qty
}

/** A closed paper trade. pnl is after both fees. */
data class PaperTrade(val pos: PaperPosition, val exit: Double, val closedAt: Long, val reason: String, val pnl: Double) {
    val win: Boolean get() = pnl > 0
}

data class PaperAccount(
    val start: Double = Paper.DEFAULT_START,
    val cash: Double = Paper.DEFAULT_START,
    val open: List<PaperPosition> = emptyList(),
    val history: List<PaperTrade> = emptyList(),
    val nextId: Long = 1,
)

data class PaperStats(
    val equity: Double,
    val openPnl: Double,
    val realized: Double,
    val closed: Int,
    val wins: Int,
    val losses: Int,
    val winRate: Double?,
    val profitFactor: Double?,
    val best: Double?,
    val worst: Double?,
    val returnPct: Double,
)

/** Pure paper-trading rules: Binance-like 0.1% taker fee per side, no leverage, SL checked before TP. */
object Paper {
    const val FEE = 0.001
    const val DEFAULT_START = 10_000.0
    const val MAX_HISTORY = 500
    val STARTS = listOf(1_000.0, 10_000.0, 100_000.0)

    sealed interface Result {
        data class Ok(val account: PaperAccount, val position: PaperPosition) : Result
        data class Error(val message: String) : Result
    }

    fun open(a: PaperAccount, symbol: String, side: Int, usd: Double, price: Double, sl: Double?, tp: Double?, now: Long, source: String): Result {
        if (side != 1 && side != -1) return Result.Error("Invalid side")
        if (!(price > 0) || !price.isFinite()) return Result.Error("No live price yet")
        if (!(usd > 0) || !usd.isFinite()) return Result.Error("Enter an amount above 0")
        val fee = usd * FEE
        if (usd + fee > a.cash + 1e-9) return Result.Error("Not enough paper balance (available ${"%.2f".format(java.util.Locale.US, a.cash)})")
        if (sl != null && (sl <= 0 || (side == 1 && sl >= price) || (side == -1 && sl <= price))) return Result.Error("Stop loss must be ${if (side == 1) "below" else "above"} the entry price")
        if (tp != null && (tp <= 0 || (side == 1 && tp <= price) || (side == -1 && tp >= price))) return Result.Error("Take profit must be ${if (side == 1) "above" else "below"} the entry price")
        val p = PaperPosition(a.nextId, symbol, side, usd, usd / price, price, sl, tp, now, source, fee)
        return Result.Ok(a.copy(cash = a.cash - usd - fee, open = a.open + p, nextId = a.nextId + 1), p)
    }

    fun close(a: PaperAccount, id: Long, price: Double, now: Long, reason: String): PaperAccount {
        val p = a.open.firstOrNull { it.id == id } ?: return a
        if (!(price > 0)) return a
        val feeClose = p.qty * price * FEE
        val gross = p.pnlAt(price)
        val t = PaperTrade(p, price, now, reason, gross - p.feeOpen - feeClose)
        return a.copy(
            cash = a.cash + p.usd + gross - feeClose,
            open = a.open.filter { it.id != id },
            history = (listOf(t) + a.history).take(MAX_HISTORY),
        )
    }

    /** Closes positions whose stop or target was reached by a live price. */
    fun onPrices(a: PaperAccount, prices: Map<String, Double>, now: Long): PaperAccount {
        var acc = a
        for (p in a.open) {
            val px = prices[p.symbol] ?: continue
            val hitSl = p.sl != null && (if (p.side == 1) px <= p.sl else px >= p.sl)
            val hitTp = p.tp != null && (if (p.side == 1) px >= p.tp else px <= p.tp)
            if (hitSl) acc = close(acc, p.id, p.sl!!, now, "SL")
            else if (hitTp) acc = close(acc, p.id, p.tp!!, now, "TP")
        }
        return acc
    }

    /** Catches stops/targets hit by wicks while the app was not watching (candle closed after the entry). Stop first if both. */
    fun onCandles(a: PaperAccount, symbol: String, candles: List<Candle>, candleMs: Long): PaperAccount {
        var acc = a
        for (p in a.open.filter { it.symbol == symbol }) {
            for (k in candles) {
                if (k.t < p.openedAt) continue
                val closeTime = k.t + candleMs
                val hitSl = p.sl != null && (if (p.side == 1) k.l <= p.sl else k.h >= p.sl)
                val hitTp = p.tp != null && (if (p.side == 1) k.h >= p.tp else k.l <= p.tp)
                if (hitSl) { acc = close(acc, p.id, p.sl!!, closeTime, "SL"); break }
                if (hitTp) { acc = close(acc, p.id, p.tp!!, closeTime, "TP"); break }
            }
        }
        return acc
    }

    fun stats(a: PaperAccount, prices: Map<String, Double>): PaperStats {
        var openPnl = 0.0
        var locked = 0.0
        for (p in a.open) { locked += p.usd; openPnl += prices[p.symbol]?.let { p.pnlAt(it) } ?: 0.0 }
        val h = a.history
        val wins = h.count { it.win }
        var gw = 0.0; var gl = 0.0
        for (t in h) if (t.pnl > 0) gw += t.pnl else gl -= t.pnl
        val equity = a.cash + locked + openPnl
        return PaperStats(
            equity = equity, openPnl = openPnl, realized = h.sumOf { it.pnl }, closed = h.size, wins = wins, losses = h.size - wins,
            winRate = if (h.isEmpty()) null else wins * 100.0 / h.size,
            profitFactor = if (gl > 0) gw / gl else if (gw > 0) Double.POSITIVE_INFINITY else null,
            best = h.maxOfOrNull { it.pnl }, worst = h.minOfOrNull { it.pnl },
            returnPct = (equity / a.start - 1) * 100,
        )
    }

    /** Position size so that hitting the stop loses [riskPct]% of equity, capped by available cash. */
    fun sizeForRisk(equity: Double, cash: Double, riskPct: Double, entry: Double, sl: Double): Double {
        val dist = Math.abs(entry - sl) / entry
        if (dist <= 0) return 0.0
        val usd = equity * riskPct / 100 / dist
        return minOf(usd, cash / (1 + FEE)).coerceAtLeast(0.0)
    }

    // ---------------------------------------------------------------- JSON

    private fun JSONObject.optD(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null

    private fun posJson(p: PaperPosition) = JSONObject().put("id", p.id).put("s", p.symbol).put("side", p.side).put("usd", p.usd).put("qty", p.qty)
        .put("e", p.entry).put("sl", p.sl ?: JSONObject.NULL).put("tp", p.tp ?: JSONObject.NULL).put("at", p.openedAt).put("src", p.source).put("fee", p.feeOpen)

    private fun posOf(o: JSONObject) = PaperPosition(o.getLong("id"), o.getString("s"), o.getInt("side"), o.getDouble("usd"), o.getDouble("qty"), o.getDouble("e"), o.optD("sl"), o.optD("tp"), o.getLong("at"), o.optString("src", "manual"), o.optDouble("fee", 0.0))

    fun toJson(a: PaperAccount): String {
        val open = JSONArray(); for (p in a.open) open.put(posJson(p))
        val hist = JSONArray(); for (t in a.history) hist.put(JSONObject().put("p", posJson(t.pos)).put("x", t.exit).put("at", t.closedAt).put("why", t.reason).put("pnl", t.pnl))
        return JSONObject().put("start", a.start).put("cash", a.cash).put("next", a.nextId).put("open", open).put("hist", hist).toString()
    }

    fun fromJson(s: String?): PaperAccount {
        if (s.isNullOrBlank()) return PaperAccount()
        return try {
            val o = JSONObject(s)
            val open = o.getJSONArray("open"); val hist = o.getJSONArray("hist")
            PaperAccount(
                start = o.getDouble("start"), cash = o.getDouble("cash"), nextId = o.getLong("next"),
                open = List(open.length()) { posOf(open.getJSONObject(it)) },
                history = List(hist.length()) { i -> hist.getJSONObject(i).let { PaperTrade(posOf(it.getJSONObject("p")), it.getDouble("x"), it.getLong("at"), it.getString("why"), it.getDouble("pnl")) } },
            )
        } catch (e: JSONException) {
            PaperAccount()
        }
    }
}

/** Thread-safe paper account shared by the scanner and the UI, saved on every change. */
class PaperBook(private val kv: KeyValue, private val clock: () -> Long = System::currentTimeMillis) {
    private val _account = MutableStateFlow(Paper.fromJson(kv.get(KEY)))
    val account: StateFlow<PaperAccount> = _account.asStateFlow()

    @Synchronized
    private fun set(a: PaperAccount) {
        if (a == _account.value) return
        _account.value = a
        kv.put(KEY, Paper.toJson(a))
    }

    @Synchronized
    fun open(symbol: String, side: Int, usd: Double, price: Double, sl: Double?, tp: Double?, source: String): Paper.Result {
        val r = Paper.open(_account.value, symbol, side, usd, price, sl, tp, clock(), source)
        if (r is Paper.Result.Ok) set(r.account)
        return r
    }

    @Synchronized
    fun close(id: Long, price: Double) = set(Paper.close(_account.value, id, price, clock(), "Manual"))

    @Synchronized
    fun onPrices(prices: Map<String, Double>): List<PaperTrade> {
        val before = _account.value
        if (before.open.isEmpty()) return emptyList()
        val after = Paper.onPrices(before, prices, clock())
        set(after)
        val still = after.open.map { it.id }.toSet()
        val gone = before.open.map { it.id }.filter { it !in still }.toSet()
        return after.history.filter { it.pos.id in gone }
    }

    @Synchronized
    fun onCandles(symbol: String, candles: List<Candle>, candleMs: Long) {
        if (_account.value.open.none { it.symbol == symbol }) return
        set(Paper.onCandles(_account.value, symbol, candles, candleMs))
    }

    @Synchronized
    fun reset(start: Double) = set(PaperAccount(start = start, cash = start))

    fun hasOpen(symbol: String): Boolean = _account.value.open.any { it.symbol == symbol }

    companion object { const val KEY = "paper.v1" }
}

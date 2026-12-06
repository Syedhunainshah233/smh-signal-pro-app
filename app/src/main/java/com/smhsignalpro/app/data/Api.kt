package com.smhsignalpro.app.data

import com.smhsignalpro.app.engine.Candle
import com.smhsignalpro.app.engine.Js
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate

data class Ticker(
    val symbol: String,
    val last: Double,
    val changePct: Double,
    val quoteVolume: Double,
    val count: Long,
    val high: Double,
    val low: Double,
)

data class Funding(val rate: Double, val nextTime: Long)

data class FearGreed(val value: Double, val label: String, val avg7: Double)

data class CpiPoint(val date: String, val yoy: Double)

data class Cpi(val date: String, val index: Double, val yoy: Double, val mom: Double?, val prevYoy: Double?, val history: List<CpiPoint>)

/** Parsers are pure functions so they can be unit-tested with recorded responses. */
object Parse {
    private val STABLE = Regex("^(USDC|FDUSD|TUSD|USDP|DAI|BUSD|EUR|AEUR|USDE|PYUSD|XUSD|USD1|BFUSD|RLUSD|EURI|GBP|TRY|BRL)USDT$")
    private val LEVERAGED = Regex("(UP|DOWN|BULL|BEAR)USDT$")

    fun tickers(body: String): List<Ticker> {
        val a = JSONArray(body)
        val out = ArrayList<Ticker>(a.length())
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            out.add(
                Ticker(
                    symbol = o.getString("symbol"),
                    last = o.optString("lastPrice", "0").toDoubleOrNull() ?: 0.0,
                    changePct = o.optString("priceChangePercent", "0").toDoubleOrNull() ?: 0.0,
                    quoteVolume = o.optString("quoteVolume", "0").toDoubleOrNull() ?: 0.0,
                    count = o.optLong("count", 0),
                    high = o.optString("highPrice", "0").toDoubleOrNull() ?: 0.0,
                    low = o.optString("lowPrice", "0").toDoubleOrNull() ?: 0.0,
                ),
            )
        }
        return out
    }

    /** Same universe filter as the browser engine: liquid USDT pairs, no stablecoins or leveraged tokens. */
    fun universe(all: List<Ticker>, topN: Int): List<Ticker> = all
        .filter { it.symbol.endsWith("USDT") && !STABLE.matches(it.symbol) && !LEVERAGED.containsMatchIn(it.symbol) && it.quoteVolume > 0 && it.count > 0 }
        .sortedByDescending { it.quoteVolume }
        .take(topN)

    /** One kline websocket event ({"e":"kline","k":{...}}), or null when the message is not a kline. */
    fun klineEvent(body: String): Candle? = try {
        val k = JSONObject(body).optJSONObject("k")
        k?.let { Candle(it.getLong("t"), it.getString("o").toDouble(), it.getString("h").toDouble(), it.getString("l").toDouble(), it.getString("c").toDouble(), it.getString("v").toDouble(), it.getString("q").toDouble(), it.getString("V").toDouble()) }
    } catch (e: org.json.JSONException) {
        null
    } catch (e: NumberFormatException) {
        null
    }

    fun klines(body: String): List<Candle> {
        val a = JSONArray(body)
        val out = ArrayList<Candle>(a.length())
        for (i in 0 until a.length()) {
            val r = a.getJSONArray(i)
            out.add(Candle(r.getLong(0), r.getString(1).toDouble(), r.getString(2).toDouble(), r.getString(3).toDouble(), r.getString(4).toDouble(), r.getString(5).toDouble(), r.getString(7).toDouble(), r.getString(9).toDouble()))
        }
        return out
    }

    fun depth(body: String): Pair<List<Pair<Double, Double>>, List<Pair<Double, Double>>> {
        val o = JSONObject(body)
        fun side(name: String): List<Pair<Double, Double>> {
            val a = o.getJSONArray(name)
            return (0 until a.length()).map { i -> a.getJSONArray(i).let { it.getString(0).toDouble() to it.getString(1).toDouble() } }
        }
        return side("bids") to side("asks")
    }

    fun premiumIndex(body: String): Map<String, Funding> {
        val a = JSONArray(body)
        val out = HashMap<String, Funding>(a.length())
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val rate = o.optString("lastFundingRate", "").toDoubleOrNull() ?: continue
            out[o.getString("symbol")] = Funding(rate, o.optLong("nextFundingTime", 0))
        }
        return out
    }

    /** Open-interest change over the window and the latest value (USD). */
    fun openInterest(body: String): Pair<Double, Double>? {
        val a = JSONArray(body)
        if (a.length() < 2) return null
        val first = a.getJSONObject(0).getString("sumOpenInterest").toDouble()
        val last = a.getJSONObject(a.length() - 1)
        return (last.getString("sumOpenInterest").toDouble() / first - 1) to last.getString("sumOpenInterestValue").toDouble()
    }

    fun longShort(body: String): Double? {
        val a = JSONArray(body)
        return if (a.length() == 0) null else a.getJSONObject(0).getString("longShortRatio").toDouble()
    }

    fun takerRatio(body: String): Double? {
        val a = JSONArray(body)
        if (a.length() == 0) return null
        return Js.avg((0 until a.length()).map { a.getJSONObject(it).getString("buySellRatio").toDouble() })
    }

    fun fearGreed(body: String): FearGreed {
        val d = JSONObject(body).getJSONArray("data")
        val vals = (0 until d.length()).map { d.getJSONObject(it).getString("value").toDouble() }
        return FearGreed(vals[0], d.getJSONObject(0).getString("value_classification"), Js.avg(vals))
    }

    /** Request body for the BLS API: CPI-U all items, not seasonally adjusted and seasonally adjusted. */
    fun blsRequest(today: LocalDate): String = JSONObject()
        .put("seriesid", JSONArray(listOf("CUUR0000SA0", "CUSR0000SA0")))
        .put("startyear", (today.year - 2).toString())
        .put("endyear", today.year.toString())
        .toString()

    /** Port of fetch_cpi() from the browser engine's server.py. */
    fun cpi(body: String): Cpi {
        val j = JSONObject(body)
        if (j.optString("status") != "REQUEST_SUCCEEDED") {
            val msg = j.optJSONArray("message")?.let { m -> (0 until m.length()).joinToString("; ") { m.getString(it) } }
            throw IllegalStateException(if (msg.isNullOrBlank()) "BLS returned no data" else msg)
        }
        val series = j.getJSONObject("Results").getJSONArray("series")
        fun table(id: String): Map<Pair<Int, Int>, Double> {
            val out = HashMap<Pair<Int, Int>, Double>()
            for (i in 0 until series.length()) {
                val s = series.getJSONObject(i)
                if (s.getString("seriesID") != id) continue
                val data = s.getJSONArray("data")
                for (k in 0 until data.length()) {
                    val d = data.getJSONObject(k)
                    val period = d.getString("period")
                    if (!period.startsWith("M") || period == "M13") continue
                    val v = d.getString("value").toDoubleOrNull() ?: continue // "-" means missing
                    out[d.getString("year").toInt() to period.substring(1).toInt()] = v
                }
            }
            return out
        }
        val nsa = table("CUUR0000SA0")
        val sa = table("CUSR0000SA0")
        if (nsa.isEmpty()) throw IllegalStateException("CPI series came back empty")
        fun prev(ym: Pair<Int, Int>) = if (ym.second == 1) (ym.first - 1) to 12 else ym.first to (ym.second - 1)
        fun yoy(ym: Pair<Int, Int>): Double? {
            val a = nsa[ym] ?: return null
            val b = nsa[(ym.first - 1) to ym.second] ?: return null
            return (a / b - 1) * 100
        }
        val months = nsa.keys.sortedWith(compareByDescending<Pair<Int, Int>> { it.first }.thenByDescending { it.second })
        val latest = months.firstOrNull { yoy(it) != null } ?: throw IllegalStateException("CPI has no year-over-year data")
        val p = prev(latest)
        val mom = sa[latest]?.let { a -> sa[p]?.let { b -> (a / b - 1) * 100 } }
        val hist = ArrayList<CpiPoint>()
        var ym = latest
        repeat(12) {
            yoy(ym)?.let { hist.add(CpiPoint(label(ym), round(it, 2))) }
            ym = prev(ym)
        }
        return Cpi(
            date = label(latest), index = nsa[latest]!!, yoy = round(yoy(latest)!!, 2),
            mom = mom?.let { round(it, 3) }, prevYoy = yoy(p)?.let { round(it, 2) }, history = hist.reversed(),
        )
    }

    private fun label(ym: Pair<Int, Int>) = "%d-%02d".format(java.util.Locale.US, ym.first, ym.second)

    /** Python round(): round half to even on the binary value. */
    fun round(x: Double, digits: Int): Double =
        java.math.BigDecimal(x).setScale(digits, java.math.RoundingMode.HALF_EVEN).toDouble()

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun symbolsParam(symbols: List<String>): String = enc(JSONArray(symbols).toString())
}

/** Binance + macro endpoints used by the scanner. */
/** Joins two kline pages by open time, without duplicates (the newer copy wins). */
fun joinPages(older: List<Candle>, newer: List<Candle>): List<Candle> {
    val m = java.util.TreeMap<Long, Candle>()
    for (c in older) m[c.t] = c
    for (c in newer) m[c.t] = c
    return m.values.toList()
}

/** Binance interval like "15m", "1h", "1d", "1w" in milliseconds; 0 if unknown. */
fun intervalMs(iv: String): Long {
    val n = iv.dropLast(1).toLongOrNull() ?: return 0
    return n * when (iv.last()) { 'm' -> 60_000L; 'h' -> 3_600_000L; 'd' -> 86_400_000L; 'w' -> 604_800_000L; else -> return 0 }
}

class Api(private val net: Net) {
    suspend fun allTickers(): List<Ticker> = Parse.tickers(net.spot("/api/v3/ticker/24hr"))

    suspend fun tickers(symbols: List<String>): List<Ticker> = Parse.tickers(net.spot("/api/v3/ticker/24hr?symbols=${Parse.symbolsParam(symbols)}"))

    suspend fun klines(symbol: String, iv: String, limit: Int): List<Candle> = Parse.klines(net.spot("/api/v3/klines?symbol=$symbol&interval=$iv&limit=$limit"))

    /** Up to [total] most recent candles, paging back 1000 at a time. */
    /**
     * The last [total] candles. The first two pages (2000 candles) are fetched at the
     * same time instead of one after another, which halves the wait on first load.
     */
    suspend fun klinesHistory(symbol: String, iv: String, total: Int, now: Long = System.currentTimeMillis()): List<Candle> {
        val base = "/api/v3/klines?symbol=$symbol&interval=$iv&limit=1000"
        val ivMs = intervalMs(iv)
        var out: List<Candle> = if (total > 1000 && ivMs > 0) coroutineScope {
            // 990 candles back so the two pages overlap a little even if the clocks differ.
            val older = async { Parse.klines(net.spot("$base&endTime=${now - 990 * ivMs}")) }
            val latest = async { Parse.klines(net.spot(base)) }
            joinPages(older.await(), latest.await())
        } else Parse.klines(net.spot(base))
        while (out.size in 1 until total) {
            val older = Parse.klines(net.spot("$base&endTime=${out.first().t - 1}"))
            if (older.isEmpty()) break
            val before = out.size
            out = joinPages(older, out)
            if (older.size < 1000 || out.size == before) break
        }
        return out.takeLast(total)
    }

    suspend fun depth(symbol: String) = Parse.depth(net.spot("/api/v3/depth?symbol=$symbol&limit=100"))

    suspend fun funding(): Map<String, Funding> = Parse.premiumIndex(net.futures("/fapi/v1/premiumIndex"))

    suspend fun openInterest(symbol: String, period: String) = Parse.openInterest(net.futures("/futures/data/openInterestHist?symbol=$symbol&period=$period&limit=13"))

    suspend fun longShort(symbol: String, period: String) = Parse.longShort(net.futures("/futures/data/globalLongShortAccountRatio?symbol=$symbol&period=$period&limit=1"))

    suspend fun taker(symbol: String, period: String) = Parse.takerRatio(net.futures("/futures/data/takerlongshortRatio?symbol=$symbol&period=$period&limit=6"))

    suspend fun fearGreed(): FearGreed = Parse.fearGreed(net.get("https://api.alternative.me/fng/?limit=7"))

    suspend fun cpiRaw(today: LocalDate): String = net.postJson("https://api.bls.gov/publicAPI/v2/timeseries/data/", Parse.blsRequest(today))
}

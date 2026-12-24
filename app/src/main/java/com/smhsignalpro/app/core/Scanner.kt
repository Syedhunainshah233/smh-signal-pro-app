package com.smhsignalpro.app.core

import com.smhsignalpro.app.data.Api
import com.smhsignalpro.app.data.Cpi
import com.smhsignalpro.app.data.FearGreed
import com.smhsignalpro.app.data.Funding
import com.smhsignalpro.app.data.Hist
import com.smhsignalpro.app.data.LiveSocket
import com.smhsignalpro.app.data.LogKind
import com.smhsignalpro.app.data.Logs
import com.smhsignalpro.app.data.Paper
import com.smhsignalpro.app.data.PaperBook
import com.smhsignalpro.app.data.Parse
import com.smhsignalpro.app.data.Settings
import com.smhsignalpro.app.data.Store
import com.smhsignalpro.app.data.Ticker
import com.smhsignalpro.app.engine.Breadth
import com.smhsignalpro.app.engine.Trend
import com.smhsignalpro.app.engine.Backtest
import com.smhsignalpro.app.engine.BacktestResult
import com.smhsignalpro.app.engine.Candle
import com.smhsignalpro.app.engine.Decision
import com.smhsignalpro.app.engine.Deriv
import com.smhsignalpro.app.engine.Edge
import com.smhsignalpro.app.engine.EdgeBase
import com.smhsignalpro.app.engine.EdgeModel
import com.smhsignalpro.app.engine.FlowEdge
import com.smhsignalpro.app.engine.Gates
import com.smhsignalpro.app.engine.FactorInput
import com.smhsignalpro.app.engine.Factors
import com.smhsignalpro.app.engine.Flow
import com.smhsignalpro.app.engine.Fmt
import com.smhsignalpro.app.engine.Ind
import com.smhsignalpro.app.engine.Indicators
import com.smhsignalpro.app.engine.Js
import com.smhsignalpro.app.engine.LiqFlow
import com.smhsignalpro.app.engine.Model
import com.smhsignalpro.app.engine.PatternResult
import com.smhsignalpro.app.engine.Patterns
import com.smhsignalpro.app.engine.Regime
import com.smhsignalpro.app.engine.Rules
import com.smhsignalpro.app.engine.Simulation
import com.smhsignalpro.app.engine.SystemRng
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** Everything the UI needs about one coin, frozen at the last rescore. */
data class CoinView(
    val symbol: String,
    val candles: List<Candle>,
    val ind: Ind,
    val tick: Ticker?,
    val reg: Regime,
    val weights: Map<String, Double>,
    val factors: Factors,
    val score: Double,
    val upP: Double,
    val decision: Decision,
    val pattern: PatternResult,
    val bt: BacktestResult?,
    val book: Model.Book?,
    val htf: Double?,
    val deriv: Deriv?,
    val funding: Funding?,
    val whale: Flow,
    val liq: LiqFlow,
    /** v1.1 checks for the call's direction (or the score's side when there is no call). */
    val edge: Edge? = null,
    val flow: FlowEdge? = null,
    /** Per-candle volatility for simulations: GARCH forecast when available. */
    val simVol: Double = ind.vol,
    /** Risk warnings; any flag blocks signals for the coin. */
    val risk: List<Risk.Flag> = emptyList(),
    /** True while the first scan is still running and this coin is not fully checked. */
    val checking: Boolean = false,
) {
    val base: String get() = symbol.removeSuffix("USDT")
    val isSignal: Boolean get() = decision.dir != null
    val rate: Double? get() = decision.cal?.wr
}

data class Macro(val cpi: Cpi? = null, val cpiScore: Double = 0.0, val fg: FearGreed? = null, val fgScore: Double = 0.0)

data class Streams(val whale: Boolean = false, val liq: Boolean = false, val chain: Boolean = false, val chart: Boolean = false)

data class ScanState(
    val coins: List<CoinView> = emptyList(),
    val signals: List<CoinView> = emptyList(),
    val scanning: Boolean = false,
    val loadedOnce: Boolean = false,
    val nextScanAt: Long = 0,
    val lastScanAt: Long = 0,
    val error: String? = null,
    val macro: Macro = Macro(),
    val streams: Streams = Streams(),
    val whales15m: Int = 0,
    val liqLong15m: Double = 0.0,
    val liqShort15m: Double = 0.0,
    val onchain30m: Int = 0,
    /** Share of scanned coins trending up / down (null until enough coins are loaded). */
    val breadth: Breadth? = null,
)

data class LiveStats(val closed: Int, val wins: Int, val open: Int) {
    val winRate: Double? get() = if (closed == 0) null else wins.toDouble() / closed * 100
}

/**
 * The signal engine at runtime: scans Binance, confirms candidates, runs the
 * model and the rules, follows every signal, and keeps the live streams open.
 * Port of `scan`, `confirm`, `rescore`, `addHist` and `trackOutcomes`.
 */
class Scanner(
    private val api: Api,
    private val http: OkHttpClient,
    private val store: Store,
    val logs: Logs,
    private val scope: CoroutineScope,
    private val onNewSignal: (Hist) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val paper: PaperBook? = null,
    /** Called for a new signal while the app is on screen (plays the in-app sound). */
    private val onSignalInApp: (Hist) -> Unit = {},
) {
    /** Public so the Pro chart can open its own streams with the same client. */
    val httpClient: OkHttpClient get() = http

    private class Coin(val symbol: String) {
        var candles: List<Candle> = emptyList()
        var ind: Ind? = null
        var bt: BacktestResult? = null
        var book: Model.Book? = null
        var htf: Double? = null
        var htfAt: Long = 0
        var deriv: Deriv? = null
        var edgeBase: EdgeBase? = null
        /** Binance returned less history than asked for: a recent listing. */
        var listedShort = false
    }

    private data class Ev(val t: Long, val usd: Double, val buy: Boolean)

    private val mutex = Mutex()
    private val rescoreMutex = Mutex()
    private val coins = HashMap<String, Coin>()
    @Volatile private var universe: List<String> = emptyList()
    @Volatile private var tickers: Map<String, Ticker> = emptyMap()
    @Volatile private var lastFullTickers = 0L
    @Volatile private var funding: Map<String, Funding> = emptyMap()
    @Volatile private var lastFunding = 0L
    @Volatile private var thresholds: Map<String, Double> = emptyMap()
    private val px = ConcurrentHashMap<String, Double>()
    private val whales = ConcurrentHashMap<String, ArrayDeque<Ev>>()
    private val liqs = ConcurrentHashMap<String, ArrayDeque<Ev>>()
    private val ofi = ConcurrentHashMap<String, OfiMeter>()
    /** Test hook: forces a call for a coin (UI tests check what a signal looks like). Never used by the app. */
    private val forced = ConcurrentHashMap<String, String>()
    private val vpin = ConcurrentHashMap<String, VpinMeter>()
    private val onchain = ArrayDeque<Long>()
    @Volatile private var macro = Macro()
    private var prevSignals: Set<String> = emptySet()

    private val _settings = MutableStateFlow(store.loadSettings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private val _history = MutableStateFlow(store.loadHistory())
    val history: StateFlow<List<Hist>> = _history.asStateFlow()

    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()

    /** Live candles of the selected coin, updated by its kline stream. */
    private val _live = MutableStateFlow<List<Candle>>(emptyList())
    val live: StateFlow<List<Candle>> = _live.asStateFlow()

    private val _livePrice = MutableStateFlow<Map<String, Double>>(emptyMap())
    val livePrice: StateFlow<Map<String, Double>> = _livePrice.asStateFlow()

    private var scanJob: Job? = null
    private var loops: Job? = null
    private var whaleSocket: LiveSocket? = null
    private var whaleSymbols: List<String> = emptyList()
    private var bookSocket: LiveSocket? = null
    private var liqSocket: LiveSocket? = null
    private var chainSocket: LiveSocket? = null
    private var klineSocket: LiveSocket? = null
    private var markSocket: LiveSocket? = null
    private var generation = 0
    private var foreground = true

    val tf: Timeframe get() = Timeframe.of(_settings.value.iv)

    // ------------------------------------------------------------------ lifecycle

    fun start() {
        if (loops != null) return
        logs.add(LogKind.INFO, "Engine starting…")
        loops = scope.launch {
            launch { loadCpi() }
            launch { loadFearGreed() }
            openGlobalStreams()
            scanNow(manual = false)
            launch { while (isActive) { delay(3_000); if (shouldRun() && _settings.value.autoScan && clock() >= _state.value.nextScanAt) scanNow(false) } }
            launch { while (isActive) { delay(15_000); if (shouldRun() && !_state.value.scanning && universe.isNotEmpty()) rescore(false) } }
            launch { while (isActive) { delay(2_000); trackOutcomes(); publishCounts() } }
            launch { while (isActive) { delay(600_000); loadFearGreed() } }
            launch { while (isActive) { delay(60_000); _selected.value?.let { s -> if (shouldRun() && !_state.value.scanning) { confirmOne(s); rescore(false) } } } }
            launch { while (isActive) { delay(6 * 3_600_000L); loadCpi() } }
        }
    }

    /** Background work pauses when the app is hidden, unless alerts are on. */
    fun setForeground(value: Boolean) {
        foreground = value
        if (value) {
            if (_settings.value.liveStreams) openGlobalStreams()
            _selected.value?.let { openSelectedStreams(it) }
        } else if (!_settings.value.alerts) {
            closeStreams()
        }
    }

    private fun shouldRun() = foreground || _settings.value.alerts

    // ------------------------------------------------------------------ settings

    fun update(transform: (Settings) -> Settings) {
        val old = _settings.value
        val new = transform(old)
        if (new == old) return
        _settings.value = new
        store.saveSettings(new)
        when {
            new.iv != old.iv -> { logs.add(LogKind.INFO, "Timeframe set to ${new.iv} (forecasting the ${Timeframe.of(new.iv).label}). Rescanning…"); resetForTimeframe() }
            new.topN != old.topN -> { logs.add(LogKind.INFO, "Now scanning the top ${new.topN} coins"); lastFullTickers = 0; restartScan() }
            new.plan != old.plan -> { logs.add(LogKind.BT, "Plan set to ${new.plan.title}. Re-running every backtest…"); scope.launch { rebacktestAll(); rescore(true) } }
            new.minAcc != old.minAcc -> {
                logs.add(LogKind.INFO, "Accuracy target set to ${new.minAcc}%." + if (new.minAcc >= 85) " Expect very few or no signals at this level; that is the filter working." else "")
                scope.launch { rescore(false) }
            }
            new.autoScan != old.autoScan -> {
                _state.update { it.copy(nextScanAt = clock() + tf.scanMs) }
                logs.add(LogKind.INFO, if (new.autoScan) "Auto-scan ON" else "Auto-scan OFF: scans run only when you tap Scan now")
            }
            new.liveStreams != old.liveStreams -> if (new.liveStreams) openGlobalStreams() else closeStreams()
            new.mode != old.mode -> { logs.add(LogKind.INFO, "Signal filter set to ${new.mode.title}."); scope.launch { rescore(true) } }
            new.alerts != old.alerts -> logs.add(LogKind.INFO, if (new.alerts) "Alerts ON: a notification for every new signal" else "Alerts OFF")
        }
    }

    private fun resetForTimeframe() {
        scanJob?.cancel()
        generation++
        scope.launch {
            mutex.withLock { for (c in coins.values) { c.candles = emptyList(); c.ind = null; c.bt = null; c.htf = null; c.deriv = null; c.book = null } }
            prevSignals = emptySet()
            _state.update { it.copy(coins = emptyList(), signals = emptyList(), scanning = false, loadedOnce = false) }
            _selected.value?.let { openSelectedStreams(it) }
            scanNow(true)
        }
    }

    private fun restartScan() {
        scanJob?.cancel()
        _state.update { it.copy(scanning = false) }
        scope.launch { scanNow(true) }
    }

    // ------------------------------------------------------------------ scanning

    fun scanNow(manual: Boolean = true) {
        if (_state.value.scanning) return
        val job = scope.launch { runScan(manual) }
        scanJob = job
    }

    private suspend fun runScan(manual: Boolean) {
        val gen = generation
        val iv = _settings.value.iv
        val t = Timeframe.of(iv)
        _state.update { it.copy(scanning = true, nextScanAt = clock() + t.scanMs, error = null) }
        try {
            logs.add(LogKind.INFO, (if (manual) "Manual scan: " else "") + "loading the Binance market…")
            val topN = _settings.value.topN
            val fresh: List<Ticker> = if (universe.isEmpty() || clock() - lastFullTickers > 600_000) {
                val all = api.allTickers()
                lastFullTickers = clock()
                logs.add(LogKind.INFO, "${all.size} pairs found on Binance")
                Parse.universe(all, topN)
            } else {
                Parse.universe(api.tickers(universe), topN)
            }
            var totalQv = 0.0
            for (x in fresh) totalQv += x.quoteVolume
            logs.add(LogKind.INFO, "Top ${fresh.size} coins traded ${Fmt.money(totalQv)} in 24h. Loading $iv candles…")
            tickers = fresh.associateBy { it.symbol }
            thresholds = fresh.associate { it.symbol to Js.clip(it.quoteVolume * 5e-5, 25000.0, 500000.0) }
            for (x in fresh) px.putIfAbsent(x.symbol, x.last)
            val syms = fresh.map { it.symbol }.toMutableList()
            if ("BTCUSDT" !in syms) syms.add("BTCUSDT")
            if (syms != universe) {
                universe = syms
                if (_settings.value.liveStreams && shouldRun()) openWhaleStream()
            }

            if (clock() - lastFunding > 300_000 || funding.isEmpty()) {
                try {
                    funding = api.funding()
                    lastFunding = clock()
                    val fr = syms.mapNotNull { funding[it]?.rate }
                    val a = Js.avg(fr)
                    logs.add(LogKind.INFO, "Funding rates: ${funding.size} futures pairs; average across our coins ${Fmt.fixed(a * 100, 4)}%" + when {
                        a > 3e-4 -> " (overheated, longs crowded)"
                        a < 0 -> " (shorts crowded)"
                        else -> ""
                    })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logs.add(LogKind.ERR, "Funding rates unavailable: ${e.message}. Futures factors use what is available.")
                }
            }

            val sem = Semaphore(6)
            val ok = java.util.concurrent.atomic.AtomicInteger()
            // First load: show each coin as soon as its candles are in, instead of after the whole scan.
            val firstLoad = !_state.value.loadedOnce
            previewOpen = firstLoad
            val lastPreview = java.util.concurrent.atomic.AtomicLong(0)
            coroutineScope {
                syms.map { s ->
                    async {
                        sem.withPermit {
                            try {
                                val existing = mutex.withLock { coins[s]?.candles ?: emptyList() }
                                val k = if (existing.size >= 300) api.klines(s, iv, 60) else api.klinesHistory(s, iv, HISTORY)
                                if (gen != generation) return@withPermit
                                val merged = mergeCandles(existing, k, HISTORY)
                                val ind = Indicators.compute(merged)
                                val bt = if (merged.size >= 300) Backtest.run(merged, t.horizon, _settings.value.plan) else null
                                val eb = bt?.let { edgeBaseOf(s, it, t.horizon) }
                                mutex.withLock {
                                    val c = coins.getOrPut(s) { Coin(s) }
                                    c.candles = merged; c.ind = ind; c.bt = bt; c.edgeBase = eb
                                    if (existing.isEmpty()) c.listedShort = k.size < HISTORY
                                }
                                px[s] = merged.last().c
                                paper?.onCandles(s, merged.takeLast(200), t.candleMs)
                                ok.incrementAndGet()
                                val now = clock()
                                val prev = lastPreview.get()
                                if (firstLoad && now - prev >= PREVIEW_MS && lastPreview.compareAndSet(prev, now)) scope.launch { previewList() }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                logs.add(LogKind.ERR, "$s candles failed: ${e.message}")
                            }
                        }
                    }
                }.awaitAll()
            }
            previewOpen = false
            if (gen != generation) return
            if (firstLoad) previewList(force = true)
            logs.add(LogKind.BT, "${ok.get()}/${syms.size} coins loaded and backtested on up to $HISTORY candles each (${_settings.value.plan.title} plan), with HMM, GARCH, Hurst and meta-model checks.")

            val cands = mutex.withLock {
                syms.filter { s ->
                    val c = coins[s] ?: return@filter false
                    val ind = c.ind ?: return@filter false
                    Math.abs(Model.scoreOf(factorsFor(c, ind).f, Model.weightsFor(Model.regimeOf(ind)))) >= .1
                }
            }
            logs.add(LogKind.INFO, "${cands.size} coins show a tilt. Checking order book, ${t.htf} trend and futures data (OI, long/short, taker)…")
            val sem2 = Semaphore(4)
            coroutineScope { cands.map { s -> async { sem2.withPermit { confirmOne(s) } } }.awaitAll() }
            if (gen != generation) return
            rescore(true)
            _state.update { it.copy(lastScanAt = clock(), loadedOnce = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = when (e) {
                is IOException -> "Can't reach Binance. Check your internet connection."
                else -> "Scan failed: ${e.message}"
            }
            logs.add(LogKind.ERR, "Scan failed: ${e.message}")
            _state.update { it.copy(error = msg) }
        } finally {
            previewOpen = false
            _state.update { it.copy(scanning = false) }
        }
    }

    private suspend fun rebacktestAll() {
        val plan = _settings.value.plan
        val h = tf.horizon
        mutex.withLock {
            for (c in coins.values) if (c.candles.size >= 300) {
                val bt = Backtest.run(c.candles, h, plan)
                c.bt = bt
                c.edgeBase = edgeBaseOf(c.symbol, bt, h)
            }
        }
    }

    /** Test hook: forgets demo data so the next test starts from a clean engine. */
    suspend fun resetForTest() {
        mutex.withLock { coins.clear() }
        px.clear(); forced.clear(); universe = emptyList(); prevSignals = emptySet()
        _state.update { it.copy(coins = emptyList(), signals = emptyList()) }
    }

    suspend fun forceSignalForTest(symbol: String, dir: String?) {
        if (dir == null) forced.remove(symbol) else forced[symbol] = dir
        rescore(false)
    }

    /** Test hook (UI screenshots without network): loads candles as if a scan had fetched them. */
    suspend fun loadForTest(data: Map<String, List<Candle>>) {
        val t = tf
        mutex.withLock {
            for ((s, k) in data) {
                val c = coins.getOrPut(s) { Coin(s) }
                val bt = Backtest.run(k, t.horizon, _settings.value.plan)
                c.candles = k; c.ind = Indicators.compute(k); c.bt = bt; c.edgeBase = edgeBaseOf(s, bt, t.horizon); c.htf = 0.3
                px[s] = k.last().c
            }
        }
        universe = data.keys.toList()
        rescore(false)
        _state.update { it.copy(loadedOnce = true, error = null) }
    }

    private fun edgeBaseOf(symbol: String, bt: BacktestResult, horizon: Int): EdgeBase? = try {
        EdgeModel.base(bt, horizon)
    } catch (e: RuntimeException) {
        logs.add(LogKind.ERR, "$symbol edge checks failed: ${e.message}")
        null
    }

    private fun flowOf(symbol: String): FlowEdge? {
        val o = ofi[symbol]?.value(clock())
        val v = vpin[symbol]?.value()
        return if (o == null && v == null) null else FlowEdge(o, v)
    }

    /** Order book, higher timeframe and futures data for one coin (port of `confirm`). */
    private suspend fun confirmOne(s: String) {
        val t = tf
        try {
            val (bids, asks) = api.depth(s)
            if (bids.isNotEmpty() && asks.isNotEmpty()) {
                val b = Model.book(bids, asks)
                mutex.withLock { coins[s]?.book = b }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { logs.add(LogKind.ERR, "$s order book failed: ${e.message}") }
        val needHtf = mutex.withLock { coins[s]?.let { it.htf == null || clock() - it.htfAt > 600_000 } ?: false }
        if (needHtf) {
            try {
                val k = api.klines(s, t.htf, 200)
                if (k.size >= 2) {
                    val h = Indicators.htfScore(Indicators.compute(k))
                    mutex.withLock { coins[s]?.let { it.htf = h; it.htfAt = clock() } }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { logs.add(LogKind.ERR, "$s ${t.htf} candles failed: ${e.message}") }
        }
        if (funding[s] != null) {
            val (oi, ls, tk) = coroutineScope {
                val a = async { try { api.openInterest(s, t.period) } catch (e: CancellationException) { throw e } catch (e: Exception) { logs.add(LogKind.ERR, "$s open interest failed: ${e.message}"); null } }
                val b = async { try { api.longShort(s, t.period) } catch (e: CancellationException) { throw e } catch (e: Exception) { logs.add(LogKind.ERR, "$s long/short failed: ${e.message}"); null } }
                val c = async { try { api.taker(s, t.period) } catch (e: CancellationException) { throw e } catch (e: Exception) { logs.add(LogKind.ERR, "$s taker ratio failed: ${e.message}"); null } }
                Triple(a.await(), b.await(), c.await())
            }
            val d = mutex.withLock {
                val coin = coins[s] ?: return
                val prev = coin.deriv ?: Deriv()
                val next = prev.copy(
                    oiChg = oi?.first ?: prev.oiChg, oiVal = oi?.second ?: prev.oiVal,
                    ls = ls ?: prev.ls, taker = tk ?: prev.taker,
                )
                coin.deriv = next
                next
            }
            if (d.oiChg != null) {
                logs.add(LogKind.DIM, "$s futures: OI ${Fmt.pct(d.oiChg * 100)} (${d.oiVal?.let { Fmt.money(it) } ?: "–"}), long/short ${d.ls?.let { Fmt.fixed(it, 2) } ?: "–"}, taker buy/sell ${d.taker?.let { Fmt.fixed(it, 2) } ?: "–"}, funding ${Fmt.fixed(funding.getValue(s).rate * 100, 4)}%")
            }
        }
    }

    private fun flow(map: ConcurrentHashMap<String, ArrayDeque<Ev>>, s: String): List<Ev> {
        val q = map[s] ?: return emptyList()
        val cut = clock() - 900_000
        synchronized(q) {
            while (q.isNotEmpty() && q.first().t <= cut) q.removeFirst()
            return q.toList()
        }
    }

    private fun whaleFlow(s: String): Flow {
        var b = 0.0
        var se = 0.0
        val l = flow(whales, s)
        for (x in l) if (x.buy) b += x.usd else se += x.usd
        return Flow(b, se, l.size)
    }

    private fun liqFlow(s: String): LiqFlow {
        var lo = 0.0
        var sh = 0.0
        val l = flow(liqs, s)
        for (x in l) if (x.buy) sh += x.usd else lo += x.usd
        return LiqFlow(lo, sh, l.size)
    }

    private fun factorsFor(c: Coin, ind: Ind, pattern: PatternResult = Patterns.detect(c.candles, ind)): Factors {
        val btc = coins["BTCUSDT"]?.ind
        return Model.factors(
            FactorInput(
                symbol = c.symbol, candles = c.candles, ind = ind, pattern = pattern,
                funding = funding[c.symbol]?.rate, deriv = c.deriv,
                whale = whaleFlow(c.symbol), liq = liqFlow(c.symbol), bookScore = c.book?.score,
                btcRet24 = if (c.symbol == "BTCUSDT") null else btc?.ret24,
                cpiScore = macro.cpiScore, fgScore = macro.fgScore,
            ),
        )
    }

    /** Port of `rescore`: model, rules, signal list, new/dropped signals. */
    suspend fun rescore(verbose: Boolean) = rescoreMutex.withLock { rescoreLocked(verbose) }

    /**
     * Publishes the coins loaded so far while the first scan is still running. No signals
     * yet: those need the order book, higher timeframe and futures checks, so every card
     * says "checking…" until the scan completes. Skipped if a rescore is already running.
     */
    private suspend fun previewList(force: Boolean = false) {
        if (force) rescoreMutex.lock() else if (!previewOpen || !rescoreMutex.tryLock()) return
        try { if (force || previewOpen) rescoreLocked(verbose = false, preview = true) } finally { rescoreMutex.unlock() }
    }

    /** True only while the first scan is loading candles; a late preview must never overwrite real results. */
    @Volatile private var previewOpen = false

    /** Market breadth from the latest rescore. */
    @Volatile private var breadthNow: Breadth? = null

    private suspend fun rescoreLocked(verbose: Boolean, preview: Boolean = false) {
        val s = _settings.value
        val t = tf
        val rng = SystemRng()
        val views = ArrayList<CoinView>()
        mutex.withLock {
            val btcTrend = coins["BTCUSDT"]?.candles?.let { Trend.ofCandles(it) } ?: 0
            val breadth = Breadth.of(universe.mapNotNull { sym -> coins[sym]?.candles?.takeIf { it.size >= 210 }?.let { Trend.ofCandles(it) } })
            breadthNow = breadth
            for (sym in universe) {
                val c = coins[sym] ?: continue
                val ind = c.ind ?: continue
                if (c.candles.size < 30) continue
                val reg = Model.regimeOf(ind)
                val w = Model.weightsFor(reg)
                val pattern = Patterns.detect(c.candles, ind)
                val f = factorsFor(c, ind, pattern)
                val score = Model.scoreOf(f.f, w)
                val upP = Simulation.upPercent(ind, score, t.horizon, reg, rng)
                val d0 = Rules.decide(f.f, score, upP, c.htf, t.htf, c.bt, s.minAcc.toDouble(), s.mode.minBucket)
                val edir = when (d0.dir) { "UP" -> 1; "DOWN" -> -1; else -> if (score >= 0) 1 else -1 }
                val eb = c.edgeBase
                val bt = c.bt
                val edge = if (!preview && eb != null && bt != null) EdgeModel.edge(eb, bt, edir, s.plan, maxOf(2, universe.size * 2), s.mode.minBucket) else null
                val flow = flowOf(sym)
                val risk = Risk.flags(c.listedShort, tickers[sym]?.quoteVolume, tickers[sym]?.changePct)
                val d1 = if (preview) d0.copy(dir = null, why = "higher timeframe not checked yet")
                else forced[sym]?.let { fd -> d0.copy(dir = fd, why = "") } ?: Gates.refine(d0, edge, flow, s.mode.gates)
                val against = btcTrend != 0 && sym != "BTCUSDT" && d1.dir != null && (if (d1.dir == "UP") 1 else -1) != btcTrend
                val d = when {
                    forced[sym] != null || d1.dir == null -> d1
                    risk.isNotEmpty() -> d1.copy(dir = null, why = "risky coin: ${risk.first().why}")
                    s.mode.btcFilter && against -> d1.copy(dir = null, why = "against BTC trend")
                    s.mode.breadthFilter && breadth != null && !breadth.allows(d1.dir) ->
                        d1.copy(dir = null, why = "market not with this move (${Math.round(breadth.with(d1.dir) * 100)}% of coins)")
                    else -> d1
                }
                views.add(
                    CoinView(
                        sym, c.candles, ind, tickers[sym], reg, w, f, score, upP, d, pattern, c.bt, c.book, c.htf, c.deriv, funding[sym], whaleFlow(sym), liqFlow(sym),
                        edge = edge, flow = flow, simVol = eb?.garchSigma ?: ind.vol, risk = risk, checking = preview,
                    ),
                )
                if (verbose && (d.dir != null || Math.abs(score) >= .1 || universe.size <= 40)) {
                    val cal = d.cal
                    logs.add(
                        if (d.dir != null) LogKind.SIG else LogKind.DIM,
                        "$sym [${reg.label}]: trend ${Fmt.sgn(f.f.getValue("trend"))} · mom ${Fmt.sgn(f.f.getValue("momentum"))} · vol ${Fmt.sgn(f.f.getValue("volflow"))} · deriv ${Fmt.sgn(f.f.getValue("deriv"))} → score ${Fmt.sgn(score)}, ${Fmt.fixed(upP, 0)}% up" +
                            (if (cal != null) ", backtest ${Fmt.fixed(cal.wr, 0)}% (${cal.n})" else "") +
                            (if (d.dir != null) "  ✔ SIGNAL ${Words.call(d.dir)}" else if (d.why.isNotEmpty()) "  ✘ ${d.why}" else "  ✘ no clear edge"),
                    )
                }
            }
        }
        val signals = views.filter { it.isSignal }.sortedWith(compareByDescending<CoinView> { it.rate ?: 0.0 }.thenByDescending { it.decision.conv })
        val sorted = views.sortedWith(compareByDescending<CoinView> { it.isSignal }.thenByDescending { it.rate ?: 0.0 })
        if (preview) {
            if (_state.value.loadedOnce) return
            _state.update { it.copy(coins = sorted, signals = emptyList(), breadth = breadthNow) }
            return
        }
        val now = signals.map { it.symbol }.toSet()
        for (v in signals) if (v.symbol !in prevSignals) {
            if (!verbose) logs.add(LogKind.SIG, "New signal: ${v.symbol} ${Words.call(v.decision.dir)} (backtest ${Fmt.fixed(v.rate ?: 0.0, 0)}%, conviction ${v.decision.conv})")
            addHist(v)
        }
        for (sym in prevSignals) if (sym !in now) logs.add(LogKind.DIM, "$sym signal dropped, edge no longer qualifies")
        prevSignals = now
        if (verbose) logs.add(LogKind.INFO, "Scan complete: ${universe.size} coins checked, ${signals.size} passed the ${s.minAcc}% accuracy filter")
        _state.update { it.copy(coins = sorted, signals = signals, breadth = breadthNow) }
        _selected.value?.let { sel -> views.firstOrNull { it.symbol == sel }?.let { v -> if (_live.value.isEmpty()) _live.value = v.candles } }
    }

    // ------------------------------------------------------------------ track record

    private fun addHist(v: CoinView) {
        if (_history.value.any { it.symbol == v.symbol && it.isOpen }) return
        val s = _settings.value
        val t = tf
        val d = if (v.decision.dir == "UP") 1 else -1
        val e = v.candles.last().c
        val a = v.ind.atr
        val h = Hist(
            t = clock(), symbol = v.symbol, dir = v.decision.dir ?: "UP", acc = Rules.jsRound(v.rate ?: 0.0), conv = v.decision.conv,
            entry = e, tp = e + d * s.plan.tp * a, sl = e - d * s.plan.sl * a, exp = clock() + t.horizon * t.candleMs,
            iv = s.iv, plan = s.plan.key,
        )
        _history.update { (listOf(h) + it).take(150) }
        store.saveHistory(_history.value)
        if (s.alerts) onNewSignal(h)
        if (s.sound && foreground) onSignalInApp(h)
        if (s.autoPaper && paper != null && !paper.hasOpen(v.symbol)) {
            val acc = paper.account.value
            val equity = Paper.stats(acc, px).equity
            val usd = Paper.sizeForRisk(equity, acc.cash, s.riskPct, h.entry, h.sl)
            when (val r = paper.open(v.symbol, d, usd, h.entry, h.sl, h.tp, "auto")) {
                is Paper.Result.Ok -> logs.add(LogKind.SIG, "Paper trade opened: ${v.symbol} ${Words.call(h.dir)} $${Fmt.fixed(usd, 0)} (risk ${Fmt.fixed(s.riskPct, 1)}% of paper equity)")
                is Paper.Result.Error -> logs.add(LogKind.ERR, "Paper trade skipped for ${v.symbol}: ${r.message}")
            }
        }
    }

    private fun trackPaper() {
        val p = paper ?: return
        for (t in p.onPrices(HashMap(px))) {
            logs.add(if (t.win) LogKind.SIG else LogKind.ERR, "Paper ${t.reason}: ${t.pos.symbol} ${if (t.pos.side > 0) "LONG" else "SHORT"} closed at ${Fmt.price(t.exit)}, P&L ${if (t.pnl >= 0) "+" else "−"}$${Fmt.fixed(Math.abs(t.pnl), 2)}")
        }
    }

    private fun trackOutcomes() {
        trackPaper()
        val now = clock()
        var changed = false
        val next = _history.value.map { h ->
            if (!h.isOpen) return@map h
            val p = px[h.symbol] ?: return@map h
            val up = h.dir == "UP"
            val status = when {
                if (up) p >= h.tp else p <= h.tp -> "WIN"
                if (up) p <= h.sl else p >= h.sl -> "LOSS"
                now > h.exp -> if (if (up) p > h.entry else p < h.entry) "EXP WIN" else "EXP LOSS"
                else -> null
            } ?: return@map h
            changed = true
            logs.add(if (status.contains("WIN")) LogKind.SIG else LogKind.ERR, "Result: ${h.symbol} ${Words.call(h.dir)} → $status at ${Fmt.price(p)} (${Fmt.pct((p / h.entry - 1) * 100 * (if (up) 1 else -1))})")
            h.copy(status = status, exitP = p, exitT = now)
        }
        if (changed) {
            _history.value = next
            store.saveHistory(next)
        }
    }

    fun liveStats(list: List<Hist> = _history.value): LiveStats {
        val closed = list.filter { !it.isOpen }
        return LiveStats(closed.size, closed.count { it.isWin }, list.size - closed.size)
    }

    fun clearHistory() {
        _history.value = emptyList()
        store.saveHistory(emptyList())
    }

    fun priceOf(symbol: String): Double? = px[symbol]

    private fun publishCounts() {
        var whaleN = 0
        for (s in universe) whaleN += flow(whales, s).size
        var lo = 0.0
        var sh = 0.0
        for ((s, _) in liqs) for (x in flow(liqs, s)) if (x.buy) sh += x.usd else lo += x.usd
        val chain = synchronized(onchain) {
            val cut30 = clock() - 1_800_000
            while (onchain.isNotEmpty() && onchain.first() <= cut30) onchain.removeFirst()
            onchain.size
        }
        _state.update {
            it.copy(
                whales15m = whaleN, liqLong15m = lo, liqShort15m = sh, onchain30m = chain,
                streams = Streams(whaleSocket?.isOpen == true, liqSocket?.isOpen == true, chainSocket?.isOpen == true, klineSocket?.isOpen == true),
                macro = macro,
            )
        }
        _livePrice.value = HashMap(px)
    }

    // ------------------------------------------------------------------ macro

    private suspend fun loadCpi() {
        val cached = store.loadCpi()
        val raw: String = try {
            if (cached != null && clock() - cached.at < 6 * 3_600_000L) {
                cached.json
            } else {
                logs.add(LogKind.CPI, "CPI: fetching US inflation data from the Bureau of Labor Statistics (api.bls.gov)…")
                api.cpiRaw(LocalDate.now()).also { store.saveCpi(it, clock()) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (cached != null) cached.json else {
                logs.add(LogKind.ERR, "CPI fetch failed: ${e.message}. Macro score set to 0; retrying in 10 min")
                scope.launch { delay(600_000); loadCpi() }
                return
            }
        }
        try {
            val c = Parse.cpi(raw)
            val score = Model.cpiScore(c.prevYoy, c.yoy, c.mom)
            macro = macro.copy(cpi = c, cpiScore = score)
            val trend = if (c.prevYoy == null) 0.0 else c.prevYoy - c.yoy
            logs.add(LogKind.CPI, "CPI received: ${monthName(c.date)}, index ${c.index}")
            logs.add(LogKind.CPI, "Annual inflation ${Fmt.fixed(c.yoy, 2)}% (previous month ${c.prevYoy?.let { Fmt.fixed(it, 2) + "%" } ?: "n/a"}), monthly ${c.mom?.let { Fmt.fixed(it, 2) + "%" } ?: "n/a"}")
            if (c.history.size > 2) logs.add(LogKind.CPI, "12-month trend: " + c.history.joinToString(" → ") { Fmt.fixed(it.yoy, 1) })
            logs.add(LogKind.CPI, "Read: inflation is ${if (trend > .02) "cooling, supportive for crypto" else if (trend < -.02) "rising, a headwind for crypto" else "flat, neutral"} → macro score ${Fmt.sgn(score)}")
        } catch (e: Exception) {
            store.saveCpi("", 0)
            logs.add(LogKind.ERR, "CPI data could not be read: ${e.message}. Macro score set to 0")
        }
        publishCounts()
    }

    private suspend fun loadFearGreed() {
        try {
            val fg = api.fearGreed()
            val score = Model.fgScore(fg.value)
            macro = macro.copy(fg = fg, fgScore = score)
            logs.add(
                LogKind.INFO,
                "Fear & Greed: ${Fmt.fixed(fg.value, 0)} (${fg.label}), 7-day avg ${Fmt.fixed(fg.avg7, 0)} → sentiment ${Fmt.sgn(score)}" +
                    if (fg.value < 30) " (crowd is fearful: contrarian bullish)" else if (fg.value > 70) " (crowd is greedy: contrarian bearish)" else "",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logs.add(LogKind.ERR, "Fear & Greed fetch failed: ${e.message}")
        }
        publishCounts()
    }

    // ------------------------------------------------------------------ streams

    private fun openGlobalStreams() {
        if (!_settings.value.liveStreams) return
        if (universe.isNotEmpty() && whaleSocket == null) openWhaleStream()
        if (liqSocket == null) {
            liqSocket = LiveSocket(
                http, scope, listOf("${LiveSocket.FUTURES}/ws/!forceOrder@arr"),
                onOpen = { logs.add(LogKind.LIQ, "Liquidation tracker live: watching every Binance futures liquidation") },
                onText = ::onLiquidation,
                onClosed = { },
            ).also { it.start() }
        }
        if (chainSocket == null) {
            chainSocket = LiveSocket(
                http, scope, listOf(LiveSocket.CHAIN),
                onOpen = { logs.add(LogKind.WHALE, "Bitcoin blockchain live: watching wallet transfers of $ONCHAIN_BTC+ BTC") },
                onText = ::onChain,
                firstMessage = "{\"op\":\"unconfirmed_sub\"}",
            ).also { it.start() }
        }
    }

    private fun openWhaleStream() {
        if (universe == whaleSymbols && whaleSocket != null) return
        whaleSocket?.close()
        whaleSymbols = universe
        val path = "/stream?streams=" + universe.joinToString("/") { it.lowercase() + "@aggTrade" }
        whaleSocket = LiveSocket(
            http, scope, LiveSocket.spot(path),
            onOpen = { logs.add(LogKind.WHALE, "Whale tracker live: watching every large spot trade on ${whaleSymbols.size} coins") },
            onText = ::onAggTrade,
            onClosed = { logs.throttled(LogKind.ERR, "whale-closed", "Whale stream closed ($it), reconnecting…", 20_000) },
        ).also { it.start() }
        bookSocket?.close()
        val bookPath = "/stream?streams=" + universe.joinToString("/") { it.lowercase() + "@depth5" }
        bookSocket = LiveSocket(
            http, scope, LiveSocket.spot(bookPath),
            onOpen = { logs.add(LogKind.INFO, "Order-flow meter live (OFI) on ${whaleSymbols.size} coins") },
            onText = ::onDepth,
            onClosed = { logs.throttled(LogKind.ERR, "book-closed", "Order-book stream closed ($it), reconnecting…", 20_000) },
        ).also { it.start() }
    }

    private fun onDepth(text: String) {
        try {
            val o = JSONObject(text)
            val sym = o.optString("stream").substringBefore('@').uppercase()
            val d = o.optJSONObject("data") ?: return
            val b = d.getJSONArray("bids").getJSONArray(0)
            val a = d.getJSONArray("asks").getJSONArray(0)
            ofi.getOrPut(sym) { OfiMeter() }.onBook(clock(), b.getString(0).toDouble(), b.getString(1).toDouble(), a.getString(0).toDouble(), a.getString(1).toDouble())
        } catch (e: JSONException) {
            return
        } catch (e: NumberFormatException) {
            return
        }
    }

    private fun closeStreams() {
        whaleSocket?.close(); whaleSocket = null; whaleSymbols = emptyList()
        bookSocket?.close(); bookSocket = null
        liqSocket?.close(); liqSocket = null
        chainSocket?.close(); chainSocket = null
    }

    fun select(symbol: String?) {
        if (symbol == _selected.value) return
        _selected.value = symbol
        _live.value = _state.value.coins.firstOrNull { it.symbol == symbol }?.candles ?: emptyList()
        if (symbol == null) {
            klineSocket?.close(); klineSocket = null
            markSocket?.close(); markSocket = null
            return
        }
        logs.add(LogKind.SIG, "Selected: $symbol")
        openSelectedStreams(symbol)
        scope.launch {
            val needs = mutex.withLock { coins[symbol]?.book == null }
            if (needs) { confirmOne(symbol); rescore(false) }
        }
    }

    private fun openSelectedStreams(symbol: String) {
        klineSocket?.close()
        markSocket?.close()
        val iv = _settings.value.iv
        klineSocket = LiveSocket(
            http, scope, LiveSocket.spot("/ws/${symbol.lowercase()}@kline_$iv"),
            onOpen = { logs.add(LogKind.INFO, "Live chart connected: $symbol $iv") },
            onText = { onKline(symbol, iv, it) },
        ).also { it.start() }
        markSocket = if (funding[symbol] != null) {
            LiveSocket(http, scope, listOf("${LiveSocket.FUTURES}/ws/${symbol.lowercase()}@markPrice@1s"), onText = { onMark(symbol, it) }).also { it.start() }
        } else null
    }

    private fun onAggTrade(text: String) {
        try {
            val d = JSONObject(text).optJSONObject("data") ?: return
            val s = d.getString("s")
            val p = d.getString("p").toDouble()
            val usd = p * d.getString("q").toDouble()
            px[s] = p
            val buy = !d.getBoolean("m")
            val bucket = maxOf((tickers[s]?.quoteVolume ?: 0.0) / 200, 20_000.0)
            vpin.getOrPut(s) { VpinMeter() }.onTrade(usd, buy, bucket)
            val thr = thresholds[s] ?: 1e5
            if (usd < thr) return
            val q = whales.getOrPut(s) { ArrayDeque() }
            synchronized(q) { q.addLast(Ev(clock(), usd, buy)) }
            if (usd >= thr * 3) logs.throttled(LogKind.WHALE, "whale", "Whale ${if (buy) "BUY " else "SELL"} ${s.removeSuffix("USDT")} ${Fmt.money(usd)} @ ${Fmt.price(p)}")
        } catch (e: JSONException) {
            return
        } catch (e: NumberFormatException) {
            return
        }
    }

    private fun onLiquidation(text: String) {
        try {
            val o = JSONObject(text).optJSONObject("o") ?: return
            val s = o.getString("s")
            val ap = o.getString("ap").toDouble()
            val usd = o.getString("q").toDouble() * ap
            val shortLiq = o.getString("S") != "SELL" // a SELL order liquidates a long
            val q = liqs.getOrPut(s) { ArrayDeque() }
            synchronized(q) { q.addLast(Ev(clock(), usd, shortLiq)) }
            if (usd >= 50_000) logs.throttled(LogKind.LIQ, "liq", "Liquidation: ${s.removeSuffix("USDT")} ${if (shortLiq) "SHORT" else "LONG"} ${Fmt.money(usd)} @ ${Fmt.price(ap)}", 700)
        } catch (e: JSONException) {
            return
        } catch (e: NumberFormatException) {
            return
        }
    }

    private fun onChain(text: String) {
        try {
            val m = JSONObject(text)
            if (m.optString("op") != "utx") return
            val x = m.getJSONObject("x")
            val outs = x.getJSONArray("out")
            var sat = 0.0
            for (i in 0 until outs.length()) sat += outs.getJSONObject(i).optDouble("value", 0.0)
            val btc = sat / 1e8
            if (btc < ONCHAIN_BTC) return
            synchronized(onchain) { onchain.addLast(clock()) }
            logs.throttled(LogKind.WHALE, "chain", "On-chain transfer: ${Fmt.fixed(btc, 1)} BTC (tx ${x.optString("hash").take(10)}…)")
        } catch (e: JSONException) {
            return
        }
    }

    private fun onKline(symbol: String, iv: String, text: String) {
        try {
            val k = JSONObject(text).optJSONObject("k") ?: return
            if (symbol != _selected.value || iv != _settings.value.iv) return
            val row = Candle(
                k.getLong("t"), k.getString("o").toDouble(), k.getString("h").toDouble(), k.getString("l").toDouble(), k.getString("c").toDouble(),
                k.getString("v").toDouble(), k.getString("q").toDouble(), k.getString("V").toDouble(),
            )
            px[symbol] = row.c
            val cur = _live.value
            _live.value = mergeCandles(cur, listOf(row), 1200)
            if (cur.isNotEmpty() && row.t > cur.last().t) {
                // a candle closed: refresh this coin's indicators
                scope.launch {
                    mutex.withLock {
                        coins[symbol]?.let { c ->
                            c.candles = mergeCandles(c.candles, listOf(row), HISTORY)
                            c.ind = Indicators.compute(c.candles)
                        }
                    }
                }
            }
        } catch (e: JSONException) {
            return
        } catch (e: NumberFormatException) {
            return
        }
    }

    private fun onMark(symbol: String, text: String) {
        try {
            val m = JSONObject(text)
            val r = m.optString("r", "").toDoubleOrNull() ?: return
            funding = funding + (symbol to Funding(r, m.optLong("T", 0)))
        } catch (e: JSONException) {
            return
        }
    }

    companion object {
        /** Candles kept per coin: 2000 gives the backtest 25+ trades per side (v1.1). */
        const val HISTORY = 2000
        /** How often the list refreshes while the first scan is still loading. */
        const val PREVIEW_MS = 700L

        const val ONCHAIN_BTC = 100

        /** Merges fresh candles into an existing series by open time, keeping the newest [max]. */
        fun mergeCandles(old: List<Candle>, fresh: List<Candle>, max: Int): List<Candle> {
            if (old.isEmpty()) return if (fresh.size > max) fresh.subList(fresh.size - max, fresh.size) else fresh
            if (fresh.isEmpty()) return old
            val firstNew = fresh.first().t
            val keep = old.filter { it.t < firstNew }
            val out = ArrayList<Candle>(keep.size + fresh.size)
            out.addAll(keep)
            for (c in fresh) {
                if (out.isNotEmpty() && out.last().t == c.t) out[out.size - 1] = c
                else if (out.isEmpty() || c.t > out.last().t) out.add(c)
            }
            return if (out.size > max) ArrayList(out.subList(out.size - max, out.size)) else out
        }

        private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        fun monthName(d: String): String {
            val parts = d.split("-")
            return MONTHS[parts[1].toInt() - 1] + " " + parts[0]
        }
    }
}

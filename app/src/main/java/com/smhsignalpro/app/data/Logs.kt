package com.smhsignalpro.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

enum class LogKind(val label: String) { INFO("Info"), CPI("CPI"), WHALE("Whale"), LIQ("Liq"), BT("Backtest"), SIG("Signal"), ERR("Error"), DIM("Detail") }

data class LogLine(val id: Long, val time: Long, val kind: LogKind, val text: String)

/** Live log tape shown on the Logs screen. Newest first, capped in size. */
class Logs(private val max: Int = 600, private val clock: () -> Long = System::currentTimeMillis) {
    private val seq = AtomicLong()
    private val _lines = MutableStateFlow<List<LogLine>>(emptyList())
    val lines: StateFlow<List<LogLine>> = _lines.asStateFlow()

    private class Throttle(var last: Long = 0, var suppressed: Int = 0)
    private val throttles = HashMap<String, Throttle>()

    fun add(kind: LogKind, text: String) {
        val line = LogLine(seq.incrementAndGet(), clock(), kind, text)
        _lines.update { old -> if (old.size >= max) listOf(line) + old.subList(0, max - 1) else listOf(line) + old }
    }

    /** Logs at most one line per [gapMs] for [key]; the next line mentions how many were skipped. */
    fun throttled(kind: LogKind, key: String, text: String, gapMs: Long = 900) {
        val now = clock()
        val msg: String
        synchronized(throttles) {
            val t = throttles.getOrPut(key) { Throttle() }
            if (now - t.last < gapMs) { t.suppressed++; return }
            t.last = now
            msg = if (t.suppressed > 0) "$text (+${t.suppressed} more)" else text
            t.suppressed = 0
        }
        add(kind, msg)
    }

    fun clear() { _lines.value = emptyList() }
}

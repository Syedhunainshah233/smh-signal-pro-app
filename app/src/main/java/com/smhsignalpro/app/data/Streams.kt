package com.smhsignalpro.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A WebSocket that reconnects by itself with back-off until [close] is called.
 * [urls] are tried in turn (the Binance mirror is the second entry).
 */
class LiveSocket(
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val urls: List<String>,
    private val onOpen: (String) -> Unit = {},
    private val onText: (String) -> Unit,
    private val onClosed: (String) -> Unit = {},
    private val firstMessage: String? = null,
) {
    private val closed = AtomicBoolean(false)
    private var socket: WebSocket? = null
    private var retry: Job? = null
    private var failures = 0
    private var urlIndex = 0

    val isOpen: Boolean get() = socket != null && !closed.get()

    fun start() {
        if (closed.get()) return
        val url = urls[urlIndex % urls.size]
        val req = Request.Builder().url(url).header("User-Agent", Net.UA).build()
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                failures = 0
                firstMessage?.let { webSocket.send(it) }
                onOpen(url)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!closed.get()) onText(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = scheduleRetry("closed")

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                scheduleRetry(t.message ?: t.javaClass.simpleName)
        })
    }

    private fun scheduleRetry(reason: String) {
        socket = null
        if (closed.get()) return
        onClosed(reason)
        failures++
        if (failures >= 2) urlIndex++ // switch to the next host after repeated failures
        val wait = minOf(30_000L, 2_000L * failures)
        retry?.cancel()
        retry = scope.launch {
            delay(wait)
            start()
        }
    }

    fun close() {
        if (closed.getAndSet(true)) return
        retry?.cancel()
        socket?.close(1000, "bye")
        socket = null
    }

    companion object {
        const val SPOT = "wss://stream.binance.com:9443"
        const val SPOT_MIRROR = "wss://data-stream.binance.vision"
        const val FUTURES = "wss://fstream.binance.com"
        const val CHAIN = "wss://ws.blockchain.info/inv"

        fun spot(path: String) = listOf(SPOT + path, SPOT_MIRROR + path)
    }
}

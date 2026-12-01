package com.smhsignalpro.app.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

class HttpException(val code: Int, message: String) : IOException("$code $message")

/**
 * HTTP access with the Binance host fallback the browser server used:
 * api.binance.com is blocked in some regions, so the public data mirror
 * data-api.binance.vision is tried next and remembered.
 */
class Net(
    val client: OkHttpClient = defaultClient(),
    private val spotHosts: List<String> = listOf("https://api.binance.com", "https://data-api.binance.vision"),
    val futuresHost: String = "https://fapi.binance.com",
) {
    @Volatile private var spotIndex = 0

    val spotHost: String get() = spotHosts[spotIndex]

    suspend fun get(url: String): String = execute(Request.Builder().url(url).header("User-Agent", UA).build())

    suspend fun postJson(url: String, json: String): String = execute(
        Request.Builder().url(url).header("User-Agent", UA).post(json.toRequestBody("application/json".toMediaType())).build(),
    )

    /** GET a Binance spot path such as "/api/v3/klines?..." with host fallback. */
    suspend fun spot(pathAndQuery: String): String {
        var last: IOException? = null
        for (attempt in spotHosts.indices) {
            val idx = (spotIndex + attempt) % spotHosts.size
            try {
                val body = get(spotHosts[idx] + pathAndQuery)
                spotIndex = idx
                return body
            } catch (e: HttpException) {
                // 4xx other than geo-block / rate limit means the request itself is wrong: no point retrying elsewhere.
                if (e.code in 400..499 && e.code != 403 && e.code != 451 && e.code != 429 && e.code != 418) throw e
                last = e
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("no host")
    }

    suspend fun futures(pathAndQuery: String): String = get(futuresHost + pathAndQuery)

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    val text = try { r.body?.string() ?: "" } catch (e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                        return
                    }
                    if (!cont.isActive) return
                    if (r.isSuccessful) cont.resumeWith(Result.success(text))
                    else cont.resumeWithException(HttpException(r.code, errorMessage(text)))
                }
            }
        })
    }

    companion object {
        const val UA = "SMHSignalPro/1.0 (Android)"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /** Short, readable error text from a Binance/BLS error body. */
        fun errorMessage(body: String): String {
            val m = Regex("\"(msg|message|error)\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(2)
            return (m ?: body).take(140)
        }
    }
}

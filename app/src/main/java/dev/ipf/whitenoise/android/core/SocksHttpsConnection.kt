package dev.ipf.whitenoise.android.core

import dev.ipf.whitenoise.android.core.network.HostRoute
import dev.ipf.whitenoise.android.core.network.applyHostRoute
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Lets proxied requests reuse SafeHttpsGet's per-hop URL, redirect, header and body policies. */
internal class SocksHttpsConnection(
    private val request: SafeHttpsPinnedRequest,
    private val client: OkHttpClient,
) : HttpURLConnection(request.parsed) {
    private val cancelled = AtomicBoolean(false)

    @Volatile
    private var call: Call? = null

    @Volatile
    private var response: Response? = null

    override fun connect() {
        if (response != null) return
        val target = url.toString().toHttpUrlOrNull() ?: throw IOException("Invalid HTTPS destination")
        if (!target.host.equals(HostSafety.canonicalizeHostLiteral(url.host).removeSurrounding("[", "]"), true)) {
            throw IOException("Ambiguous HTTPS destination")
        }
        val builder = Request.Builder().url(target).get()
        request.requestHeaders.forEach { (name, value) ->
            if (!name.equals("Host", true) && !name.equals("Proxy-Authorization", true)) builder.header(name, value)
        }
        val activeCall = client.newCall(builder.build()).also { call = it }
        if (cancelled.get()) throw IOException("HTTPS request cancelled")
        activeCall.timeout().deadlineNanoTime(request.requestDeadlineNanos)
        response =
            activeCall.execute().also {
                if (cancelled.get()) {
                    it.close()
                    throw IOException("HTTPS request cancelled")
                }
            }
    }

    override fun getResponseCode(): Int {
        connect()
        return requireNotNull(response).code
    }

    override fun getHeaderField(name: String): String? = response?.header(name)

    override fun getContentType(): String? = response?.header("Content-Type")

    override fun getContentLengthLong(): Long = response?.body?.contentLength() ?: -1L

    override fun getInputStream(): InputStream = requireNotNull(response).body.byteStream()

    override fun disconnect() {
        cancelled.set(true)
        call?.cancel()
        response?.close()
    }

    override fun usingProxy(): Boolean = true
}

internal fun socksHttpsClient(
    route: HostRoute,
    connectTimeoutMillis: Int,
    readTimeoutMillis: Int,
): OkHttpClient =
    OkHttpClient
        .Builder()
        .applyHostRoute(route)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .connectTimeout(connectTimeoutMillis.coerceAtLeast(1).toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMillis.coerceAtLeast(1).toLong(), TimeUnit.MILLISECONDS)
        .build()

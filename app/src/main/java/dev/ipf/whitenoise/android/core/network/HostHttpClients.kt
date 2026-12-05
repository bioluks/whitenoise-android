package dev.ipf.whitenoise.android.core.network

import dev.ipf.whitenoise.android.core.HostSafety
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.UnknownHostException
import javax.net.SocketFactory

/** One client/pool per route generation and traffic kind. Old clients cannot start new dials. */
internal class HostHttpClients(
    private val builder: () -> OkHttpClient.Builder,
) {
    private var cached: Pair<HostRoute?, OkHttpClient>? = null

    @Synchronized
    fun current(): OkHttpClient {
        val route = HostNetworkPolicy.current
        cached?.takeIf { it.first === route }?.let { return it.second }
        val client = builder().applyHostRoute(route).build()
        cached = route to client
        return client
    }
}

internal fun OkHttpClient.Builder.applyHostRoute(route: HostRoute?): OkHttpClient.Builder =
    proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val installed = route ?: throw IOException("Network policy is unavailable")
            installed.requireTracked(chain.call()::cancel).use {
                requirePublicHttps(chain.request().url)
                if (installed.proxy == null && isOnionHost(chain.request().url.host)) {
                    throw UnknownHostException("Onion requires a proxy")
                }
                chain.proceed(chain.request())
            }
        }.dns(hostRouteDns(route))
        .socketFactory(RouteSocketFactory(route, route?.proxy?.forClient()))
        .apply {
            // The proxy owns DNS. A routing-only address is not evidence that two hosts
            // share an origin server, so never coalesce their connections via HTTP/2.
            if (route?.proxy != null) protocols(listOf(Protocol.HTTP_1_1))
        }

/** TLS is preserved and verified against the URL hostname; only the TCP transport is changed. */
private class RouteSocketFactory(
    private val route: HostRoute?,
    private val proxy: HostSocksProxy?,
) : SocketFactory() {
    override fun createSocket(): Socket = RouteSocket(route ?: throw IOException("Network policy is unavailable"), proxy)

    // OkHttp's ConnectPlan always uses the zero-argument factory. These overloads would use local DNS.
    override fun createSocket(
        host: String,
        port: Int,
    ): Socket = unsupported()

    override fun createSocket(
        host: String,
        port: Int,
        localHost: InetAddress,
        localPort: Int,
    ): Socket = unsupported()

    override fun createSocket(
        host: InetAddress,
        port: Int,
    ): Socket = unsupported()

    override fun createSocket(
        host: InetAddress,
        port: Int,
        localHost: InetAddress,
        localPort: Int,
    ): Socket = unsupported()

    private fun unsupported(): Nothing = throw IOException("Unsupported socket creation")
}

private class RouteSocket(
    private val route: HostRoute,
    private val proxy: HostSocksProxy?,
) : Socket(Proxy.NO_PROXY) {
    @Volatile
    private var lease: Closeable? = null

    override fun connect(
        endpoint: SocketAddress,
        timeout: Int,
    ) {
        val destination = endpoint as? InetSocketAddress ?: throw IOException("Unsupported destination")
        // Register before any connect; retiring the route closes this socket even during a TLS/body read.
        lease = route.requireTracked(::close)
        if (isClosed) {
            lease?.close()
            throw IOException("Network route closed")
        }
        if (proxy == null) {
            if (destination.isUnresolved || HostSafety.isPrivateOrLoopbackAddress(destination.address)) {
                throw IOException("Unsafe network address")
            }
            super.connect(destination, timeout)
        } else {
            super.connect(proxy.address, timeout)
            val readTimeout = soTimeout
            try {
                soTimeout = if (readTimeout == 0) timeout else minOf(readTimeout, timeout)
                proxy.tunnel(this, destination)
            } finally {
                if (!isClosed) soTimeout = readTimeout
            }
        }
    }

    override fun close() {
        try {
            super.close()
        } finally {
            lease?.close()
        }
    }
}

internal fun hostRouteDns(
    route: HostRoute?,
    resolver: Dns = Dns.SYSTEM,
): Dns =
    Dns { host ->
        requirePublicHost(host)
        val installed = route ?: throw UnknownHostException("Network policy is unavailable")
        installed.requireTracked {}.use {
            if (installed.proxy != null) {
                // Carry the domain through OkHttp without local DNS. The routing-only bytes must never be dialed.
                listOf(InetAddress.getByAddress(host, byteArrayOf(0, 0, 0, 0)))
            } else {
                if (isOnionHost(host)) throw UnknownHostException("Onion requires a proxy")
                resolver.lookup(host).also { addresses ->
                    if (addresses.isEmpty() || addresses.any(HostSafety::isPrivateOrLoopbackAddress)) {
                        throw UnknownHostException("Unsafe network address")
                    }
                }
            }
        }
    }

internal fun requirePublicHost(host: String) {
    if (HostSafety.isPrivateOrLoopbackHost(host)) throw UnknownHostException("Unsafe network host")
}

internal fun requirePublicHttps(url: HttpUrl) {
    if (!url.isHttps || url.encodedUsername.isNotEmpty() || url.encodedPassword.isNotEmpty()) {
        throw IOException("Unsafe network destination")
    }
    requirePublicHost(url.host)
}

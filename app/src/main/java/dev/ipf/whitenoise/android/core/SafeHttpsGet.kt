package dev.ipf.whitenoise.android.core

import dev.ipf.whitenoise.android.core.network.HostNetworkPolicy
import dev.ipf.whitenoise.android.core.network.HostRoute
import dev.ipf.whitenoise.android.core.network.isOnionHost
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection

/** One DNS-vetted HTTPS hop, including cancellation callbacks used during connection setup. */
internal class SafeHttpsPinnedRequest(
    val parsed: URL,
    val addresses: Array<InetAddress>,
    val requestDeadlineNanos: Long,
    val connectTimeoutMillis: Int,
    val readTimeoutMillis: Int,
    val requestHeaders: Map<String, String>,
    val activate: (HttpURLConnection) -> Boolean = { true },
    val isCancelled: () -> Boolean = { false },
)

internal class SafeHttpsGetDependencies(
    val resolve: (String) -> Array<InetAddress>?,
    val openPinnedConnection: (SafeHttpsPinnedRequest) -> HttpURLConnection?,
    val remoteDns: Boolean = false,
    val route: HostRoute? = null,
)

/** Tracks and disconnects the request hop active when cancellation arrives. */
private class ActiveConnectionCancellation(
    registerCancellation: (onCancelled: () -> Unit) -> Unit,
) {
    private val cancelled = AtomicBoolean(false)
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)

    init {
        registerCancellation(::cancel)
    }

    fun cancel() {
        cancelled.set(true)
        activeConnection.getAndSet(null)?.disconnect()
    }

    /** Whether cancellation has already been requested. */
    fun isCancelled(): Boolean = cancelled.get()

    /** Publishes a hop atomically, disconnecting it if cancellation won the race. */
    fun activate(connection: HttpURLConnection): Boolean {
        activeConnection.set(connection)
        if (!cancelled.get()) return true
        activeConnection.compareAndSet(connection, null)
        connection.disconnect()
        return false
    }

    /** Stops tracking a completed hop without clearing a newer connection. */
    fun clear(connection: HttpURLConnection) {
        activeConnection.compareAndSet(connection, null)
    }
}

/**
 * SSRF-hardened HTTPS GET for Android-owned directory and user-initiated
 * fetches such as NIP-05, Lightning-address resolution, and image search.
 * Protocol profile images and encrypted media are fetched through Marmot so
 * their hostile-network policy has one owner. Manual redirect handling
 * re-validates the destination at EVERY hop, because
 * `HttpURLConnection.instanceFollowRedirects = true` would silently follow an
 * `https`→`http` downgrade or a redirect to a private/loopback host.
 *
 * Each hop must satisfy, in order:
 *  - scheme is `https`;
 *  - no embedded credentials (`user:pass@host` can mask the real authority and
 *    leak userinfo to the host);
 *  - the port is the implicit default (`-1`) or an explicit `443` — an explicit
 *    non-standard port is an authority trick and a way to reach an unintended
 *    internal service;
 *  - the host is not a private/loopback literal ([HostSafety.isPrivateOrLoopbackHost]);
 *  - the caller's [hostAllowed] predicate accepts the URL (e.g. a host pin);
 *  - in direct mode, no resolved address is internal.
 *
 * A SOCKS proxy resolves names itself, with no local DNS or direct fallback.
 * For a direct request, the socket connects to one of the exact addresses that passed the
 * rebinding check ([openPinnedConnection]): the connection URL is rebuilt
 * around the vetted IP literal so the transport can never re-resolve DNS and
 * be steered to a different answer (the check-then-connect TOCTOU of a
 * short-TTL rebinding attacker, #982). The HTTP `Host` header, TLS SNI, and
 * certificate hostname verification all still use the ORIGINAL hostname —
 * the server certificate is verified against the name the caller asked for,
 * never the IP.
 *
 * The body is bounded regardless of the declared `Content-Length` (which can
 * lie). Returns the raw bytes, or null on any downgrade, disallowed hop,
 * non-2xx, oversize body, or IO error. Callers decode (UTF-8 / bitmap).
 */
object SafeHttpsGet {
    const val DEFAULT_MAX_REDIRECT_HOPS = 5

    private val SENSITIVE_REDIRECT_HEADERS =
        setOf(
            "authorization",
            "cookie",
            "proxy-authorization",
        )

    private fun dependenciesFor(
        route: HostRoute,
        connectTimeout: Int,
        readTimeout: Int,
    ): SafeHttpsGetDependencies {
        if (route.proxy == null) {
            return SafeHttpsGetDependencies(InetAddress::getAllByName, { openPinnedConnection(it) }, route = route)
        }
        val client = socksHttpsClient(route, connectTimeout, readTimeout)
        return SafeHttpsGetDependencies(
            resolve = { error("SOCKS targets must not use local DNS") },
            openPinnedConnection = { SocksHttpsConnection(it, client) },
            remoteDns = true,
            route = route,
        )
    }

    internal fun requestDeadlineMillis(
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
    ): Long =
        maxOf(
            connectTimeoutMillis.toLong() + readTimeoutMillis.toLong(),
            readTimeoutMillis.toLong() * 2L,
        ).coerceAtLeast(1L)

    /** Converts the timeout policy to the monotonic deadline used by each hop. */
    private fun requestDeadlineNanos(
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
    ): Long =
        System.nanoTime() +
            TimeUnit.MILLISECONDS.toNanos(requestDeadlineMillis(connectTimeoutMillis, readTimeoutMillis))

    /**
     * Executes a bounded request and exposes one cancellation callback that
     * disconnects whichever redirect hop is currently blocking.
     */
    fun get(
        url: String,
        maxBodyBytes: Int,
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
        requestHeaders: Map<String, String> = emptyMap(),
        maxRedirectHops: Int = DEFAULT_MAX_REDIRECT_HOPS,
        hostAllowed: (URL) -> Boolean = { true },
        contentTypeAllowed: (String?) -> Boolean = { true },
        registerCancellation: (onCancelled: () -> Unit) -> Unit = {},
    ): ByteArray? {
        val route = HostNetworkPolicy.current ?: return null
        return get(
            url = url,
            maxBodyBytes = maxBodyBytes,
            connectTimeoutMillis = connectTimeoutMillis,
            readTimeoutMillis = readTimeoutMillis,
            requestHeaders = requestHeaders,
            maxRedirectHops = maxRedirectHops,
            hostAllowed = hostAllowed,
            contentTypeAllowed = contentTypeAllowed,
            registerCancellation = registerCancellation,
            dependencies = dependenciesFor(route, connectTimeoutMillis, readTimeoutMillis),
        )
    }

    /**
     * Test seam around DNS and the already-connected pinned transport.
     * Each policy rejection is intentionally explicit, fail-closed, and kept
     * inline so the ordered security policy remains auditable.
     */
    internal fun get(
        url: String,
        maxBodyBytes: Int,
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
        requestHeaders: Map<String, String> = emptyMap(),
        maxRedirectHops: Int = DEFAULT_MAX_REDIRECT_HOPS,
        hostAllowed: (URL) -> Boolean = { true },
        contentTypeAllowed: (String?) -> Boolean = { true },
        registerCancellation: (onCancelled: () -> Unit) -> Unit = {},
        dependencies: SafeHttpsGetDependencies,
    ): ByteArray? {
        val cancellation = ActiveConnectionCancellation(registerCancellation)
        val lease = dependencies.route?.let { it.track(cancellation::cancel) ?: return null }
        return lease.use {
            getHops(
                url,
                maxBodyBytes,
                connectTimeoutMillis,
                readTimeoutMillis,
                requestHeaders,
                maxRedirectHops,
                hostAllowed,
                contentTypeAllowed,
                dependencies,
                cancellation,
            )
        }
    }

    @Suppress("CyclomaticComplexMethod", "ReturnCount", "LongParameterList")
    private fun getHops(
        url: String,
        maxBodyBytes: Int,
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
        requestHeaders: Map<String, String>,
        maxRedirectHops: Int,
        hostAllowed: (URL) -> Boolean,
        contentTypeAllowed: (String?) -> Boolean,
        dependencies: SafeHttpsGetDependencies,
        cancellation: ActiveConnectionCancellation,
    ): ByteArray? {
        val original = runCatching { URL(url) }.getOrNull() ?: return null
        val requestDeadlineNanos = requestDeadlineNanos(connectTimeoutMillis, readTimeoutMillis)
        var currentSpec = url
        var hops = 0
        while (true) {
            if (cancellation.isCancelled() || deadlineExceeded(requestDeadlineNanos)) return null
            val parsed = runCatching { URL(currentSpec) }.getOrNull() ?: return null
            if (!isSafeDestination(parsed) || !hostAllowed(parsed)) return null
            val host = parsed.host
            val resolved =
                if (dependencies.remoteDns) emptyArray() else resolvePublicAddresses(host, dependencies) ?: return null

            val connection =
                dependencies.openPinnedConnection(
                    SafeHttpsPinnedRequest(
                        parsed = parsed,
                        addresses = resolved,
                        requestDeadlineNanos = requestDeadlineNanos,
                        connectTimeoutMillis = connectTimeoutMillis,
                        readTimeoutMillis = readTimeoutMillis,
                        requestHeaders = headersForHop(requestHeaders, original = original, current = parsed),
                        activate = cancellation::activate,
                        isCancelled = cancellation::isCancelled,
                    ),
                ) ?: return null
            if (!cancellation.activate(connection)) return null
            try {
                connection.readTimeout =
                    timeoutMillisWithinDeadline(readTimeoutMillis, requestDeadlineNanos) ?: return null
                val code = connection.responseCode
                if (cancellation.isCancelled()) return null
                if (deadlineExceeded(requestDeadlineNanos)) return null
                when {
                    code in 300..399 -> {
                        if (hops >= maxRedirectHops) return null
                        val location = connection.getHeaderField("Location") ?: return null
                        currentSpec = runCatching { URL(parsed, location).toString() }.getOrNull() ?: return null
                        hops += 1
                        // Revalidate every hop before either local or proxy-side resolution.
                    }
                    code !in 200..299 -> return null
                    else -> {
                        if (!contentTypeAllowed(connection.contentType)) return null
                        if (connection.contentLengthLong > maxBodyBytes) return null
                        return connection.inputStream.use { readBounded(it, maxBodyBytes, requestDeadlineNanos) }
                    }
                }
            } catch (_: IOException) {
                return null
            } finally {
                cancellation.clear(connection)
                connection.disconnect()
            }
        }
    }

    private fun isSafeDestination(url: URL): Boolean = isStandardHttps(url) && url.userInfo == null && !HostSafety.isPrivateOrLoopbackHost(url.host)

    private fun isStandardHttps(url: URL): Boolean = url.protocol.equals("https", ignoreCase = true) && (url.port == -1 || url.port == HTTPS_PORT)

    private const val HTTPS_PORT = 443

    private fun resolvePublicAddresses(
        host: String,
        dependencies: SafeHttpsGetDependencies,
    ): Array<InetAddress>? {
        if (isOnionHost(host)) return null
        return runCatching { dependencies.resolve(host) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() && it.none(HostSafety::isPrivateOrLoopbackAddress) }
    }

    internal fun headersForHop(
        requestHeaders: Map<String, String>,
        original: URL,
        current: URL,
    ): Map<String, String> {
        if (sameOrigin(original, current)) return requestHeaders
        return requestHeaders.filterKeys { it.lowercase(Locale.ROOT) !in SENSITIVE_REDIRECT_HEADERS }
    }

    private fun sameOrigin(
        first: URL,
        second: URL,
    ): Boolean =
        first.protocol.equals(second.protocol, ignoreCase = true) &&
            first.host.equals(second.host, ignoreCase = true) &&
            effectivePort(first) == effectivePort(second)

    private fun effectivePort(url: URL): Int =
        when {
            url.port != -1 -> url.port
            url.protocol.equals("https", ignoreCase = true) -> 443
            url.protocol.equals("http", ignoreCase = true) -> 80
            else -> url.defaultPort
        }

    /**
     * Connects pinned to one of the vetted addresses in [request] so the socket
     * cannot be re-steered by a second, independently-answered DNS resolution.
     * Tries each address in resolver-preference order — a dual-stack host with
     * one unreachable family still connects, mirroring the platform's own
     * fallback — advancing only on a connect-time failure. Returns the
     * connected (request-configured) connection, or null when cancelled or no
     * vetted address is reachable. Each terminal condition returns immediately
     * so a cancelled or expired request cannot advance to another address.
     */
    @Suppress("ReturnCount")
    internal fun openPinnedConnection(
        request: SafeHttpsPinnedRequest,
        connectionFactory: (
            parsed: URL,
            address: InetAddress,
            connectTimeoutMillis: Int,
            readTimeoutMillis: Int,
            requestHeaders: Map<String, String>,
        ) -> HttpURLConnection? = ::pinnedConnection,
    ): HttpURLConnection? {
        for (address in request.addresses) {
            if (request.isCancelled() || deadlineExceeded(request.requestDeadlineNanos)) return null
            val boundedConnectTimeout =
                timeoutMillisWithinDeadline(request.connectTimeoutMillis, request.requestDeadlineNanos) ?: return null
            val boundedReadTimeout =
                timeoutMillisWithinDeadline(request.readTimeoutMillis, request.requestDeadlineNanos) ?: return null
            val connection =
                connectionFactory(
                    request.parsed,
                    address,
                    boundedConnectTimeout,
                    boundedReadTimeout,
                    request.requestHeaders,
                )
                    ?: continue
            if (!request.activate(connection)) return null
            try {
                connection.connect()
                return connection
            } catch (_: IOException) {
                connection.disconnect()
                if (request.isCancelled()) return null
            }
        }
        return null
    }

    /**
     * One pinned connection attempt: the URL authority is [address]'s literal
     * (so the transport's own resolution is a parse, never a DNS query), while
     * the HTTP `Host` header, TLS SNI ([SniPinningSslSocketFactory]), and the
     * certificate hostname check ([pinnedHostnameVerifier]) all carry the
     * original hostname.
     */
    private fun pinnedConnection(
        parsed: URL,
        address: InetAddress,
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
        requestHeaders: Map<String, String>,
    ): HttpsURLConnection? {
        val host = parsed.host ?: return null
        val pinned = pinnedUrl(parsed, address) ?: return null
        val connection =
            (runCatching { pinned.openConnection(Proxy.NO_PROXY) }.getOrNull() as? HttpsURLConnection) ?: return null
        connection.connectTimeout = connectTimeoutMillis
        connection.readTimeout = readTimeoutMillis
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        requestHeaders.forEach { (name, value) ->
            connection.setRequestProperty(name, value)
        }
        // The URL authority is the IP literal, so restore the real virtual
        // host at the HTTP layer. Set last so no caller header can shadow it.
        connection.setRequestProperty("Host", host)
        connection.sslSocketFactory = SniPinningSslSocketFactory(connection.sslSocketFactory, host)
        connection.hostnameVerifier = pinnedHostnameVerifier(host)
        return connection
    }

    /**
     * [parsed] with its authority swapped for [address]'s literal, keeping
     * protocol, (already-validated) port, path, and query. IPv6 literals are
     * bracketed; a zone id is dropped (a vetted global address never carries
     * one, and it would not survive URL syntax).
     */
    internal fun pinnedUrl(
        parsed: URL,
        address: InetAddress,
    ): URL? {
        val literal = address.hostAddress?.substringBefore('%')?.takeIf { it.isNotBlank() } ?: return null
        val authority = if (address is Inet6Address) "[$literal]" else literal
        return runCatching { URL(parsed.protocol, authority, parsed.port, parsed.file) }.getOrNull()
    }

    /**
     * TLS hostname verification for a pinned connection. The stack hands the
     * verifier the connection URL's host — here the pinned IP literal — which
     * would reject every legitimate certificate, so it is ignored and the
     * platform's default verifier (OkHostnameVerifier on Android) checks the
     * session's certificate against the ORIGINAL [host] instead. This is the
     * same certificate ↔ hostname binding a non-pinned request gets; the pin
     * changes where the socket dials, never what identity is required.
     */
    internal fun pinnedHostnameVerifier(host: String): HostnameVerifier =
        HostnameVerifier { _, session ->
            HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
        }

    private fun readBounded(
        input: InputStream,
        limit: Int,
        deadlineNanos: Long,
    ): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            if (deadlineExceeded(deadlineNanos)) return null
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > limit) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    internal fun deadlineExceeded(deadlineNanos: Long): Boolean = System.nanoTime() - deadlineNanos >= 0

    internal fun timeoutMillisWithinDeadline(
        configuredTimeoutMillis: Int,
        deadlineNanos: Long,
        nowNanos: Long = System.nanoTime(),
    ): Int? {
        val remainingNanos = deadlineNanos - nowNanos
        if (remainingNanos <= 0L) return null
        val remainingMillis = TimeUnit.NANOSECONDS.toMillis(remainingNanos - 1L) + 1L
        return minOf(configuredTimeoutMillis.coerceAtLeast(1).toLong(), remainingMillis, Int.MAX_VALUE.toLong()).toInt()
    }

    /** [get] decoded as UTF-8, or null on any failure or oversize body. */
    fun getUtf8(
        url: String,
        maxBodyBytes: Int,
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
        requestHeaders: Map<String, String> = emptyMap(),
        maxRedirectHops: Int = DEFAULT_MAX_REDIRECT_HOPS,
        hostAllowed: (URL) -> Boolean = { true },
    ): String? =
        get(
            url = url,
            maxBodyBytes = maxBodyBytes,
            connectTimeoutMillis = connectTimeoutMillis,
            readTimeoutMillis = readTimeoutMillis,
            requestHeaders = requestHeaders,
            maxRedirectHops = maxRedirectHops,
            hostAllowed = hostAllowed,
        )?.toString(Charsets.UTF_8)
}

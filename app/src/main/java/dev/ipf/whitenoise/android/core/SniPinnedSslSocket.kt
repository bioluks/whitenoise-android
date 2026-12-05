package dev.ipf.whitenoise.android.core

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.channels.SocketChannel
import javax.net.ssl.HandshakeCompletedListener
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Layers TLS over the pinned TCP connection using the ORIGINAL hostname, not
 * the IP literal the connection URL carries: the hostname passed to the
 * delegate factory drives SNI and the JSSE peer identity, so the server
 * selects the right certificate and sessions cache under the name. The
 * result is wrapped in [SniPinnedSslSocket] because the platform HTTP stack
 * re-labels the socket with the URL host after this factory returns.
 */
internal class SniPinningSslSocketFactory(
    private val delegate: SSLSocketFactory,
    private val hostname: String,
) : SSLSocketFactory() {
    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(
        socket: Socket,
        host: String?,
        port: Int,
        autoClose: Boolean,
    ): Socket = pinned(delegate.createSocket(socket, hostname, port, autoClose))

    // The host argument on the non-layering variants is the pinned URL's
    // authority — the vetted IP literal, which the Socket constructors parse
    // without a DNS query — so connect the plain socket there and layer TLS
    // labeled with the real hostname on top.
    override fun createSocket(
        host: String?,
        port: Int,
    ): Socket = layered(Socket(host, port), port)

    override fun createSocket(
        host: String?,
        port: Int,
        localHost: InetAddress?,
        localPort: Int,
    ): Socket = layered(Socket(host, port, localHost, localPort), port)

    override fun createSocket(
        host: InetAddress?,
        port: Int,
    ): Socket = layered(Socket(host, port), port)

    override fun createSocket(
        address: InetAddress?,
        port: Int,
        localAddress: InetAddress?,
        localPort: Int,
    ): Socket = layered(Socket(address, port, localAddress, localPort), port)

    private fun layered(
        plain: Socket,
        port: Int,
    ): Socket = pinned(delegate.createSocket(plain, hostname, port, true))

    private fun pinned(socket: Socket): Socket = (socket as? SSLSocket)?.let { SniPinnedSslSocket(it, hostname) } ?: socket
}

/**
 * Delegating [SSLSocket] that keeps the original hostname authoritative for
 * TLS. Android's `HttpsURLConnection` stack re-labels the socket with the
 * connection URL's host after the socket factory returns
 * (`Platform.configureTlsExtensions` sets `SSLParameters.serverNames` from
 * the URL host and re-applies the parameters) — on a pinned connection that
 * would swap SNI to the IP literal, which Conscrypt then drops from the
 * ClientHello, so a multi-tenant server would present the wrong certificate.
 * Two properties of this wrapper prevent that:
 *  - [setSSLParameters] re-pins the SNI server-name list to the original
 *    hostname before delegating, so re-applied parameters keep ALPN etc. but
 *    cannot clobber the name;
 *  - it is not a Conscrypt class, so the stack's reflective
 *    `setHostname(String)` escape hatch does not exist on it (and the JDK's
 *    equivalent `SSLSocketImpl.setHost` cast fails the same way).
 *
 * Everything else — including [getSession], which the hostname verifier
 * checks the certificate through — delegates verbatim.
 */
internal class SniPinnedSslSocket(
    private val delegate: SSLSocket,
    private val hostname: String,
) : SSLSocket() {
    override fun setSSLParameters(params: SSLParameters) {
        // SNIHostName rejects non-hostname values; if the original hostname
        // is not expressible as SNI, leave the parameters as passed — the TLS
        // provider refuses to send a non-hostname SNI value anyway, which is
        // the pre-pinning behavior, never a weaker identity check.
        runCatching { params.serverNames = listOf(SNIHostName(hostname)) }
        delegate.sslParameters = params
    }

    override fun getSSLParameters(): SSLParameters = delegate.sslParameters

    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun getEnabledCipherSuites(): Array<String> = delegate.enabledCipherSuites

    override fun setEnabledCipherSuites(suites: Array<String>?) {
        delegate.enabledCipherSuites = suites
    }

    override fun getSupportedProtocols(): Array<String> = delegate.supportedProtocols

    override fun getEnabledProtocols(): Array<String> = delegate.enabledProtocols

    override fun setEnabledProtocols(protocols: Array<String>?) {
        delegate.enabledProtocols = protocols
    }

    override fun getSession(): SSLSession = delegate.session

    override fun getHandshakeSession(): SSLSession? = delegate.handshakeSession

    override fun addHandshakeCompletedListener(listener: HandshakeCompletedListener?) {
        delegate.addHandshakeCompletedListener(listener)
    }

    override fun removeHandshakeCompletedListener(listener: HandshakeCompletedListener?) {
        delegate.removeHandshakeCompletedListener(listener)
    }

    override fun startHandshake() {
        delegate.startHandshake()
    }

    override fun setUseClientMode(mode: Boolean) {
        delegate.useClientMode = mode
    }

    override fun getUseClientMode(): Boolean = delegate.useClientMode

    override fun setNeedClientAuth(need: Boolean) {
        delegate.needClientAuth = need
    }

    override fun getNeedClientAuth(): Boolean = delegate.needClientAuth

    override fun setWantClientAuth(want: Boolean) {
        delegate.wantClientAuth = want
    }

    override fun getWantClientAuth(): Boolean = delegate.wantClientAuth

    override fun setEnableSessionCreation(flag: Boolean) {
        delegate.enableSessionCreation = flag
    }

    override fun getEnableSessionCreation(): Boolean = delegate.enableSessionCreation

    override fun getApplicationProtocol(): String? = delegate.applicationProtocol

    override fun getHandshakeApplicationProtocol(): String? = delegate.handshakeApplicationProtocol

    // Socket surface: the wrapper must proxy the connected delegate, not the
    // unconnected base-class state.
    override fun connect(endpoint: SocketAddress?) {
        delegate.connect(endpoint)
    }

    override fun connect(
        endpoint: SocketAddress?,
        timeout: Int,
    ) {
        delegate.connect(endpoint, timeout)
    }

    override fun bind(bindpoint: SocketAddress?) {
        delegate.bind(bindpoint)
    }

    override fun getInetAddress(): InetAddress? = delegate.inetAddress

    override fun getLocalAddress(): InetAddress = delegate.localAddress

    override fun getPort(): Int = delegate.port

    override fun getLocalPort(): Int = delegate.localPort

    override fun getRemoteSocketAddress(): SocketAddress? = delegate.remoteSocketAddress

    override fun getLocalSocketAddress(): SocketAddress? = delegate.localSocketAddress

    override fun getChannel(): SocketChannel? = delegate.channel

    override fun getInputStream(): InputStream = delegate.inputStream

    override fun getOutputStream(): OutputStream = delegate.outputStream

    override fun setTcpNoDelay(on: Boolean) {
        delegate.tcpNoDelay = on
    }

    override fun getTcpNoDelay(): Boolean = delegate.tcpNoDelay

    override fun setSoLinger(
        on: Boolean,
        linger: Int,
    ) {
        delegate.setSoLinger(on, linger)
    }

    override fun getSoLinger(): Int = delegate.soLinger

    override fun sendUrgentData(data: Int) {
        delegate.sendUrgentData(data)
    }

    override fun setOOBInline(on: Boolean) {
        delegate.setOOBInline(on)
    }

    override fun getOOBInline(): Boolean = delegate.getOOBInline()

    override fun setSoTimeout(timeout: Int) {
        delegate.soTimeout = timeout
    }

    override fun getSoTimeout(): Int = delegate.soTimeout

    override fun setSendBufferSize(size: Int) {
        delegate.sendBufferSize = size
    }

    override fun getSendBufferSize(): Int = delegate.sendBufferSize

    override fun setReceiveBufferSize(size: Int) {
        delegate.receiveBufferSize = size
    }

    override fun getReceiveBufferSize(): Int = delegate.receiveBufferSize

    override fun setKeepAlive(on: Boolean) {
        delegate.keepAlive = on
    }

    override fun getKeepAlive(): Boolean = delegate.keepAlive

    override fun setTrafficClass(tc: Int) {
        delegate.trafficClass = tc
    }

    override fun getTrafficClass(): Int = delegate.trafficClass

    override fun setReuseAddress(on: Boolean) {
        delegate.reuseAddress = on
    }

    override fun getReuseAddress(): Boolean = delegate.reuseAddress

    override fun close() {
        delegate.close()
    }

    override fun shutdownInput() {
        delegate.shutdownInput()
    }

    override fun shutdownOutput() {
        delegate.shutdownOutput()
    }

    override fun isConnected(): Boolean = delegate.isConnected

    override fun isBound(): Boolean = delegate.isBound

    override fun isClosed(): Boolean = delegate.isClosed

    override fun isInputShutdown(): Boolean = delegate.isInputShutdown

    override fun isOutputShutdown(): Boolean = delegate.isOutputShutdown

    override fun setPerformancePreferences(
        connectionTime: Int,
        latency: Int,
        bandwidth: Int,
    ) {
        delegate.setPerformancePreferences(connectionTime, latency, bandwidth)
    }

    override fun toString(): String = delegate.toString()
}

package dev.ipf.whitenoise.android.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

/** SOCKS5 authentication is scoped to one numeric proxy and never handed to a global Authenticator. */
internal class HostSocksProxy private constructor(
    val address: InetSocketAddress,
    private val username: String,
    private val password: String,
    private val isolateCircuits: Boolean,
) {
    /** A separate SOCKS login for each host client pool, never using stored credentials when isolated. */
    fun forClient(): HostSocksProxy =
        if (isolateCircuits) {
            HostSocksProxy(address, UUID.randomUUID().toString(), UUID.randomUUID().toString(), false)
        } else {
            this
        }

    fun tunnel(
        socket: Socket,
        destination: InetSocketAddress,
    ) {
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        negotiate(input, output)
        writeDestination(output, destination)
        verifyTunnel(input)
    }

    private fun writeDestination(
        output: DataOutputStream,
        destination: InetSocketAddress,
    ) {
        // OkHttp uses a routing-only sentinel for domains, but constructs real addresses for IP literals.
        val address = destination.address ?: throw IOException("Missing SOCKS destination")
        output.write(byteArrayOf(SOCKS_VERSION, CONNECT, RESERVED))
        if (address.isAnyLocalAddress) {
            val host = destination.hostString.toByteArray(Charsets.UTF_8)
            if (host.size !in 1..MAX_FIELD_BYTES) throw IOException("Invalid SOCKS destination")
            output.writeByte(DOMAIN.toInt())
            output.writeByte(host.size)
            output.write(host)
        } else {
            val bytes = address.address
            output.writeByte(if (bytes.size == IPV4_BYTES) IPV4.toInt() else IPV6.toInt())
            output.write(bytes)
        }
        output.writeShort(destination.port)
    }

    private fun negotiate(
        input: DataInputStream,
        output: DataOutputStream,
    ) {
        val method = if (username.isEmpty()) NO_AUTH else USER_PASSWORD
        output.write(byteArrayOf(SOCKS_VERSION, 1, method))
        if (input.readByte() != SOCKS_VERSION || input.readByte() != method) {
            throw IOException("SOCKS authentication method refused")
        }
        if (method == USER_PASSWORD) {
            output.writeByte(AUTH_VERSION.toInt())
            output.writeSocksField(username)
            output.writeSocksField(password)
            if (input.readByte() != AUTH_VERSION || input.readByte() != RESERVED) {
                throw IOException("SOCKS authentication failed")
            }
        }
    }

    private fun DataOutputStream.writeSocksField(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        try {
            if (bytes.size !in 1..MAX_FIELD_BYTES) throw IOException("Invalid SOCKS credentials")
            writeByte(bytes.size)
            write(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    private fun verifyTunnel(input: DataInputStream) {
        if (input.readByte() != SOCKS_VERSION || input.readByte() != RESERVED || input.readByte() != RESERVED) {
            throw IOException("SOCKS tunnel refused")
        }
        val addressBytes =
            when (input.readByte()) {
                IPV4 -> IPV4_BYTES
                DOMAIN -> input.readUnsignedByte()
                IPV6 -> IPV6_BYTES
                else -> throw IOException("Invalid SOCKS tunnel response")
            }
        input.readFully(ByteArray(addressBytes + PORT_BYTES))
    }

    companion object {
        private const val SOCKS_VERSION: Byte = 5
        private const val AUTH_VERSION: Byte = 1
        private const val NO_AUTH: Byte = 0
        private const val USER_PASSWORD: Byte = 2
        private const val CONNECT: Byte = 1
        private const val RESERVED: Byte = 0
        private const val IPV4: Byte = 1
        private const val DOMAIN: Byte = 3
        private const val IPV6: Byte = 4
        private const val IPV4_BYTES = 4
        private const val IPV6_BYTES = 16
        private const val PORT_BYTES = 2
        private const val MAX_FIELD_BYTES = 255
        private val numericAddress = Regex("(?:[0-9.]+|[0-9a-fA-F:.]*:[0-9a-fA-F:.]+)")

        /** MDK validates the original endpoint; only a canonical numeric host reaches the platform parser. */
        fun from(policy: NetworkPolicy): HostSocksProxy? {
            val url = "http://${policy.proxyEndpoint.trim()}".toHttpUrlOrNull()
            val host = url?.host
            if (url == null || host == null || !numericAddress.matches(host)) return null
            val address = InetSocketAddress(InetAddress.getByName(host), url.port)
            return if (policy.isolateCircuits) {
                HostSocksProxy(address, "", "", true)
            } else {
                HostSocksProxy(address, policy.username, policy.password, false)
            }
        }
    }
}

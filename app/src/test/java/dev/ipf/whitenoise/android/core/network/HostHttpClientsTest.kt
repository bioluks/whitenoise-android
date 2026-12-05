package dev.ipf.whitenoise.android.core.network

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HostHttpClientsTest {
    @Test
    fun offBlocksOnionAndPrivateNamesBeforeConsultingTheResolver() {
        val direct = HostRoute(proxy = null, hasSavedPolicy = true)
        val dns = hostRouteDns(direct, Dns { error("Unsafe name reached the resolver") })
        for (host in listOf("example.OnIoN.", "example\u3002onion", "localhost")) {
            assertThrows(UnknownHostException::class.java) { dns.lookup(host) }
        }
    }

    @Test
    fun offRejectsMixedPublicAndPrivateAnswers() {
        val direct = HostRoute(proxy = null, hasSavedPolicy = true)
        val publicAddress = InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))
        val privateAddress = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1))
        val mixed = hostRouteDns(direct, Dns { listOf(publicAddress, privateAddress) })
        assertThrows(UnknownHostException::class.java) { mixed.lookup("example.test") }
        assertEquals(listOf(publicAddress), hostRouteDns(direct, Dns { listOf(publicAddress) }).lookup("example.test"))
    }

    @Test
    fun proxyDnsNeverConsultsTheSystemResolver() {
        val route = NetworkPolicy(NetworkProxyMode.REQUIRED, "127.0.0.1:9050").hostRoute(hasSavedPolicy = true)
        val dns = hostRouteDns(route, Dns { error("Proxied name reached the system resolver") })
        val routeAddress = InetSocketAddress(dns.lookup("unresolvable.onion").single(), 443)
        assertEquals("unresolvable.onion", routeAddress.hostString)
        assertThrows(UnknownHostException::class.java) { dns.lookup("localhost") }
    }

    @Test
    fun noRouteAndRetiredRoutesRefuseRequestsBeforeDns() {
        val retired = HostRoute(proxy = null, hasSavedPolicy = true).also(HostRoute::retire)
        val target = Request.Builder().url("https://example.test").build()
        for (route in listOf(null, retired)) {
            val client = OkHttpClient.Builder().applyHostRoute(route).build()
            assertThrows(IOException::class.java) { client.newCall(target).execute().close() }
        }
    }

    @Test
    fun requiredSendsOriginalOnionHostnameThroughSocks() {
        val socks = observeRefusedTunnel(NetworkProxyMode.REQUIRED, "example.onion", isolate = false)
        assertEquals(SocksRequest("proxy-user", "proxy-password", "example.onion", 443), socks)
    }

    @Test
    fun preferredDoesNotRetryDirectlyAndIsolationDoesNotSendTheStoredLogin() {
        val socks = observeRefusedTunnel(NetworkProxyMode.PREFERRED, "example.test", isolate = true)
        assertEquals("example.test", socks.host)
        assertFalse(socks.username == "proxy-user" || socks.password == "proxy-password")
    }

    private fun observeRefusedTunnel(
        mode: NetworkProxyMode,
        host: String,
        isolate: Boolean,
    ): SocksRequest {
        val executor = Executors.newSingleThreadExecutor()
        try {
            ServerSocket().use { server ->
                server.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0))
                server.soTimeout = 5_000
                val observed = executor.submit<SocksRequest> { readTunnel(server) }
                val policy = NetworkPolicy(mode, "127.0.0.1:${server.localPort}", "proxy-user", "proxy-password", isolate)
                val route = policy.hostRoute(hasSavedPolicy = true)
                val client =
                    OkHttpClient
                        .Builder()
                        .applyHostRoute(route)
                        .connectTimeout(2, TimeUnit.SECONDS)
                        .build()
                val target = Request.Builder().url("https://$host").build()
                val failure = assertThrows(IOException::class.java) { client.newCall(target).execute().close() }
                assertEquals("SOCKS tunnel refused", failure.message)
                return observed.get(5, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdownNow()
        }
    }

    private fun readTunnel(server: ServerSocket): SocksRequest =
        server.accept().use { socket ->
            socket.soTimeout = 2_000
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            assertEquals(listOf<Byte>(5, 1, 2), input.readNBytes(3).toList())
            output.write(byteArrayOf(5, 2))
            assertEquals(1, input.readUnsignedByte())
            val username = input.readField()
            val password = input.readField()
            output.write(byteArrayOf(1, 0))
            assertEquals(listOf<Byte>(5, 1, 0, 3), input.readNBytes(4).toList())
            val host = input.readField()
            val port = input.readUnsignedShort()
            output.write(byteArrayOf(5, 4, 0, 1, 0, 0, 0, 0, 0, 0))
            SocksRequest(username, password, host, port)
        }

    private fun DataInputStream.readField(): String = readNBytes(readUnsignedByte()).toString(Charsets.UTF_8)

    private data class SocksRequest(
        val username: String,
        val password: String,
        val host: String,
        val port: Int,
    )
}

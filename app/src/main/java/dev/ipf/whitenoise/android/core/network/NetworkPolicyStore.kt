package dev.ipf.whitenoise.android.core.network

import android.content.Context
import dev.ipf.whitenoise.android.state.AndroidKeystoreSecretKeyProvider
import java.io.IOException

/** Process-wide policy backed by device-local encrypted storage. Call load/save off Main. */
class NetworkPolicyStore(
    context: Context,
) {
    private val persistence = NetworkPolicyPersistence(context.noBackupFilesDir, keyProvider)

    /** Only a missing record means the default. Unreadable or unauthenticated data throws. */
    fun load(): NetworkPolicy = synchronized(lock) { persistence.load() ?: NetworkPolicy() }

    /** Persists explicit consent (including OFF), then installs the route for native and host traffic. */
    @Suppress("TooGenericExceptionCaught") // Restore the prior record on any storage or native installation failure.
    fun save(policy: NetworkPolicy) {
        synchronized(lock) {
            MarmotNetworkPolicyBridge.validate(policy)
            val route = policy.hostRoute(hasSavedPolicy = true)
            val previous = persistence.readRecord()
            val sealed = persistence.seal(policy)
            val oldRoute = HostNetworkPolicy.beginTransition()
            try {
                persistence.writeRecord(sealed)
                MarmotNetworkPolicyBridge.install(policy)
            } catch (error: Exception) {
                // Validation errors never mutate MDK; restoring the prior record also covers a failed disk sync.
                val restored = runCatching { persistence.writeRecord(previous) }.onFailure(error::addSuppressed)
                if (restored.isSuccess) {
                    HostNetworkPolicy.install(oldRoute?.let { HostRoute(it.proxy, it.hasSavedPolicy) })
                }
                throw error
            }
            HostNetworkPolicy.install(route)
        }
    }

    /** Must complete before constructing any native client. Leaves host egress blocked on failure. */
    internal fun installIfNeeded(): HostRoute =
        synchronized(lock) {
            HostNetworkPolicy.current ?: run {
                val stored = persistence.load()
                val policy = stored ?: NetworkPolicy()
                MarmotNetworkPolicyBridge.validate(policy)
                val route = policy.hostRoute(hasSavedPolicy = stored != null)
                MarmotNetworkPolicyBridge.install(policy)
                HostNetworkPolicy.install(route)
                route
            }
        }

    private companion object {
        val lock = Any()
        val keyProvider = AndroidKeystoreSecretKeyProvider("whitenoise.network_policy.aes.v1")
    }
}

internal fun NetworkPolicy.hostRoute(hasSavedPolicy: Boolean): HostRoute {
    val proxy = if (mode == NetworkProxyMode.OFF) null else HostSocksProxy.from(this)
    if (mode != NetworkProxyMode.OFF && proxy == null) throw IOException("Invalid SOCKS proxy endpoint")
    return HostRoute(proxy, hasSavedPolicy)
}

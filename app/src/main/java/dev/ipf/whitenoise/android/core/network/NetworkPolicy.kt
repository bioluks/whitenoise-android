package dev.ipf.whitenoise.android.core.network

import dev.ipf.marmotkit.NetworkChecker
import dev.ipf.marmotkit.NetworkPolicyFfi
import dev.ipf.marmotkit.NetworkProxyModeFfi
import dev.ipf.marmotkit.networkStatus
import dev.ipf.marmotkit.setNetworkPolicy
import dev.ipf.marmotkit.validateNetworkPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class NetworkProxyMode {
    OFF,
    PREFERRED,
    REQUIRED,
}

data class NetworkPolicy(
    val mode: NetworkProxyMode = NetworkProxyMode.OFF,
    val proxyEndpoint: String = "",
    val username: String = "",
    val password: String = "",
    val isolateCircuits: Boolean = true,
) {
    // Policies can be passed through UI state and diagnostics; never print credentials.
    override fun toString(): String = "NetworkPolicy(mode=$mode, isolateCircuits=$isolateCircuits)"
}

enum class NetworkRouteState {
    DIRECT,
    PENDING,
    PROXIED,
    DEGRADED,
    BLOCKED,
}

enum class NetworkCheckOutcome {
    DIRECT,
    TOR,
    PROXY_NOT_TOR,
    PROXY_UNREACHABLE,
    AUTHENTICATION_FAILED,
    PROXY_COULD_NOT_CONNECT,
    TIMED_OUT,
    INVALID_RESPONSE,
}

data class NetworkCheckResult(
    val outcome: NetworkCheckOutcome,
    val latencyMs: ULong?,
)

object MarmotNetworkPolicyBridge {
    /** Validates without changing the installed route or sending traffic. */
    fun validate(policy: NetworkPolicy) {
        nativeNetworkCall { validateNetworkPolicy(policy.toFfi()) }
    }

    /** Checks only the candidate route. Does not change the installed policy. */
    suspend fun check(policy: NetworkPolicy): NetworkCheckResult =
        withContext(Dispatchers.IO) {
            nativeNetworkCall {
                NetworkChecker().use { checker ->
                    val result = checker.check(policy.toFfi())
                    NetworkCheckResult(NetworkCheckOutcome.valueOf(result.outcome.name), result.latencyMs)
                }
            }
        }

    /** Reads the live MDK route without probing; unavailable before policy installation. */
    fun status(): NetworkRouteState? =
        runCatching {
            networkStatus().takeIf { it.hostConfigured }?.let { NetworkRouteState.valueOf(it.route.name) }
        }.getOrNull()

    internal fun install(policy: NetworkPolicy) {
        nativeNetworkCall { setNetworkPolicy(policy.toFfi()) }
    }
}

private inline fun <T> nativeNetworkCall(block: () -> T): T =
    try {
        block()
    } catch (error: LinkageError) {
        throw IllegalStateException("Marmot network policy is unavailable", error)
    }

private fun NetworkPolicy.toFfi() =
    NetworkPolicyFfi(
        mode = NetworkProxyModeFfi.valueOf(mode.name),
        proxyEndpoint = proxyEndpoint,
        username = username,
        password = password,
        isolateCircuits = isolateCircuits,
    )

package dev.ipf.whitenoise.android.core.network

import dev.ipf.whitenoise.android.core.HostSafety
import java.io.Closeable
import java.io.IOException

internal object HostNetworkPolicy {
    @Volatile
    var current: HostRoute? = null
        private set

    // Writes are serialized by NetworkPolicyStore. Quiesce host traffic before changing MDK's route.
    fun beginTransition(): HostRoute? =
        current.also { route ->
            current = null
            route?.retire()
        }

    fun install(route: HostRoute?) {
        current = route
    }
}

internal class HostRoute(
    val proxy: HostSocksProxy?,
    val hasSavedPolicy: Boolean,
) {
    private val active = mutableSetOf<() -> Unit>()
    private var retired = false

    /** Keeps connections, including an in-flight redirect or body read, cancellable on policy change. */
    fun track(cancel: () -> Unit): Closeable? =
        synchronized(active) {
            if (retired) return null
            active.add(cancel)
            Closeable { synchronized(active) { active.remove(cancel) } }
        }

    fun retire() {
        val cancellations =
            synchronized(active) {
                retired = true
                active.toList().also { active.clear() }
            }
        cancellations.forEach { cancel -> runCatching(cancel) }
    }
}

/** A saved policy admits account-free checks; otherwise consult the local account inventory. */
internal suspend fun HostRoute?.allowsAutomaticEgress(hasAccount: suspend () -> Boolean): Boolean = this != null && (hasSavedPolicy || hasAccount())

internal fun isOnionHost(host: String): Boolean {
    val name = HostSafety.canonicalizeHostLiteral(host.trim()).trimEnd('.')
    return name.equals("onion", ignoreCase = true) || name.endsWith(".onion", ignoreCase = true)
}

internal fun HostRoute.requireTracked(cancel: () -> Unit): Closeable = track(cancel) ?: throw IOException("Network route changed")

package dev.ipf.whitenoise.android.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.core.network.MarmotNetworkPolicyBridge
import dev.ipf.whitenoise.android.core.network.NetworkRouteState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val RoutePollMs = 2_000L

/** Read-only foreground polling: status makes no connections and never includes credentials. */
@Composable
internal fun rememberNetworkRoute(): NetworkRouteState? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var route by remember(lifecycle) { mutableStateOf<NetworkRouteState?>(null) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                route = withContext(Dispatchers.IO) { MarmotNetworkPolicyBridge.status() }
                delay(RoutePollMs)
            }
        }
    }
    return route
}

@StringRes
internal fun networkRouteWarningRes(route: NetworkRouteState?): Int? =
    when (route) {
        NetworkRouteState.DEGRADED -> R.string.network_route_degraded
        NetworkRouteState.BLOCKED -> R.string.network_route_blocked
        else -> null
    }

@StringRes
internal fun networkRouteLabelRes(route: NetworkRouteState?): Int =
    when (route) {
        NetworkRouteState.DIRECT -> R.string.network_route_direct
        NetworkRouteState.PENDING -> R.string.network_route_pending
        NetworkRouteState.PROXIED -> R.string.network_route_proxied
        NetworkRouteState.DEGRADED -> R.string.network_route_degraded
        NetworkRouteState.BLOCKED -> R.string.network_route_blocked
        null -> R.string.relay_list_status_unavailable
    }

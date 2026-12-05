package dev.ipf.whitenoise.android.updates

import android.content.Context
import android.net.ConnectivityManager
import dev.ipf.whitenoise.android.WhiteNoiseApplication
import dev.ipf.whitenoise.android.core.MarmotClient
import dev.ipf.whitenoise.android.core.network.HostRoute
import dev.ipf.whitenoise.android.core.network.NetworkPolicyStore
import dev.ipf.whitenoise.android.core.network.allowsAutomaticEgress
import dev.ipf.whitenoise.android.state.isSignedInSigningAccount
import dev.ipf.whitenoise.android.state.readLocalAccounts
import kotlinx.coroutines.CompletableDeferred
import java.io.File

/** Shares a single fetch across the worker and lifecycle repositories without creating an unowned scope. */
internal object AppUpdateAdmission {
    private val lock = Any()
    private var inFlight: CompletableDeferred<Unit>? = null

    /**
     * Only the first eligible caller owns the fetch. Cancelling a joiner leaves it running; cancelling
     * the owner cancels its waiters and releases admission for the next call. Timing is read under the
     * same lock as flight creation, so queued automatic callers cannot race a just-persisted outcome.
     */
    @Suppress("TooGenericExceptionCaught") // Every owner outcome must release and complete its waiters.
    suspend fun run(
        shouldStart: () -> Boolean,
        check: suspend () -> Unit,
    ): Boolean {
        var owner = false
        val flight =
            synchronized(lock) {
                inFlight?.takeUnless { it.isCompleted } ?: run {
                    if (!shouldStart()) return false
                    CompletableDeferred<Unit>().also {
                        inFlight = it
                        owner = true
                    }
                }
            }
        if (owner) {
            try {
                check()
                flight.complete(Unit)
            } catch (error: Throwable) {
                flight.completeExceptionally(error)
                throw error
            } finally {
                synchronized(lock) {
                    if (inFlight === flight) inFlight = null
                }
            }
        } else {
            flight.await()
        }
        return true
    }
}

/** Matches the worker's connected constraint and metered Data Saver restriction for every automatic caller. */
internal suspend fun automaticUpdateNetworkAllowed(
    context: Context,
    installRoute: () -> HostRoute = { NetworkPolicyStore(context).installIfNeeded() },
    hasAccount: suspend () -> Boolean = { hasAdmittedUpdateAccount(context) },
): Boolean {
    if (!updateConnectivityAllowed(context)) return false
    return installRoute().allowsAutomaticEgress(hasAccount)
}

private suspend fun hasAdmittedUpdateAccount(context: Context): Boolean {
    val app = context as? WhiteNoiseApplication ?: return false
    // A cold worker may inspect an existing local root, but must not create one just to poll Zapstore.
    if (!File(app.filesDir, MarmotClient.ROOT_DIRECTORY).isDirectory) return false
    return readLocalAccounts(app) { runtime ->
        runtime.listAccounts().any { account ->
            val isSigning = account.isSignedInSigningAccount() && !account.unlinked
            isSigning &&
                !runtime.onboardingRecoveryRequired(account.label) &&
                runtime.onboardingSnapshot(account.label)?.let { it.ready && !it.cancellationPending } != false
        }
    }
}

private fun updateConnectivityAllowed(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val restricted =
        manager.isActiveNetworkMetered &&
            manager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    return manager.activeNetwork != null && !restricted
}

/** A wall-clock correction must not strand a persisted check in the future indefinitely. */
internal fun updateIntervalElapsed(
    nowMillis: Long,
    lastMillis: Long,
    intervalMillis: Long,
): Boolean = lastMillis <= 0L || nowMillis < lastMillis || nowMillis - lastMillis >= intervalMillis

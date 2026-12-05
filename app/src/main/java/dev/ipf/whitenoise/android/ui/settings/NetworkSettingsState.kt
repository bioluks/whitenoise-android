package dev.ipf.whitenoise.android.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.core.network.MarmotNetworkPolicyBridge
import dev.ipf.whitenoise.android.core.network.NetworkCheckResult
import dev.ipf.whitenoise.android.core.network.NetworkPolicy
import dev.ipf.whitenoise.android.core.network.NetworkProxyMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Draft fields deliberately use no SaveableStateRegistry, including during configuration changes. */
@Stable
internal class NetworkSettingsState(
    private val initial: NetworkPolicy,
    replacing: Boolean = false,
    allowInitialOffSave: Boolean = false,
    private val validate: (NetworkPolicy) -> Unit = MarmotNetworkPolicyBridge::validate,
    private val check: suspend (NetworkPolicy) -> NetworkCheckResult = MarmotNetworkPolicyBridge::check,
) {
    private var saved by mutableStateOf(initial.takeUnless { replacing })
    private var initialOffSave by mutableStateOf(allowInitialOffSave && initial.mode == NetworkProxyMode.OFF)
    var mode by mutableStateOf(initial.mode)
    var isolateCircuits by mutableStateOf(initial.isolateCircuits)
    val endpoint = TextFieldState(initial.proxyEndpoint)
    val username = TextFieldState(initial.username)
    val password = TextFieldState(initial.password)
    var work by mutableStateOf<NetworkSettingsWork?>(null)
        private set
    private var feedback by mutableStateOf<NetworkSettingsFeedback?>(null)
    val shownFeedback get() = feedback?.takeIf { it.policy == candidate() }
    val hasChanges get() = candidate() != (saved ?: initial)
    val replacing get() = saved == null
    val canSave get() = work == null && (hasChanges || replacing || initialOffSave)
    val proxyEditable get() = work == null && mode != NetworkProxyMode.OFF
    val credentialsEditable get() = proxyEditable && !isolateCircuits

    private fun candidate() =
        NetworkPolicy(
            mode = mode,
            proxyEndpoint = endpoint.text.toString().trim(),
            username = if (!isolateCircuits && mode != NetworkProxyMode.OFF) username.text.toString() else "",
            password = if (!isolateCircuits && mode != NetworkProxyMode.OFF) password.text.toString() else "",
            isolateCircuits = isolateCircuits,
        )

    fun selectPreset(preset: NetworkPreset) {
        val current = endpoint.text.toString().trim()
        val address = preset.endpoint ?: ""
        val alreadyCustom = preset == NetworkPreset.Custom && NetworkPreset.entries.none { it.endpoint == current }
        if (current == address || alreadyCustom) return
        endpoint.setTextAndPlaceCursorAtEnd(address)
        // A preset must not take credentials for one SOCKS server to another.
        username.setTextAndPlaceCursorAtEnd("")
        password.setTextAndPlaceCursorAtEnd("")
    }

    fun discard() {
        val saved = saved ?: initial
        mode = saved.mode
        isolateCircuits = saved.isolateCircuits
        endpoint.setTextAndPlaceCursorAtEnd(saved.proxyEndpoint)
        username.setTextAndPlaceCursorAtEnd(saved.username)
        password.setTextAndPlaceCursorAtEnd(saved.password)
        feedback = null
    }

    suspend fun test() =
        perform(NetworkSettingsWork.Testing) { policy ->
            NetworkSettingsFeedback(NetworkSettingsWork.Testing, policy, result = check(policy))
        }

    suspend fun save(persist: (NetworkPolicy) -> Unit) =
        perform(NetworkSettingsWork.Saving) { policy ->
            withContext(Dispatchers.IO) { persist(policy) }
            username.setTextAndPlaceCursorAtEnd(policy.username)
            password.setTextAndPlaceCursorAtEnd(policy.password)
            initialOffSave = false
            saved = policy
            NetworkSettingsFeedback(NetworkSettingsWork.Saving, policy, R.string.network_settings_saved)
        }

    private suspend fun perform(
        action: NetworkSettingsWork,
        run: suspend (NetworkPolicy) -> NetworkSettingsFeedback,
    ) {
        val allowed = if (action == NetworkSettingsWork.Saving) canSave else proxyEditable
        if (!allowed) return
        val policy = candidate()
        work = action
        feedback = null
        try {
            val valid = networkOperation { validate(policy) } != null
            feedback =
                if (valid) {
                    run(policy)
                } else {
                    NetworkSettingsFeedback(action, policy, R.string.network_settings_invalid, isError = true)
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Native/storage exceptions are not safe to display or log with proxy credentials in scope.
            val message =
                if (action == NetworkSettingsWork.Saving) R.string.network_settings_save_failed else R.string.network_test_failed
            feedback = NetworkSettingsFeedback(action, policy, message, isError = true)
        } finally {
            work = null
        }
    }
}

internal enum class NetworkSettingsWork { Testing, Saving }

internal class NetworkSettingsFeedback(
    val work: NetworkSettingsWork,
    val policy: NetworkPolicy,
    @param:StringRes val message: Int? = null,
    val result: NetworkCheckResult? = null,
    val isError: Boolean = false,
)

internal enum class NetworkPreset(
    @param:StringRes val label: Int,
    val endpoint: String?,
) {
    Orbot(R.string.network_preset_orbot, "127.0.0.1:9050"),
    TorBrowser(R.string.network_preset_tor_browser, "127.0.0.1:9150"),
    Custom(R.string.network_preset_custom, null),
}

/** Run synchronous bridge and store operations off main, preserving cancellation and not retaining exceptions. */
internal suspend fun <T : Any> networkOperation(block: () -> T): T? =
    try {
        withContext(Dispatchers.IO) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

package dev.ipf.whitenoise.android.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.core.network.NetworkPolicy
import dev.ipf.whitenoise.android.core.network.NetworkPolicyStore
import dev.ipf.whitenoise.android.core.network.NetworkProxyMode
import dev.ipf.whitenoise.android.ui.IncognitoKeyboardScope
import dev.ipf.whitenoise.android.ui.common.WhiteNoiseAlertDialog
import dev.ipf.whitenoise.android.ui.common.WhiteNoiseButton
import dev.ipf.whitenoise.android.ui.common.WindowSecureFlag
import dev.ipf.whitenoise.android.ui.theme.WhiteNoiseSpacing
import kotlinx.coroutines.launch

/** The same device-level editor is available with or without an account. */
@Composable
@Suppress("FunctionNaming")
internal fun NetworkSettingsScreen(
    onBack: () -> Unit,
    onOpenNotifications: (() -> Unit)? = null,
    allowInitialOffSave: Boolean = false,
) {
    val context = LocalContext.current.applicationContext
    var state by remember(context) { mutableStateOf<NetworkSettingsState?>(null) }
    var loadFailed by remember(context) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val current = state
    val exit = rememberNetworkExit(current)
    WindowSecureFlag()
    BackHandler { exit(onBack) }
    LaunchedEffect(context, loadFailed) {
        if (!loadFailed && state == null) {
            val policy = networkOperation { NetworkPolicyStore(context).load() }
            state = policy?.let { NetworkSettingsState(it, allowInitialOffSave = allowInitialOffSave) }
            loadFailed = policy == null
        }
    }
    SettingsScaffold(
        title = stringResource(R.string.network_settings),
        onBack = { exit(onBack) },
        modifier = Modifier.testTag("settings.network"),
        bottomBar = {
            if (current != null) {
                NetworkSaveAction(current) {
                    focus.clearFocus()
                    scope.launch { current.save { NetworkPolicyStore(context).save(it) } }
                }
            }
        },
    ) {
        if (current == null) {
            NetworkLoadState(loadFailed, onRetry = { loadFailed = false }) {
                state = NetworkSettingsState(NetworkPolicy(mode = NetworkProxyMode.REQUIRED), replacing = true)
            }
        } else {
            IncognitoKeyboardScope(enabled = true) {
                NetworkSettingsForm(
                    current,
                    onOpenNotifications?.let { action -> { exit(action) } },
                    onTest = {
                        focus.clearFocus()
                        scope.launch { current.test() }
                    },
                )
            }
        }
    }
}

@Composable
private fun rememberNetworkExit(state: NetworkSettingsState?): (() -> Unit) -> Unit {
    var discardAction by remember(state) { mutableStateOf<(() -> Unit)?>(null) }
    discardAction?.let { action ->
        NetworkDiscardDialog(onDismiss = { discardAction = null }) {
            discardAction = null
            state?.discard()
            action()
        }
    }
    return { action ->
        when {
            state?.work == NetworkSettingsWork.Saving -> Unit
            state?.hasChanges == true -> discardAction = action
            else -> action()
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkSaveAction(
    state: NetworkSettingsState,
    onSave: () -> Unit,
) {
    SettingsBottomAction {
        Column(verticalArrangement = Arrangement.spacedBy(WhiteNoiseSpacing.Related)) {
            state.shownFeedback?.takeIf { it.work == NetworkSettingsWork.Saving }?.let { NetworkFeedback(it) }
            WhiteNoiseButton(
                onClick = onSave,
                modifier = Modifier.fillMaxWidth().testTag("settings.network.save"),
                enabled = state.canSave,
                loading = state.work == NetworkSettingsWork.Saving,
                loadingLabel = stringResource(R.string.network_settings_saving),
            ) { Text(stringResource(R.string.save)) }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkLoadState(
    failed: Boolean,
    onRetry: () -> Unit,
    onReplace: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = WhiteNoiseSpacing.Section),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(WhiteNoiseSpacing.Related),
    ) {
        if (failed) {
            SettingsCallout(stringResource(R.string.network_settings_load_failed), isError = true)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            TextButton(onClick = onReplace) { Text(stringResource(R.string.network_settings_replace)) }
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkDiscardDialog(
    onDismiss: () -> Unit,
    onDiscard: () -> Unit,
) {
    WhiteNoiseAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folder_discard_title)) },
        text = { Text(stringResource(R.string.network_settings_discard_detail)) },
        confirmButton = {
            TextButton(onClick = { close(onDiscard) }, enabled = acceptsInput) { Text(stringResource(R.string.discard)) }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = acceptsInput) { Text(stringResource(R.string.cancel)) } },
    )
}

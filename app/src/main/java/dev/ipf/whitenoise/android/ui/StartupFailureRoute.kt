package dev.ipf.whitenoise.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.diagnostics.StartupDiagnostics
import dev.ipf.whitenoise.android.diagnostics.shareStartupDiagnostics
import dev.ipf.whitenoise.android.state.AppPhase
import dev.ipf.whitenoise.android.state.WhiteNoiseAppState
import dev.ipf.whitenoise.android.ui.common.StartupFailureScreen
import dev.ipf.whitenoise.android.ui.settings.NetworkSettingsScreen
import kotlinx.coroutines.launch

@Composable
@Suppress("FunctionNaming")
internal fun StartupFailureRoute(
    appState: WhiteNoiseAppState,
    phase: AppPhase.Failed,
    onRetry: () -> Unit,
) {
    var editingNetwork by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    if (editingNetwork) {
        NetworkSettingsScreen(onBack = { editingNetwork = false })
    } else {
        StartupFailureScreen(
            title = stringResource(R.string.white_noise_couldnt_start),
            error = phase.error,
            onShareDiagnostics =
                if (StartupDiagnostics.enabled) {
                    {
                        scope.launch {
                            shareStartupDiagnostics(context) {
                                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                    appState.phase == phase &&
                                    !appState.appLock.screenVisible
                            }
                        }
                    }
                } else {
                    null
                },
            onRetry = onRetry,
            onOpenNetwork = { editingNetwork = true },
        )
    }
}

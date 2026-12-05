package dev.ipf.whitenoise.android.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.ipf.whitenoise.android.audio.VoiceRecordingController
import dev.ipf.whitenoise.android.state.WhiteNoiseAppState
import dev.ipf.whitenoise.android.ui.conversation.PlaybackTransportBar
import dev.ipf.whitenoise.android.ui.conversation.messages.ForwardOperationStatusHost
import dev.ipf.whitenoise.android.ui.settings.networkRouteWarningRes
import dev.ipf.whitenoise.android.ui.settings.rememberNetworkRoute

internal class MainShellTopStrips(
    val consumesStatusBars: Boolean,
    val content: @Composable () -> Unit,
)

@Composable
internal fun mainShellTopStrips(
    appState: WhiteNoiseAppState,
    voiceCapsule: VoiceRecordingController?,
    playbackVisible: Boolean,
    onPlaybackClick: () -> Unit,
    onOpenNetwork: (() -> Unit)?,
): MainShellTopStrips {
    val forwardVisible by appState.forwarding.visible.collectAsState(initial = false)
    val warning =
        if (onOpenNetwork != null && !appState.appLock.screenVisible) {
            networkRouteWarningRes(rememberNetworkRoute())
        } else {
            null
        }
    val existingStrips = forwardVisible || voiceCapsule != null || playbackVisible
    return MainShellTopStrips(existingStrips || warning != null) {
        ForwardOperationStatusHost(appState)
        if (voiceCapsule != null) PersistentVoiceCapture(voiceCapsule, padStatusBars = !forwardVisible)
        if (playbackVisible) {
            Box(if (forwardVisible || voiceCapsule != null) Modifier else Modifier.statusBarsPadding()) {
                PlaybackTransportBar(appState, onBodyClick = onPlaybackClick)
            }
        }
        if (warning != null && onOpenNetwork != null) {
            NetworkRouteStrip(warning, padStatusBars = !existingStrips, onClick = onOpenNetwork)
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkRouteStrip(
    label: Int,
    padStatusBars: Boolean,
    onClick: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        val statusInset = if (padStatusBars) Modifier.statusBarsPadding() else Modifier
        TextButton(
            onClick = onClick,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(statusInset)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .testTag("network.route.warning")
                    .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(stringResource(label), color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

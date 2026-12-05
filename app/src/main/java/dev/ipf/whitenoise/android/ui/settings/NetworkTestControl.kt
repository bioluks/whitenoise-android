package dev.ipf.whitenoise.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.core.network.NetworkCheckOutcome
import dev.ipf.whitenoise.android.ui.common.WhiteNoiseCallout
import dev.ipf.whitenoise.android.ui.common.WhiteNoiseOutlinedButton
import dev.ipf.whitenoise.android.ui.theme.WhiteNoiseSpacing

@Composable
@Suppress("FunctionNaming")
internal fun NetworkTestControl(
    state: NetworkSettingsState,
    onTest: () -> Unit,
) {
    SettingsSearchRowReveal("test") {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = WhiteNoiseSpacing.CompactScreenMargin),
            verticalArrangement = Arrangement.spacedBy(WhiteNoiseSpacing.Related),
        ) {
            WhiteNoiseOutlinedButton(
                onClick = onTest,
                modifier =
                    Modifier.fillMaxWidth().testTag("settings.network.test").semantics { liveRegion = LiveRegionMode.Polite },
                enabled = state.proxyEditable,
            ) {
                val label = if (state.work == NetworkSettingsWork.Testing) R.string.network_testing else R.string.network_test
                Text(stringResource(label))
            }
            Text(
                stringResource(R.string.network_test_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.shownFeedback?.takeIf { it.work == NetworkSettingsWork.Testing }?.let { NetworkFeedback(it) }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun NetworkFeedback(feedback: NetworkSettingsFeedback) {
    val result = feedback.result
    val outcome = result?.outcome
    val text = outcome?.let { stringResource(it.labelRes()) } ?: feedback.message?.let { stringResource(it) } ?: return
    val latency = result?.latencyMs?.let { stringResource(R.string.network_test_latency, it.toLong()) }
    WhiteNoiseCallout(
        text = if (latency == null) text else latency,
        title = text.takeIf { latency != null },
        isError = feedback.isError || outcome?.isFailure == true,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

private val NetworkCheckOutcome.isFailure: Boolean
    get() = this != NetworkCheckOutcome.TOR && this != NetworkCheckOutcome.DIRECT

private fun NetworkCheckOutcome.labelRes(): Int =
    when (this) {
        NetworkCheckOutcome.DIRECT -> R.string.network_test_direct
        NetworkCheckOutcome.TOR -> R.string.network_test_tor
        NetworkCheckOutcome.PROXY_NOT_TOR -> R.string.network_test_not_tor
        NetworkCheckOutcome.PROXY_UNREACHABLE -> R.string.network_test_unreachable
        NetworkCheckOutcome.AUTHENTICATION_FAILED -> R.string.network_test_auth_failed
        NetworkCheckOutcome.PROXY_COULD_NOT_CONNECT -> R.string.network_test_connect_failed
        NetworkCheckOutcome.TIMED_OUT -> R.string.network_test_timed_out
        NetworkCheckOutcome.INVALID_RESPONSE -> R.string.network_test_invalid_response
    }

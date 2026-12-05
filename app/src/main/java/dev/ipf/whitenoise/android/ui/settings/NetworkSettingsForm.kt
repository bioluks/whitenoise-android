package dev.ipf.whitenoise.android.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.core.network.NetworkProxyMode
import dev.ipf.whitenoise.android.ui.common.ChoiceDialog
import dev.ipf.whitenoise.android.ui.navigation.SettingsDetail
import dev.ipf.whitenoise.android.ui.theme.WhiteNoiseSpacing

@Composable
@Suppress("FunctionNaming")
internal fun NetworkSettingsForm(
    state: NetworkSettingsState,
    onOpenNotifications: (() -> Unit)?,
    onTest: () -> Unit,
) {
    val route = rememberNetworkRoute()
    SettingsList(listTag = "settings.network.list") {
        if (state.replacing) {
            item { SettingsCallout(stringResource(R.string.network_settings_replacement_detail), isError = true) }
        }
        item {
            SettingsCallout(
                text = stringResource(networkRouteLabelRes(route)),
                title = stringResource(R.string.status),
                isError = networkRouteWarningRes(route) != null,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        item(key = "search.Network.mode") { NetworkModeControl(state) }
        item(key = "search.Network.preset") { NetworkPresetControl(state) }
        item(key = "search.Network.endpoint") { NetworkEndpointControl(state) }
        item(key = "search.Network.security") { NetworkIsolationControl(state) }
        item(key = "search.Network.username") { NetworkUsernameControl(state) }
        item(key = "search.Network.password") { NetworkPasswordControl(state) }
        item(key = "search.Network.test") { NetworkTestControl(state, onTest) }
        item(key = "search.Network.previews") { NetworkPreviewRecommendation(onOpenNotifications, state.work == null) }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkModeControl(state: NetworkSettingsState) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.network_proxy_mode)
    val labels = NetworkProxyMode.entries.associateWith { stringResource(it.labelRes()) }
    val descriptions = NetworkProxyMode.entries.associateWith { stringResource(it.detailRes()) }
    SettingsGroup(destination = SettingsDetail.Network, surface = "mode") {
        row("mode") { context ->
            SettingsLink(
                context = context,
                title = title,
                value = labels.getValue(state.mode),
                subtitle = descriptions.getValue(state.mode),
                onClick = { open = true },
                enabled = state.work == null,
                leading = { SettingsLeadingIcon(R.drawable.ic_settings_cell_tower) },
            )
        }
    }
    if (open) {
        ChoiceDialog(
            title = title,
            values = NetworkProxyMode.entries,
            selected = state.mode,
            label = labels::getValue,
            onDismiss = { open = false },
            onSelect = {
                state.mode = it
                open = false
            },
            subtitle = descriptions::getValue,
        )
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkPresetControl(state: NetworkSettingsState) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.network_proxy_preset)
    val labels = NetworkPreset.entries.associateWith { stringResource(it.label) }
    val selected =
        NetworkPreset.entries.firstOrNull {
            it.endpoint ==
                state.endpoint.text
                    .toString()
                    .trim()
        } ?: NetworkPreset.Custom
    SettingsGroup(surface = "preset") {
        row("preset") { context ->
            SettingsLink(
                context = context,
                title = title,
                value = labels.getValue(selected),
                onClick = { open = true },
                enabled = state.proxyEditable,
                leading = null,
            )
        }
    }
    if (open) {
        ChoiceDialog(
            title = title,
            values = NetworkPreset.entries,
            selected = selected,
            label = labels::getValue,
            onDismiss = { open = false },
            onSelect = {
                state.selectPreset(it)
                open = false
            },
            subtitle = { it.endpoint },
        )
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkIsolationControl(state: NetworkSettingsState) {
    SettingsGroup(surface = "isolation") {
        row("isolation") { context ->
            SettingsSwitch(
                context = context,
                title = stringResource(R.string.network_isolation),
                subtitle = stringResource(R.string.network_isolation_detail),
                checked = state.isolateCircuits,
                onCheckedChange = { state.isolateCircuits = it },
                enabled = state.proxyEditable,
                leading = null,
            )
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NetworkPreviewRecommendation(
    onOpenNotifications: (() -> Unit)?,
    enabled: Boolean,
) {
    Column {
        SettingsCallout(stringResource(R.string.network_hide_previews))
        if (onOpenNotifications != null) {
            SettingsGroup(Modifier.padding(top = WhiteNoiseSpacing.Related)) {
                row("previews") { context ->
                    SettingsLink(
                        context = context,
                        title = stringResource(R.string.notification_show_previews),
                        onClick = onOpenNotifications,
                        enabled = enabled,
                        leading = { SettingsLeadingIcon(R.drawable.ic_settings_notifications) },
                    )
                }
            }
        }
    }
}

private fun NetworkProxyMode.labelRes(): Int =
    when (this) {
        NetworkProxyMode.OFF -> R.string.network_mode_off
        NetworkProxyMode.PREFERRED -> R.string.network_mode_preferred
        NetworkProxyMode.REQUIRED -> R.string.network_mode_required
    }

private fun NetworkProxyMode.detailRes(): Int =
    when (this) {
        NetworkProxyMode.OFF -> R.string.network_mode_off_detail
        NetworkProxyMode.PREFERRED -> R.string.network_mode_preferred_detail
        NetworkProxyMode.REQUIRED -> R.string.network_mode_required_detail
    }

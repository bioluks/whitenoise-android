package dev.ipf.whitenoise.android.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.ui.common.WhiteNoiseSecureTextField
import dev.ipf.whitenoise.android.ui.common.WhiteNoiseTextField
import dev.ipf.whitenoise.android.ui.theme.WhiteNoiseSpacing

private val ProxyInputOptions =
    KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)

@Composable
@Suppress("FunctionNaming")
internal fun NetworkEndpointControl(state: NetworkSettingsState) {
    SettingsSearchRowReveal("endpoint", modifier = networkFieldModifier()) {
        WhiteNoiseTextField(
            state = state.endpoint,
            modifier = Modifier.fillMaxWidth().testTag("settings.network.endpoint"),
            enabled = state.proxyEditable,
            label = { Text(stringResource(R.string.network_proxy_endpoint)) },
            supportingText = { Text(stringResource(R.string.network_proxy_endpoint_help)) },
            keyboardOptions = ProxyInputOptions,
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun NetworkUsernameControl(state: NetworkSettingsState) {
    SettingsSearchRowReveal("username", modifier = networkFieldModifier()) {
        WhiteNoiseTextField(
            state = state.username,
            modifier = Modifier.fillMaxWidth().testTag("settings.network.username"),
            enabled = state.credentialsEditable,
            label = { Text(stringResource(R.string.network_proxy_username)) },
            keyboardOptions = ProxyInputOptions,
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun NetworkPasswordControl(state: NetworkSettingsState) {
    SettingsSearchRowReveal("password", modifier = networkFieldModifier()) {
        WhiteNoiseSecureTextField(
            state = state.password,
            modifier = Modifier.fillMaxWidth().testTag("settings.network.password"),
            enabled = state.credentialsEditable,
            label = { Text(stringResource(R.string.password)) },
            supportingText = { Text(stringResource(R.string.network_proxy_credentials_help)) },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            textObfuscationMode = TextObfuscationMode.Hidden,
        )
    }
}

private fun networkFieldModifier() = Modifier.fillMaxWidth().padding(horizontal = WhiteNoiseSpacing.CompactScreenMargin)

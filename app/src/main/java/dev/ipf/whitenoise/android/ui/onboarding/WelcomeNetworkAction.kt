package dev.ipf.whitenoise.android.ui.onboarding

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.ui.settings.networkRouteWarningRes
import dev.ipf.whitenoise.android.ui.settings.rememberNetworkRoute
import dev.ipf.whitenoise.android.ui.theme.WhiteNoiseSpacing

@Composable
@Suppress("FunctionNaming")
internal fun WelcomeNetworkAction(
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val warning = networkRouteWarningRes(rememberNetworkRoute())
    TextButton(
        onClick = onClick,
        enabled = enabled,
        // A full 48 dp target, like Sign In and Sign Up above it.
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .testTag("onboarding.welcome.network")
                .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(stringResource(warning ?: R.string.network_settings))
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun WelcomeMark(modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val availableHeight = (maxHeight - WhiteNoiseSpacing.CompactScreenMargin * 2).coerceAtLeast(0.dp)
        val markWidth =
            minOf(maxWidth.coerceAtMost(OnboardingMaxContentWidth) * 0.5f, availableHeight * WelcomeMarkAspectRatio)
        Icon(
            painterResource(R.drawable.ic_white_noise_mark),
            stringResource(R.string.app_name),
            modifier = Modifier.size(markWidth, markWidth / WelcomeMarkAspectRatio).testTag("onboarding.welcome.mark"),
        )
    }
}

private const val WelcomeMarkAspectRatio = 598f / 460f

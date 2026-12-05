package dev.ipf.whitenoise.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import dev.ipf.whitenoise.android.ui.navigation.SettingsDetail
import dev.ipf.whitenoise.android.ui.theme.WhiteNoiseSpacing

/** A hub section: one connected, unheaded group of its rows. */
@Composable
@Suppress("FunctionNaming")
internal fun SettingsHubSection(
    group: SettingsHomeGroup,
    onOpenDetail: (SettingsDetail) -> Unit,
) {
    Column(
        modifier = Modifier.testTag("settings.section.${group.section.name}"),
        verticalArrangement = Arrangement.spacedBy(WhiteNoiseSpacing.Related),
    ) {
        SettingsGroup {
            group.rows.forEach { entry ->
                row(entry.name) { context ->
                    SettingsLink(
                        context = context,
                        title = stringResource(entry.titleRes),
                        routeKey = entry.detail,
                        onClick = { onOpenDetail(entry.detail) },
                        explanation = stringResource(entry.explanationRes),
                        leading = {
                            SettingsLeadingIcon(entry.iconRes, testTag = "settings.icon.${entry.iconTag}")
                        },
                    )
                }
            }
        }
    }
}

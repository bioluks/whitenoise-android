package dev.ipf.whitenoise.android.ui.settings

import dev.ipf.whitenoise.android.R

internal fun settingsHomeSearchEntries(): List<SettingsSearchEntry> =
    SettingsHomeRow.entries.map { row ->
        SettingsSearchEntry(
            id = "home.${row.name}",
            titleRes = row.titleRes,
            categoryRes = row.section.searchCategoryRes ?: R.string.settings,
            destination = row.detail,
            aliasesRes = R.string.network_settings_explanation.takeIf { row == SettingsHomeRow.Network },
            accountRequired = row.section == SettingsHomeSection.Profile,
        )
    }

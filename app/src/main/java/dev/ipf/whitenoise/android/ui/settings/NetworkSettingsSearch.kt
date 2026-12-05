package dev.ipf.whitenoise.android.ui.settings

import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.ui.navigation.SettingsDetail

internal fun networkSettingsSearchEntries(): List<SettingsSearchEntry> =
    listOf(
        networkEntry("mode", "mode", R.string.network_proxy_mode, R.string.network_settings_explanation),
        networkEntry("preset", "preset", R.string.network_proxy_preset, R.string.network_preset_orbot),
        networkEntry("endpoint", "endpoint", R.string.network_proxy_endpoint),
        networkEntry("isolation", "security", R.string.network_isolation),
        networkEntry("username", "username", R.string.network_proxy_username),
        networkEntry("password", "password", R.string.password),
        networkEntry("test", "test", R.string.network_test),
        networkEntry("previews", "previews", R.string.notification_show_previews),
    )

private fun networkEntry(
    row: String,
    item: String,
    title: Int,
    summary: Int? = null,
) = hubEntry("Network.$row", title, R.string.network_settings, SettingsDetail.Network, "search.Network.$item", row, summary)

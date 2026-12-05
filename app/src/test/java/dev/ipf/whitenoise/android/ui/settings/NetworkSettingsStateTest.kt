package dev.ipf.whitenoise.android.ui.settings

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.ipf.whitenoise.android.R
import dev.ipf.whitenoise.android.core.network.NetworkCheckOutcome
import dev.ipf.whitenoise.android.core.network.NetworkCheckResult
import dev.ipf.whitenoise.android.core.network.NetworkPolicy
import dev.ipf.whitenoise.android.core.network.NetworkProxyMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkSettingsStateTest {
    @Test
    fun failedSaveKeepsDraftAndAllowsRetry() =
        runTest {
            val state = NetworkSettingsState(NetworkPolicy(), validate = {})
            state.mode = NetworkProxyMode.REQUIRED
            state.selectPreset(NetworkPreset.Orbot)
            state.save { throw IOException("proxy credential must not surface") }

            assertTrue(state.hasChanges)
            assertTrue(state.canSave)
            assertEquals(NetworkProxyMode.REQUIRED, state.mode)
            assertEquals(R.string.network_settings_save_failed, state.shownFeedback?.message)

            var installed: NetworkPolicy? = null
            state.save { installed = it }
            assertEquals(NetworkProxyMode.REQUIRED, installed?.mode)
            assertEquals("127.0.0.1:9050", installed?.proxyEndpoint)
            assertFalse(state.hasChanges)
            assertEquals(R.string.network_settings_saved, state.shownFeedback?.message)
        }

    @Test
    fun testUsesDraftWithoutInstallingItAndResultDoesNotDescribeAnEditedDraft() =
        runTest {
            val state =
                NetworkSettingsState(
                    NetworkPolicy(),
                    validate = {},
                    check = { draft ->
                        assertEquals(NetworkProxyMode.REQUIRED, draft.mode)
                        assertEquals("127.0.0.1:9150", draft.proxyEndpoint)
                        NetworkCheckResult(NetworkCheckOutcome.TOR, 24uL)
                    },
                )
            state.mode = NetworkProxyMode.REQUIRED
            state.selectPreset(NetworkPreset.TorBrowser)
            state.test()

            assertTrue(state.hasChanges)
            assertEquals(NetworkCheckOutcome.TOR, state.shownFeedback?.result?.outcome)
            state.endpoint.setTextAndPlaceCursorAtEnd("192.168.1.20:9050")
            assertNull(state.shownFeedback)
            state.discard()
            assertEquals(NetworkProxyMode.OFF, state.mode)
            assertFalse(state.hasChanges)
        }

    @Test
    fun newPresetDoesNotReuseCredentialsFromAnUnrelatedProxy() =
        runTest {
            val initial =
                NetworkPolicy(
                    mode = NetworkProxyMode.REQUIRED,
                    proxyEndpoint = "192.168.1.20:9050",
                    username = "test-user",
                    password = "test-password",
                    isolateCircuits = false,
                )
            val state = NetworkSettingsState(initial, validate = {})
            state.selectPreset(NetworkPreset.Orbot)
            var installed: NetworkPolicy? = null
            state.save { installed = it }
            assertEquals("", installed?.username)
            assertEquals("", installed?.password)
        }

    @Test
    fun invalidDraftIsNeitherTestedNorSaved() =
        runTest {
            val state =
                NetworkSettingsState(
                    NetworkPolicy(),
                    validate = { throw IllegalArgumentException() },
                    check = { error("Invalid draft reached the proxy check") },
                )
            state.mode = NetworkProxyMode.REQUIRED
            state.test()
            assertEquals(R.string.network_settings_invalid, state.shownFeedback?.message)
            state.save { error("Invalid draft reached persistence") }
            assertEquals(R.string.network_settings_invalid, state.shownFeedback?.message)
            assertTrue(state.hasChanges)
        }

    @Test
    fun welcomeCanExplicitlySaveOffWithoutChangingAnyFields() =
        runTest {
            val state = NetworkSettingsState(NetworkPolicy(), allowInitialOffSave = true, validate = {})
            assertFalse(state.hasChanges)
            assertTrue(state.canSave)
            var installed: NetworkPolicy? = null
            state.save { installed = it }
            assertEquals(NetworkProxyMode.OFF, installed?.mode)
            assertFalse(state.canSave)
        }
}

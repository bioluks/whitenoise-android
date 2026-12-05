package dev.ipf.whitenoise.android.core.network

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostNetworkPolicyTest {
    @Test
    fun automaticUpdatesNeedAnInstalledAndAdmittedRoute() =
        runTest {
            val unset: HostRoute? = null
            val default = HostRoute(proxy = null, hasSavedPolicy = false)
            val saved = HostRoute(proxy = null, hasSavedPolicy = true)
            assertFalse(unset.allowsAutomaticEgress { error("Route is not installed") })
            assertFalse(default.allowsAutomaticEgress { false })
            assertTrue(default.allowsAutomaticEgress { true })
            assertTrue(saved.allowsAutomaticEgress { error("Saved route does not require an account") })
        }

    @Test
    fun onionRecognitionDoesNotDependOnDns() {
        listOf("onion", "example.OnIoN...", "example\u3002onion\uff0e", "example.ｏｎｉｏｎ").forEach { host ->
            assertTrue(isOnionHost(host))
        }
        assertFalse(isOnionHost("onion.example"))
    }

    @Test
    fun policyDiagnosticsDoNotPrintCredentialsOrEndpoint() {
        val policy = NetworkPolicy(NetworkProxyMode.REQUIRED, "127.0.0.1:9050", "test-user", "test-secret")
        assertFalse(policy.toString().contains("127.0.0.1"))
        assertFalse(policy.toString().contains("test-user"))
        assertFalse(policy.toString().contains("test-secret"))
    }

    @Test
    fun manualRetirementRevokesAlreadyAdmittedWorkAndRejectsNewWork() {
        val route = HostRoute(proxy = null, hasSavedPolicy = false)
        var cancelled = 0
        val active = route.track { cancelled++ }
        route.track { error("Finished work must not be cancelled") }?.close()
        route.retire()
        assertEquals(1, cancelled)
        assertNull(route.track { error("Rejected work was never started") })
        active?.close()
    }
}

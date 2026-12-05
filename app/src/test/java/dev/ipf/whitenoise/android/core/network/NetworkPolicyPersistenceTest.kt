package dev.ipf.whitenoise.android.core.network

import dev.ipf.whitenoise.android.state.SecureStoreKeyProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class NetworkPolicyPersistenceTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun requiredPolicyRestartsWithItsEncryptedCredentials() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val first = NetworkPolicyPersistence(folder.root, keyProvider(key))
        val policy = NetworkPolicy(NetworkProxyMode.REQUIRED, "127.0.0.1:9050", "proxy-user", "proxy-password", false)
        first.writeRecord(first.seal(policy))

        val restarted = NetworkPolicyPersistence(folder.root, keyProvider(key))
        assertEquals(policy, restarted.load())
        val disk = checkNotNull(restarted.readRecord()).toString(Charsets.ISO_8859_1)
        assertFalse(disk.contains(policy.password))
        assertFalse(disk.contains(policy.username))
    }

    @Test
    fun unreadableCredentialsCannotBeMistakenForAnUnsetPolicy() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val persistence = NetworkPolicyPersistence(folder.root, keyProvider(key))
        assertNull(persistence.load())
        val sealed = persistence.seal(NetworkPolicy(NetworkProxyMode.REQUIRED, "127.0.0.1:9050"))
        sealed[sealed.lastIndex] = (sealed.last().toInt() xor 1).toByte()
        persistence.writeRecord(sealed)
        assertThrows(GeneralSecurityException::class.java) { persistence.load() }
    }

    private fun keyProvider(key: SecretKey): SecureStoreKeyProvider =
        object : SecureStoreKeyProvider {
            override fun secretKey() = key
        }
}

package dev.ipf.whitenoise.android.core.network

import dev.ipf.whitenoise.android.state.SecureStoreKeyProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** Single authenticated record so an incomplete write cannot turn a proxy policy into OFF. */
internal class NetworkPolicyPersistence(
    private val directory: File,
    private val keyProvider: SecureStoreKeyProvider,
) {
    private val record = directory.resolve("network-policy-v1.bin").toPath()

    fun load(): NetworkPolicy? = readRecord()?.let(::open)

    fun readRecord(): ByteArray? =
        try {
            Files.readAllBytes(record)
        } catch (_: NoSuchFileException) {
            null
        }

    fun writeRecord(sealed: ByteArray?) {
        if (sealed == null) {
            if (Files.deleteIfExists(record)) syncDirectory()
            return
        }
        val staging = Files.createTempFile(directory.toPath(), "network-policy-", ".tmp")
        try {
            FileOutputStream(staging.toFile()).use { stream ->
                stream.write(sealed)
                stream.fd.sync()
            }
            Files.move(staging, record, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            syncDirectory()
        } finally {
            Files.deleteIfExists(staging)
        }
    }

    private fun syncDirectory() {
        FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }

    fun seal(policy: NetworkPolicy): ByteArray {
        val encoded =
            JSONObject()
                .put("mode", policy.mode.name)
                .put("endpoint", policy.proxyEndpoint)
                .put("username", policy.username)
                .put("password", policy.password)
                .put("isolate", policy.isolateCircuits)
                .toString()
                .toByteArray(Charsets.UTF_8)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, keyProvider.secretKey())
            cipher.iv + cipher.doFinal(encoded)
        } finally {
            encoded.fill(0)
        }
    }

    private fun open(sealed: ByteArray): NetworkPolicy {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.secretKey(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        val plaintext = cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
        return try {
            val json = JSONObject(plaintext.toString(Charsets.UTF_8))
            NetworkPolicy(
                mode = NetworkProxyMode.valueOf(json.getString("mode")),
                proxyEndpoint = json.getString("endpoint"),
                username = json.getString("username"),
                password = json.getString("password"),
                isolateCircuits = json.getBoolean("isolate"),
            )
        } finally {
            plaintext.fill(0)
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

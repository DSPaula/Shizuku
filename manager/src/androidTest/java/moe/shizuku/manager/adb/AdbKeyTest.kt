package moe.shizuku.manager.adb

import android.util.Base64
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import javax.crypto.Cipher
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec

@RunWith(AndroidJUnit4::class)
class AdbKeyTest {

    @Test
    fun identitySurvivesReconstructionAndSignsTokens() {
        val store = MemoryAdbKeyStore().apply {
            putString(MODE_KEY, MODE_SOFTWARE)
        }

        val first = AdbKey(store, "device@test")
        val publicKeyBefore = first.publicKeyForAuthentication()
        val challenge = "adb-auth-token-test".toByteArray(Charsets.UTF_8)
        val token = java.security.MessageDigest.getInstance("SHA-1").digest(challenge)
        val signature = first.signToken(token)

        assertNotNull(store.get())
        assertNotNull(store.getString(SOFTWARE_KEY))
        assertEquals(MODE_SOFTWARE, store.getString(MODE_KEY))

        val restored = AdbKey(store, "device@test")
        assertArrayEquals(publicKeyBefore, restored.publicKeyForAuthentication())

        val verifier = java.security.Signature.getInstance("SHA1withRSA")
        verifier.initVerify(decodeAdbPublicKey(publicKeyBefore))
        verifier.update(challenge)
        assertTrue(verifier.verify(signature))
    }

    @Test
    fun modifiedCiphertextIsRejectedWithoutReplacingIdentity() {
        val store = MemoryAdbKeyStore().apply {
            putString(MODE_KEY, MODE_SOFTWARE)
        }
        AdbKey(store, "device@test")

        val original = requireNotNull(store.get())
        assertTrue(original.size > 28)

        val corrupted = original.copyOf().also {
            it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
        }
        store.put(corrupted)

        assertThrows(GeneralSecurityException::class.java) {
            AdbKey(store, "device@test")
        }
        assertArrayEquals(corrupted, store.get())
    }

    @Test
    fun missingSoftwareEncryptionKeyDoesNotReplaceStoredIdentity() {
        val store = MemoryAdbKeyStore().apply {
            putString(MODE_KEY, MODE_SOFTWARE)
            put(byteArrayOf(1, 2, 3, 4))
        }
        val before = store.get()

        assertThrows(GeneralSecurityException::class.java) {
            AdbKey(store, "device@test")
        }
        assertArrayEquals(before, store.get())
    }

    private fun decodeAdbPublicKey(encoded: ByteArray): RSAPublicKey {
        val base64 = encoded.toString(Charsets.US_ASCII).substringBefore(' ')
        val binary = Base64.decode(base64, Base64.NO_WRAP)
        require(binary.size == 524)

        fun littleEndianInteger(offset: Int, size: Int): BigInteger =
            BigInteger(1, binary.copyOfRange(offset, offset + size).reversedArray())

        val modulus = littleEndianInteger(8, 256)
        val exponent = BigInteger.valueOf(readLittleEndianInt(binary, 520).toLong())

        return KeyFactory.getInstance("RSA").generatePublic(
            RSAPublicKeySpec(modulus, exponent)
        ) as RSAPublicKey
    }

    private fun readLittleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private class MemoryAdbKeyStore : AdbKeyStore {
        private var ciphertext: ByteArray? = null
        private val strings = mutableMapOf<String, String>()

        override fun put(bytes: ByteArray) {
            ciphertext = bytes.copyOf()
        }

        override fun get(): ByteArray? = ciphertext?.copyOf()

        override fun getString(key: String): String? = strings[key]

        override fun putString(key: String, value: String) {
            strings[key] = value
        }
    }

    private companion object {
        const val MODE_KEY = "adbkey_encryption_mode"
        const val SOFTWARE_KEY = "adbkey_software_key"
        const val MODE_SOFTWARE = "software"
    }
}

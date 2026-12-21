package com.morogoyo.ideavault.core.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM helpers used to wrap database and blob keys. Android Keystore
 * supplies the wrapping key on device; this class stays JVM-pure so :core
 * unit tests can cover wrap/unwrap without platform APIs (A14).
 */
object AesGcm {
    const val KEY_BYTES: Int = 32
    const val NONCE_BYTES: Int = 12
    const val TAG_BITS: Int = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun randomKey(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    fun encrypt(key: ByteArray, plaintext: ByteArray, aad: ByteArray = ByteArray(0), random: SecureRandom = SecureRandom()): ByteArray {
        require(key.size == KEY_BYTES) { "AES-256-GCM requires a 32-byte key" }
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return nonce + ciphertext
    }

    fun decrypt(key: ByteArray, payload: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(key.size == KEY_BYTES) { "AES-256-GCM requires a 32-byte key" }
        require(payload.size > NONCE_BYTES) { "ciphertext is too short" }
        val nonce = payload.copyOfRange(0, NONCE_BYTES)
        val ciphertext = payload.copyOfRange(NONCE_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }
}

data class WrappedKey(
    val nonceAndCiphertext: ByteArray,
) {
    fun toStorageBytes(): ByteArray = nonceAndCiphertext

    companion object {
        fun fromStorageBytes(bytes: ByteArray): WrappedKey = WrappedKey(bytes)
    }

    override fun equals(other: Any?): Boolean =
        other is WrappedKey && nonceAndCiphertext.contentEquals(other.nonceAndCiphertext)

    override fun hashCode(): Int = nonceAndCiphertext.contentHashCode()
}

interface KeyWrapper {
    fun wrap(rawKey: ByteArray): WrappedKey
    fun unwrap(wrapped: WrappedKey): ByteArray
}

class SoftwareKeyWrapper(
    wrappingKey: ByteArray,
) : KeyWrapper {
    private val key = wrappingKey.copyOf()

    init {
        require(key.size == AesGcm.KEY_BYTES) { "wrapping key must be 32 bytes" }
    }

    override fun wrap(rawKey: ByteArray): WrappedKey =
        WrappedKey(AesGcm.encrypt(key, rawKey, aad = WRAP_AAD))

    override fun unwrap(wrapped: WrappedKey): ByteArray =
        AesGcm.decrypt(key, wrapped.nonceAndCiphertext, aad = WRAP_AAD)

    companion object {
        val WRAP_AAD: ByteArray = "idea-vault-key-wrap-v1".toByteArray(Charsets.UTF_8)
    }
}

/**
 * Keystore policy recorded in :core so tests can assert A14 without importing
 * Android Keystore APIs.
 */
object KeystoreWrapPolicy {
    const val ALGORITHM: String = "AES"
    const val BLOCK_MODE: String = "GCM"
    const val KEY_SIZE_BITS: Int = 256
    const val USER_AUTHENTICATION_REQUIRED: Boolean = false
    const val USE_ENCRYPTED_SHARED_PREFERENCES: Boolean = false
    const val PREFER_STRONGBOX: Boolean = true
}

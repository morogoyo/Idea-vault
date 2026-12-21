package com.morogoyo.ideavault.data

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.morogoyo.ideavault.core.crypto.KeyWrapper
import com.morogoyo.ideavault.core.crypto.KeystoreWrapPolicy
import com.morogoyo.ideavault.core.crypto.SoftwareKeyWrapper
import com.morogoyo.ideavault.core.crypto.WrappedKey
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps random data keys with an Android Keystore AES-256-GCM key (A14).
 * The wrapping key is not user-auth-bound.
 */
class AndroidKeystoreKeyWrapper(
    private val alias: String = DB_WRAP_ALIAS,
) : KeyWrapper {
    override fun wrap(rawKey: ByteArray): WrappedKey {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(SoftwareKeyWrapper.WRAP_AAD)
        val ciphertext = cipher.doFinal(rawKey)
        return WrappedKey(cipher.iv + ciphertext)
    }

    override fun unwrap(wrapped: WrappedKey): ByteArray {
        val payload = wrapped.nonceAndCiphertext
        require(payload.size > 12) { "wrapped key is too short" }
        val nonce = payload.copyOfRange(0, 12)
        val ciphertext = payload.copyOfRange(12, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, nonce))
        cipher.updateAAD(SoftwareKeyWrapper.WRAP_AAD)
        return cipher.doFinal(ciphertext)
    }

    fun usedStrongBox(): Boolean = strongBoxUsed

    private fun secretKey(): SecretKey {
        synchronized(KEY_LOCK) {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(alias, null) as? SecretKey
            if (existing != null) return existing
            val preferStrongBox = KeystoreWrapPolicy.PREFER_STRONGBOX &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
            return generateKey(preferStrongBox = preferStrongBox)
        }
    }

    private fun generateKey(preferStrongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        if (preferStrongBox) {
            try {
                generator.init(spec(strongBox = true))
                strongBoxUsed = true
                return generator.generateKey()
            } catch (_: Exception) {
                strongBoxUsed = false
            }
        }
        generator.init(spec(strongBox = false))
        return generator.generateKey()
    }

    private fun spec(strongBox: Boolean): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KeystoreWrapPolicy.KEY_SIZE_BITS)
            .setUserAuthenticationRequired(KeystoreWrapPolicy.USER_AUTHENTICATION_REQUIRED)
            .setRandomizedEncryptionRequired(true)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        return builder.build()
    }

    companion object {
        const val DB_WRAP_ALIAS = "idea_vault_db_wrap"
        const val BLOB_WRAP_ALIAS = "idea_vault_blob_wrap"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private val KEY_LOCK = Any()
        @Volatile
        private var strongBoxUsed: Boolean = false
    }
}

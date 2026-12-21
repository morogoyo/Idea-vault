package com.morogoyo.ideavault.core.backup

import com.morogoyo.ideavault.core.crypto.AesGcm
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class BackupCryptoException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

data class BackupKeyMaterial(
    val dataKey: ByteArray,
    val recoveryKeyFormatted: String,
    val manifest: BackupManifest,
) {
    fun wipe() {
        dataKey.fill(0)
    }
}

/**
 * Client-side backup encryption (A10, A11, D4). Objects use AES-256-GCM with a
 * unique nonce and the object path as associated data so relocating ciphertext
 * fails authentication.
 */
object BackupCrypto {
    private val MANIFEST_MAC_INFO = "idea-vault-manifest-mac-v1".toByteArray(Charsets.UTF_8)
    private val WRAP_AAD_PASSPHRASE = "idea-vault-bdk-wrap-passphrase-v1".toByteArray(Charsets.UTF_8)
    private val WRAP_AAD_RECOVERY = "idea-vault-bdk-wrap-recovery-v1".toByteArray(Charsets.UTF_8)

    fun createEncryptedMaterial(
        passphrase: String,
        devices: List<com.morogoyo.ideavault.core.DeviceId>,
        random: SecureRandom = SecureRandom(),
        parallelism: Int = Argon2idFloor.DEFAULT_PARALLELISM,
    ): BackupKeyMaterial {
        require(passphrase.isNotBlank()) { "backup passphrase must not be blank" }
        val dataKey = AesGcm.randomKey(random)
        val recovery = RecoveryKey.generate(random)
        val passphraseParams = Argon2idFloor.production(Argon2idFloor.randomSalt(random), parallelism)
        val recoveryParams = Argon2idFloor.production(Argon2idFloor.randomSalt(random), parallelism)
        val passphraseMaster = Argon2idKdf.derive(passphrase, passphraseParams)
        val recoveryMaster = Argon2idKdf.derive(RecoveryKey.normalize(recovery), recoveryParams)
        try {
            val unsigned = BackupManifest(
                encryptionEnabled = true,
                argon2id = passphraseParams,
                recoveryArgon2id = recoveryParams,
                passphraseWrappedDataKeyBase64 = Base64.getEncoder()
                    .encodeToString(AesGcm.encrypt(passphraseMaster, dataKey, WRAP_AAD_PASSPHRASE, random)),
                recoveryWrappedDataKeyBase64 = Base64.getEncoder()
                    .encodeToString(AesGcm.encrypt(recoveryMaster, dataKey, WRAP_AAD_RECOVERY, random)),
                devices = devices,
                authenticationTagBase64 = "pending",
            )
            val signed = unsigned.copy(authenticationTagBase64 = authenticate(unsigned, dataKey))
            return BackupKeyMaterial(dataKey = dataKey, recoveryKeyFormatted = recovery, manifest = signed)
        } finally {
            passphraseMaster.fill(0)
            recoveryMaster.fill(0)
        }
    }

    fun createUnencryptedManifest(devices: List<com.morogoyo.ideavault.core.DeviceId>): BackupManifest {
        val unsigned = BackupManifest(
            encryptionEnabled = false,
            argon2id = null,
            recoveryArgon2id = null,
            passphraseWrappedDataKeyBase64 = null,
            recoveryWrappedDataKeyBase64 = null,
            devices = devices,
            authenticationTagBase64 = "pending",
        )
        return unsigned.copy(authenticationTagBase64 = checksumUnencrypted(unsigned))
    }

    fun unlockWithPassphrase(manifest: BackupManifest, passphrase: String): ByteArray {
        requireEncrypted(manifest)
        val params = manifest.argon2id ?: throw BackupCryptoException("manifest is missing Argon2id parameters")
        val wrapped = manifest.passphraseWrappedDataKeyBase64
            ?: throw BackupCryptoException("manifest is missing the passphrase-wrapped data key")
        return unwrap(passphrase, params, wrapped, WRAP_AAD_PASSPHRASE, "wrong passphrase")
    }

    fun unlockWithRecovery(manifest: BackupManifest, recoverySecret: String): ByteArray {
        requireEncrypted(manifest)
        val params = manifest.recoveryArgon2id
            ?: throw BackupCryptoException("manifest is missing recovery Argon2id parameters")
        val wrapped = manifest.recoveryWrappedDataKeyBase64
            ?: throw BackupCryptoException("manifest is missing the recovery-wrapped data key")
        val normalized = try {
            RecoveryKey.normalize(recoverySecret)
        } catch (error: RuntimeException) {
            throw BackupCryptoException("wrong recovery secret", error)
        }
        return unwrap(normalized, params, wrapped, WRAP_AAD_RECOVERY, "wrong recovery secret")
    }

    fun verifyManifest(manifest: BackupManifest, dataKey: ByteArray?) {
        val expected = manifest.authenticationTagBase64
            ?: throw BackupCryptoException("manifest is missing an authentication tag")
        val actual = if (manifest.encryptionEnabled) {
            require(dataKey != null) { "encrypted manifests require the backup data key to verify" }
            authenticate(manifest.copy(authenticationTagBase64 = null), dataKey)
        } else {
            checksumUnencrypted(manifest.copy(authenticationTagBase64 = null))
        }
        if (!MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), actual.toByteArray(Charsets.UTF_8))) {
            throw BackupCryptoException("manifest authentication failed")
        }
        if (manifest.formatVersion > BackupFormat.VERSION) {
            throw BackupCryptoException("backup format is newer than this app")
        }
    }

    fun encryptObject(dataKey: ByteArray, path: String, plaintext: ByteArray, random: SecureRandom = SecureRandom()): ByteArray =
        AesGcm.encrypt(dataKey, plaintext, aad = path.toByteArray(Charsets.UTF_8), random = random)

    fun decryptObject(dataKey: ByteArray, path: String, ciphertext: ByteArray): ByteArray =
        try {
            AesGcm.decrypt(dataKey, ciphertext, aad = path.toByteArray(Charsets.UTF_8))
        } catch (error: Exception) {
            throw BackupCryptoException("object authentication failed", error)
        }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    private fun unwrap(
        secret: String,
        params: Argon2idParams,
        wrappedBase64: String,
        aad: ByteArray,
        failure: String,
    ): ByteArray {
        val master = try {
            Argon2idKdf.derive(secret, params)
        } catch (error: Exception) {
            throw BackupCryptoException(failure, error)
        }
        return try {
            AesGcm.decrypt(master, Base64.getDecoder().decode(wrappedBase64), aad)
        } catch (error: Exception) {
            throw BackupCryptoException(failure, error)
        } finally {
            master.fill(0)
        }
    }

    private fun requireEncrypted(manifest: BackupManifest) {
        if (!manifest.encryptionEnabled) {
            throw BackupCryptoException("backup is not encrypted")
        }
    }

    private fun authenticate(manifest: BackupManifest, dataKey: ByteArray): String {
        val macKey = hmac(dataKey, MANIFEST_MAC_INFO)
        return try {
            Base64.getEncoder().encodeToString(hmac(macKey, ManifestCodec.canonicalBytes(manifest)))
        } finally {
            macKey.fill(0)
        }
    }

    /**
     * Unencrypted manifests carry a public checksum only. Anyone can recompute it,
     * so it detects accidental corruption and is not an authenticity proof.
     */
    private fun checksumUnencrypted(manifest: BackupManifest): String {
        val publicKey = "idea-vault-unencrypted-manifest-v1".toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(hmac(publicKey, ManifestCodec.canonicalBytes(manifest)))
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }
}

package com.morogoyo.ideavault.core.backup

import com.morogoyo.ideavault.core.DeviceId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    @Test
    fun argon2idFloorRejectsWeakParameters() {
        val thrownMemory = runCatching {
            Argon2idParams(memoryKib = 16 * 1024, iterations = 3, parallelism = 1, saltBase64 = "c2FsdA==")
        }.exceptionOrNull()
        val thrownIterations = runCatching {
            Argon2idParams(memoryKib = 64 * 1024, iterations = 2, parallelism = 1, saltBase64 = "c2FsdA==")
        }.exceptionOrNull()
        val thrownParallel = runCatching {
            Argon2idParams(memoryKib = 64 * 1024, iterations = 3, parallelism = 8, saltBase64 = "c2FsdA==")
        }.exceptionOrNull()
        assertTrue(thrownMemory is IllegalArgumentException)
        assertTrue(thrownIterations is IllegalArgumentException)
        assertTrue(thrownParallel is IllegalArgumentException)
    }

    @Test
    fun encryptDecryptRoundTripAndPathBoundAad() {
        val material = BackupCrypto.createEncryptedMaterial("correct horse battery", listOf(DeviceId("tablet-a")))
        val path = BackupLayout.changePath(DeviceId("tablet-a"), 1)
        val cipher = BackupCrypto.encryptObject(material.dataKey, path, "secret-idea".toByteArray())
        assertArrayEquals("secret-idea".toByteArray(), BackupCrypto.decryptObject(material.dataKey, path, cipher))
        val swapped = runCatching {
            BackupCrypto.decryptObject(material.dataKey, BackupLayout.blobPath("a".repeat(64)), cipher)
        }.exceptionOrNull()
        assertTrue(swapped is BackupCryptoException)
        material.wipe()
    }

    @Test
    fun tamperedCiphertextFailsClosed() {
        val material = BackupCrypto.createEncryptedMaterial("correct horse battery", listOf(DeviceId("tablet-a")))
        val path = BackupLayout.snapshotPath(DeviceId("tablet-a"), 1L)
        val cipher = BackupCrypto.encryptObject(material.dataKey, path, "snapshot".toByteArray())
        cipher[cipher.lastIndex] = (cipher.last().toInt() xor 0x01).toByte()
        val thrown = runCatching { BackupCrypto.decryptObject(material.dataKey, path, cipher) }.exceptionOrNull()
        assertTrue(thrown is BackupCryptoException)
        material.wipe()
    }

    @Test
    fun wrongPassphraseAndWrongRecoveryFailClosed() {
        val material = BackupCrypto.createEncryptedMaterial("correct horse battery", listOf(DeviceId("tablet-a")))
        val wrongPass = runCatching {
            BackupCrypto.unlockWithPassphrase(material.manifest, "nope")
        }.exceptionOrNull()
        val wrongRecovery = runCatching {
            BackupCrypto.unlockWithRecovery(material.manifest, RecoveryKey.generate())
        }.exceptionOrNull()
        assertTrue(wrongPass is BackupCryptoException)
        assertTrue(wrongRecovery is BackupCryptoException)
        val unlocked = BackupCrypto.unlockWithPassphrase(material.manifest, "correct horse battery")
        assertArrayEquals(material.dataKey, unlocked)
        val recovered = BackupCrypto.unlockWithRecovery(material.manifest, material.recoveryKeyFormatted)
        assertArrayEquals(material.dataKey, recovered)
        material.wipe()
    }

    @Test
    fun tamperedManifestFailsClosed() {
        val material = BackupCrypto.createEncryptedMaterial("correct horse battery", listOf(DeviceId("tablet-a")))
        BackupCrypto.verifyManifest(material.manifest, material.dataKey)
        val tampered = material.manifest.copy(encryptionEnabled = false, authenticationTagBase64 = material.manifest.authenticationTagBase64)
        val thrown = runCatching { BackupCrypto.verifyManifest(tampered, material.dataKey) }.exceptionOrNull()
        assertTrue(thrown is BackupCryptoException || thrown is IllegalArgumentException)
        material.wipe()
    }

    @Test
    fun recoveryKeyUsesCrockfordGroups() {
        val key = RecoveryKey.generate()
        val groups = RecoveryKey.groups(key)
        assertTrue(groups.size == 8)
        assertTrue(groups.all { it.length == 4 })
        assertFalse(key.contains('I'))
        assertFalse(key.contains('L'))
        assertFalse(key.contains('O'))
        assertFalse(key.contains('U'))
        assertTrue(RecoveryKey.normalize(key.lowercase()).length == 32)
    }

    @Test
    fun manifestRoundTripPreservesWrappedKeys() {
        val material = BackupCrypto.createEncryptedMaterial("correct horse battery", listOf(DeviceId("tablet-a")))
        val decoded = ManifestCodec.decode(ManifestCodec.encode(material.manifest))
        BackupCrypto.verifyManifest(decoded, material.dataKey)
        assertTrue(decoded.encryptionEnabled)
        material.wipe()
    }
}

package com.morogoyo.ideavault.core.backup

import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.storage.LiveDatabaseFiles

object BackupFormat {
    const val VERSION: Int = 1
    const val ROOT: String = "idea-vault"
    const val MANIFEST: String = "manifest.json"
}

data class Argon2idParams(
    val memoryKib: Int,
    val iterations: Int,
    val parallelism: Int,
    val saltBase64: String,
) {
    init {
        require(memoryKib >= 64 * 1024) { "Argon2id memory floor is 64 MiB" }
        require(iterations >= 3) { "Argon2id iterations floor is 3" }
        require(parallelism in 1..4) { "Argon2id parallelism must be 1..4" }
        require(saltBase64.isNotBlank()) { "salt must not be blank" }
    }
}

data class BackupManifest(
    val formatVersion: Int = BackupFormat.VERSION,
    val encryptionEnabled: Boolean,
    val argon2id: Argon2idParams?,
    val recoveryArgon2id: Argon2idParams? = null,
    val passphraseWrappedDataKeyBase64: String? = null,
    val recoveryWrappedDataKeyBase64: String?,
    val devices: List<DeviceId>,
    val authenticationTagBase64: String?,
) {
    init {
        require(formatVersion >= 1) { "formatVersion must be >= 1" }
        if (encryptionEnabled) {
            require(argon2id != null) { "encrypted manifests require Argon2id parameters" }
            require(recoveryArgon2id != null) { "encrypted manifests require recovery Argon2id parameters" }
            require(!passphraseWrappedDataKeyBase64.isNullOrBlank()) {
                "encrypted manifests require a passphrase-wrapped data key"
            }
            require(!recoveryWrappedDataKeyBase64.isNullOrBlank()) {
                "encrypted manifests require a recovery-wrapped data key"
            }
        }
    }
}

object BackupLayout {
    fun manifestPath(): String = "${BackupFormat.ROOT}/${BackupFormat.MANIFEST}"

    fun snapshotPath(deviceId: DeviceId, timestampEpochMs: Long): String =
        "${BackupFormat.ROOT}/snapshots/${deviceId.value}-$timestampEpochMs.snapshot"

    fun changePath(deviceId: DeviceId, sequence: Long): String {
        require(sequence >= 1) { "sequence must be >= 1" }
        return "${BackupFormat.ROOT}/changes/${deviceId.value}/$sequence.change"
    }

    fun blobPath(sha256: String): String = "${BackupFormat.ROOT}/blobs/$sha256"

    fun isLiveDatabasePath(path: String): Boolean = LiveDatabaseFiles.isForbiddenSyncObject(path)
}

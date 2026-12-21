package com.morogoyo.ideavault.core.sync

class EncryptionSetupRequiredException(
    message: String = "Backup encryption setup is required before sync can run",
) : IllegalStateException(message)

/**
 * Backup may run only after the user has either completed encryption setup
 * (passphrase + acknowledged recovery key) or explicitly opted out.
 */
object BackupSetupPolicy {
    fun requireReady(
        encryptionEnabled: Boolean,
        sessionPresent: Boolean,
        recoveryAcknowledged: Boolean,
        encryptionOptOutConfirmed: Boolean,
    ) {
        if (encryptionEnabled) {
            if (!sessionPresent || !recoveryAcknowledged) {
                throw EncryptionSetupRequiredException()
            }
        } else if (!encryptionOptOutConfirmed) {
            throw EncryptionSetupRequiredException(
                "Turn off backup encryption only after confirming the storage provider can read the backup",
            )
        }
    }
}

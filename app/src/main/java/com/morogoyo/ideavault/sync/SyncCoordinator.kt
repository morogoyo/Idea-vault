package com.morogoyo.ideavault.sync

import android.content.Context
import com.morogoyo.ideavault.core.backup.BackupCrypto
import com.morogoyo.ideavault.core.backup.BackupKeyMaterial
import com.morogoyo.ideavault.core.backup.ManifestCodec
import com.morogoyo.ideavault.core.storage.StoredSyncTarget
import com.morogoyo.ideavault.core.storage.VaultSettingsKeys
import com.morogoyo.ideavault.core.sync.BackupSession
import com.morogoyo.ideavault.core.sync.BackupSetupPolicy
import com.morogoyo.ideavault.core.sync.CoreSyncAdapter
import com.morogoyo.ideavault.core.sync.FanOutResult
import com.morogoyo.ideavault.core.sync.RestoreEngine
import com.morogoyo.ideavault.core.sync.RestoreSecret
import com.morogoyo.ideavault.core.sync.SyncEngine
import com.morogoyo.ideavault.core.sync.VaultReplica
import com.morogoyo.ideavault.data.AndroidSnapshotExporter
import com.morogoyo.ideavault.data.FileSnapshotStore
import com.morogoyo.ideavault.data.KeystoreCredentialStore
import com.morogoyo.ideavault.data.VaultDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class SyncCoordinator(
    private val context: Context,
    private val database: VaultDatabase,
    private val credentials: KeystoreCredentialStore = KeystoreCredentialStore(context),
) {
    private val replica = VaultReplica(
        engine = database.engine,
        ideas = database.store,
        projects = database.projects,
        prompts = database.prompts,
        settings = database.settings,
        blobs = database.blobs,
        syncStore = database.syncStore,
        deviceId = database.deviceId,
    )
    private val exporter = AndroidSnapshotExporter(
        database.engine,
        File(context.noBackupFilesDir, "vault/sync-snapshots"),
    ).also { it.sweep() }
    private val engine = SyncEngine(replica, com.morogoyo.ideavault.core.SystemClock, exporter)

    fun recordIdea(idea: com.morogoyo.ideavault.core.Idea) {
        engine.recordIdeaChange(idea)
    }

    fun encryptionEnabled(): Boolean =
        database.settings.get(VaultSettingsKeys.BACKUP_ENCRYPTION_ENABLED) != "false"

    fun encryptionAlreadySetUp(): Boolean = credentials.get(BACKUP_SESSION_KEY) != null

    fun setEncryptionEnabled(enabled: Boolean) {
        database.settings.put(VaultSettingsKeys.BACKUP_ENCRYPTION_ENABLED, if (enabled) "true" else "false")
        if (!enabled) {
            database.settings.put(VaultSettingsKeys.BACKUP_SETUP_COMPLETE, "opt-out")
        }
    }

    fun encryptionReady(): Boolean = runCatching {
        BackupSetupPolicy.requireReady(
            encryptionEnabled = encryptionEnabled(),
            sessionPresent = credentials.get(BACKUP_SESSION_KEY) != null,
            recoveryAcknowledged = database.settings.get(VaultSettingsKeys.BACKUP_RECOVERY_CONFIRMED) == "true",
            encryptionOptOutConfirmed = database.settings.get(VaultSettingsKeys.BACKUP_SETUP_COMPLETE) == "opt-out",
        )
        true
    }.getOrDefault(false)

    suspend fun backupNow(): FanOutResult = backupMutex.withLock {
        BackupSetupPolicy.requireReady(
            encryptionEnabled = encryptionEnabled(),
            sessionPresent = credentials.get(BACKUP_SESSION_KEY) != null,
            recoveryAcknowledged = database.settings.get(VaultSettingsKeys.BACKUP_RECOVERY_CONFIRMED) == "true",
            encryptionOptOutConfirmed = database.settings.get(VaultSettingsKeys.BACKUP_SETUP_COMPLETE) == "opt-out",
        )
        engine.syncAll(adapters(), sessionForBackup())
    }

    suspend fun peekManifestEncrypted(target: StoredSyncTarget, secret: String): Boolean {
        val adapter = adapterFor(target, secret)
        adapter.connect()
        val bytes = adapter.getObject(com.morogoyo.ideavault.core.backup.BackupLayout.manifestPath())
            ?: throw IllegalStateException("backup manifest is missing")
        return ManifestCodec.decode(bytes).encryptionEnabled
    }

    suspend fun restore(target: StoredSyncTarget, secret: String, restoreSecret: RestoreSecret) = backupMutex.withLock {
        val adapter = adapterFor(target, secret)
        val restore = RestoreEngine(
            destination = replica,
            destinationSnapshots = FileSnapshotStore(
                database.engine,
                File(context.noBackupFilesDir, "vault/idea-vault.db"),
                File(context.noBackupFilesDir, "vault/snapshots"),
            ),
            openSnapshotEngine = { database.engine },
            snapshotImporter = { bytes -> exporter.importBytes(bytes) },
        )
        val marker = File(context.noBackupFilesDir, "vault/restore-in-progress")
        marker.writeText("1")
        try {
            restore.restore(adapter, restoreSecret)
            marker.delete()
            val session = restore.lastUnlockedSession
            if (session != null && session.dataKey != null) {
                persistSession(session)
                database.settings.put(VaultSettingsKeys.BACKUP_ENCRYPTION_ENABLED, "true")
                database.settings.put(VaultSettingsKeys.BACKUP_RECOVERY_CONFIRMED, "true")
                database.settings.put(VaultSettingsKeys.BACKUP_SETUP_COMPLETE, "true")
            }
            saveTarget(target, secret, enqueue = false)
        } catch (error: Exception) {
            marker.delete()
            throw error
        }
    }

    fun setupEncryption(passphrase: String): BackupKeyMaterial {
        require(passphrase.isNotBlank()) { "backup passphrase must not be blank" }
        if (credentials.get(BACKUP_SESSION_KEY) != null) {
            throw IllegalStateException("backup encryption is already set up")
        }
        val material = BackupCrypto.createEncryptedMaterial(passphrase, listOf(database.deviceId))
        credentials.put(BACKUP_SESSION_KEY, encodeSession(material))
        database.settings.put(VaultSettingsKeys.BACKUP_ENCRYPTION_ENABLED, "true")
        database.settings.put(VaultSettingsKeys.BACKUP_RECOVERY_CONFIRMED, "false")
        return material
    }

    fun acknowledgeRecoveryKey() {
        database.settings.put(VaultSettingsKeys.BACKUP_RECOVERY_CONFIRMED, "true")
        database.settings.put(VaultSettingsKeys.BACKUP_SETUP_COMPLETE, "true")
    }

    fun targets(): List<StoredSyncTarget> = database.syncStore.listTargets()

    fun saveTarget(target: StoredSyncTarget, secret: String, enqueue: Boolean = true) {
        database.syncStore.upsertTarget(target)
        credentials.put(target.id, secret)
        if (enqueue && encryptionReady()) {
            SyncWorker.enqueue(context)
        }
    }

    fun removeTarget(id: String) {
        database.syncStore.deleteTarget(id)
        credentials.delete(id)
    }

    fun vaultIsEmpty(): Boolean = database.store.listIncludingDeleted().isEmpty()

    private fun adapters(): List<CoreSyncAdapter> =
        database.syncStore.enabledTargets().map { target ->
            adapterFor(target, credentials.get(target.id).orEmpty())
        }

    private fun adapterFor(target: StoredSyncTarget, secret: String): CoreSyncAdapter {
        return when (target.kind) {
            "WEBDAV" -> WebDavSyncAdapter(
                targetId = target.id,
                config = WebDavConfig(
                    endpoint = target.endpoint,
                    username = secret.substringBefore('\n'),
                    password = secret.substringAfter('\n', missingDelimiterValue = ""),
                    certFingerprintSha256 = target.certFingerprint,
                ),
            )
            else -> {
                val access = secret.substringBefore('\n')
                val secretKey = secret.substringAfter('\n', missingDelimiterValue = "")
                S3SyncAdapter(
                    targetId = target.id,
                    config = S3Config(
                        endpoint = target.endpoint,
                        region = target.region,
                        bucket = target.bucket,
                        prefix = target.prefix,
                        accessKey = access,
                        secretKey = secretKey,
                        pathStyle = target.pathStyle,
                    ),
                )
            }
        }
    }

    private fun sessionForBackup(): BackupSession {
        val stored = credentials.get(BACKUP_SESSION_KEY)
        return if (encryptionEnabled()) {
            val parts = stored!!.split('\n')
            val manifest = ManifestCodec.decode(android.util.Base64.decode(parts[0], android.util.Base64.DEFAULT))
            val dataKey = android.util.Base64.decode(parts[1], android.util.Base64.DEFAULT)
            BackupSession(manifest, dataKey, true)
        } else {
            BackupSession(BackupCrypto.createUnencryptedManifest(listOf(database.deviceId)), null, false)
        }
    }

    private fun persistSession(session: BackupSession) {
        val manifest = android.util.Base64.encodeToString(ManifestCodec.encode(session.manifest), android.util.Base64.NO_WRAP)
        val key = android.util.Base64.encodeToString(session.dataKey, android.util.Base64.NO_WRAP)
        credentials.put(BACKUP_SESSION_KEY, "$manifest\n$key")
    }

    private fun encodeSession(material: BackupKeyMaterial): String {
        val manifest = android.util.Base64.encodeToString(ManifestCodec.encode(material.manifest), android.util.Base64.NO_WRAP)
        val key = android.util.Base64.encodeToString(material.dataKey, android.util.Base64.NO_WRAP)
        return "$manifest\n$key"
    }

    companion object {
        const val BACKUP_SESSION_KEY = "backup-session"
        private val backupMutex = Mutex()
    }
}

package com.morogoyo.ideavault.sync

import android.content.Context
import com.morogoyo.ideavault.core.backup.BackupCrypto
import com.morogoyo.ideavault.core.backup.BackupKeyMaterial
import com.morogoyo.ideavault.core.backup.ManifestCodec
import com.morogoyo.ideavault.core.storage.StoredSyncTarget
import com.morogoyo.ideavault.core.storage.VaultSettingsKeys
import com.morogoyo.ideavault.core.sync.BackupSession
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
    private val exporter = AndroidSnapshotExporter(database.engine, File(context.cacheDir, "sync-snapshots"))
    private val engine = SyncEngine(replica, com.morogoyo.ideavault.core.SystemClock, exporter)

    fun recordIdea(idea: com.morogoyo.ideavault.core.Idea) {
        engine.recordIdeaChange(idea)
    }

    fun encryptionEnabled(): Boolean =
        database.settings.get(VaultSettingsKeys.BACKUP_ENCRYPTION_ENABLED) != "false"

    fun setEncryptionEnabled(enabled: Boolean) {
        database.settings.put(VaultSettingsKeys.BACKUP_ENCRYPTION_ENABLED, if (enabled) "true" else "false")
    }

    suspend fun backupNow(): FanOutResult {
        val adapters = adapters()
        val session = sessionForBackup()
        return engine.syncAll(adapters, session)
    }

    suspend fun restore(target: StoredSyncTarget, secret: RestoreSecret) {
        val adapter = adapterFor(target)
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
        adapter.connect()
        restore.restore(adapter, secret)
    }

    fun setupEncryption(passphrase: String): BackupKeyMaterial {
        val material = BackupCrypto.createEncryptedMaterial(passphrase, listOf(database.deviceId))
        credentials.put(BACKUP_SESSION_KEY, encodeSession(material))
        database.settings.put(VaultSettingsKeys.BACKUP_ENCRYPTION_ENABLED, "true")
        return material
    }

    fun targets(): List<StoredSyncTarget> = database.syncStore.listTargets()

    fun saveTarget(target: StoredSyncTarget, secret: String) {
        database.syncStore.upsertTarget(target)
        credentials.put(target.id, secret)
        SyncWorker.enqueue(context)
    }

    fun removeTarget(id: String) {
        database.syncStore.deleteTarget(id)
        credentials.delete(id)
    }

    private fun adapters(): List<CoreSyncAdapter> =
        database.syncStore.enabledTargets().map { adapterFor(it) }

    private fun adapterFor(target: StoredSyncTarget): CoreSyncAdapter {
        val secret = credentials.get(target.id).orEmpty()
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
        return if (encryptionEnabled() && stored != null) {
            val parts = stored.split('\n')
            val manifest = ManifestCodec.decode(android.util.Base64.decode(parts[0], android.util.Base64.DEFAULT))
            val dataKey = android.util.Base64.decode(parts[1], android.util.Base64.DEFAULT)
            BackupSession(manifest, dataKey, true)
        } else if (!encryptionEnabled()) {
            BackupSession(BackupCrypto.createUnencryptedManifest(listOf(database.deviceId)), null, false)
        } else {
            val material = setupEncryption("temporary-setup-passphrase")
            BackupSession(material.manifest, material.dataKey, true)
        }
    }

    private fun encodeSession(material: BackupKeyMaterial): String {
        val manifest = android.util.Base64.encodeToString(ManifestCodec.encode(material.manifest), android.util.Base64.NO_WRAP)
        val key = android.util.Base64.encodeToString(material.dataKey, android.util.Base64.NO_WRAP)
        return "$manifest\n$key"
    }

    companion object {
        const val BACKUP_SESSION_KEY = "backup-session"
    }
}

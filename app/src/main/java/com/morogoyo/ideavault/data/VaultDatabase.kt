package com.morogoyo.ideavault.data

import android.content.Context
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.crypto.AesGcm
import com.morogoyo.ideavault.core.crypto.WrappedKey
import com.morogoyo.ideavault.core.storage.SchemaMigrator
import com.morogoyo.ideavault.core.storage.SchemaVersion
import com.morogoyo.ideavault.core.storage.SqlProjectStore
import com.morogoyo.ideavault.core.storage.SqlPromptStore
import com.morogoyo.ideavault.core.storage.SqlSettingsStore
import com.morogoyo.ideavault.core.storage.SqlSuggestionDismissalStore
import com.morogoyo.ideavault.core.storage.SqlSyncStore
import com.morogoyo.ideavault.core.storage.SqlVaultStore
import java.io.File
import java.util.UUID

class VaultDatabase private constructor(
    val store: SqlVaultStore,
    val projects: SqlProjectStore,
    val prompts: SqlPromptStore,
    val dismissals: SqlSuggestionDismissalStore,
    val settings: SqlSettingsStore,
    val blobs: EncryptedFileBlobStore,
    val syncStore: SqlSyncStore,
    val deviceId: DeviceId,
    val engine: SqlCipherEngine,
) {
    companion object {
        @Volatile
        private var cachedKey: ByteArray? = null

        fun open(context: Context): VaultDatabase {
            SqlCipherEngine.loadLibs()
            val vaultDir = File(context.noBackupFilesDir, "vault").apply { mkdirs() }
            val dbFile = File(vaultDir, "idea-vault.db")
            val keyFile = File(vaultDir, "db-key.wrapped")
            val blobDir = File(vaultDir, "blobs")
            val snapshotDir = File(vaultDir, "snapshots")
            val dbWrapper = AndroidKeystoreKeyWrapper(AndroidKeystoreKeyWrapper.DB_WRAP_ALIAS)
            val blobWrapper = AndroidKeystoreKeyWrapper(AndroidKeystoreKeyWrapper.BLOB_WRAP_ALIAS)
            val dbKey = cachedKey ?: unwrapOrCreateDbKey(dbFile, keyFile, dbWrapper).also { cachedKey = it }
            recoverInterruptedRestore(vaultDir, dbFile)
            val engine = SqlCipherEngine(dbFile, dbKey)
            SchemaMigrator(
                engine = engine,
                snapshots = FileSnapshotStore(engine, dbFile, snapshotDir),
            ).migrateTo(SchemaVersion.CURRENT)
            val store = SqlVaultStore(engine)
            val blobs = EncryptedFileBlobStore(blobDir, blobWrapper)
            return VaultDatabase(
                store = store,
                projects = SqlProjectStore(engine),
                prompts = SqlPromptStore(engine),
                dismissals = SqlSuggestionDismissalStore(engine),
                settings = SqlSettingsStore(engine),
                blobs = blobs,
                syncStore = SqlSyncStore(engine),
                deviceId = DeviceId(stableDeviceId(context)),
                engine = engine,
            )
        }

        private fun recoverInterruptedRestore(vaultDir: File, dbFile: File) {
            val marker = File(vaultDir, "restore-in-progress")
            val snapshot = File(vaultDir, "snapshots/pre-migration.snapshot")
            if (marker.exists() && snapshot.exists()) {
                snapshot.copyTo(dbFile, overwrite = true)
                File(dbFile.absolutePath + "-wal").delete()
                File(dbFile.absolutePath + "-shm").delete()
            }
            marker.delete()
        }

        private fun unwrapOrCreateDbKey(
            dbFile: File,
            keyFile: File,
            wrapper: AndroidKeystoreKeyWrapper,
        ): ByteArray {
            if (keyFile.exists()) {
                return wrapper.unwrap(WrappedKey.fromStorageBytes(keyFile.readBytes()))
            }
            check(!dbFile.exists()) {
                "Encrypted database exists but the wrapped key file is missing"
            }
            val raw = AesGcm.randomKey()
            keyFile.writeBytes(wrapper.wrap(raw).toStorageBytes())
            return raw
        }

        private fun stableDeviceId(context: Context): String {
            val file = File(context.noBackupFilesDir, "vault/device-id")
            if (file.exists()) return file.readText().trim().ifBlank { UUID.randomUUID().toString() }
            val id = UUID.randomUUID().toString()
            file.parentFile?.mkdirs()
            file.writeText(id)
            return id
        }
    }
}

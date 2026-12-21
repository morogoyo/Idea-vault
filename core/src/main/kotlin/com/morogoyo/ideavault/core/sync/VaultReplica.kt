package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.backup.BackupLayout
import com.morogoyo.ideavault.core.storage.BlobStore
import com.morogoyo.ideavault.core.storage.IdeaRepository
import com.morogoyo.ideavault.core.storage.ProjectRepository
import com.morogoyo.ideavault.core.storage.PromptRepository
import com.morogoyo.ideavault.core.storage.SettingsRepository
import com.morogoyo.ideavault.core.storage.SqlEngine
import com.morogoyo.ideavault.core.storage.SqlProjectStore
import com.morogoyo.ideavault.core.storage.SqlPromptStore
import com.morogoyo.ideavault.core.storage.SqlSettingsStore
import com.morogoyo.ideavault.core.storage.SqlSyncStore
import com.morogoyo.ideavault.core.storage.SqlVaultStore

/**
 * In-process replica used by backup, restore and two-copy conflict drills.
 */
class VaultReplica(
    val engine: SqlEngine,
    val ideas: IdeaRepository,
    val projects: ProjectRepository,
    val prompts: PromptRepository,
    val settings: SettingsRepository,
    val blobs: BlobStore,
    val syncStore: SqlSyncStore,
    val deviceId: DeviceId,
) {
    companion object {
        fun sqlite(
            engine: SqlEngine,
            blobs: BlobStore,
            deviceId: DeviceId,
        ): VaultReplica = VaultReplica(
            engine = engine,
            ideas = SqlVaultStore(engine),
            projects = SqlProjectStore(engine),
            prompts = SqlPromptStore(engine),
            settings = SqlSettingsStore(engine),
            blobs = blobs,
            syncStore = SqlSyncStore(engine),
            deviceId = deviceId,
        )
    }
}

object ChangePaths {
    fun parseSequence(path: String): Long? {
        val name = path.substringAfterLast('/')
        val stem = name.substringBefore(".change")
        return stem.toLongOrNull()
    }

    fun parseDevice(path: String): String? {
        val marker = "/changes/"
        val index = path.indexOf(marker)
        if (index < 0) return null
        return path.substring(index + marker.length).substringBefore('/')
    }

    fun isChange(path: String): Boolean = path.contains("/changes/") && path.contains(".change")

    fun isSnapshot(path: String): Boolean = path.contains("/snapshots/") && path.endsWith(".snapshot")

    fun isBlob(path: String): Boolean = path.contains("/blobs/")

    fun isManifest(path: String): Boolean = path == BackupLayout.manifestPath() || path.endsWith("/manifest.json")
}

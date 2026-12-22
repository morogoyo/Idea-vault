package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.storage.LiveDatabaseFiles

/**
 * Core-facing sync adapter contract. `:sync-contracts` publishes the same
 * operations so adapters can depend on a dedicated module without Android APIs.
 */
interface CoreSyncAdapter {
    val targetId: String

    suspend fun connect()

    suspend fun listChanges(sinceSequence: Long?): List<RemoteObjectRef>

    suspend fun listObjects(prefix: String): List<RemoteObjectRef>

    suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult

    suspend fun getObject(path: String): ByteArray?

    suspend fun headObject(path: String): RemoteObjectRef?

    suspend fun deleteObject(path: String)

    suspend fun healthCheck(): HealthStatus

    suspend fun disconnect()
}

data class RemoteObjectRef(
    val path: String,
    val contentHash: String,
    val sequence: Long?,
)

enum class PutObjectResult {
    WRITTEN,
    ALREADY_PRESENT_SAME_HASH,
    COLLISION_RENAMED,
}

enum class HealthStatus {
    HEALTHY,
    UNREACHABLE,
    AUTH_REQUIRED,
    FULL,
}

object SyncObjectGuard {
    fun requireAllowed(path: String) {
        require(!LiveDatabaseFiles.isForbiddenSyncObject(path)) {
            "live database files are never sync objects"
        }
        val name = path.substringAfterLast('/')
        require(!name.endsWith(".db", ignoreCase = true)) { "live database files are never sync objects" }
        require(!name.endsWith("-wal", ignoreCase = true)) { "live database files are never sync objects" }
        require(!name.endsWith("-shm", ignoreCase = true)) { "live database files are never sync objects" }
    }
}

object SnapshotRetention {
    const val KEEP_LAST: Int = 5
    const val CADENCE_CHANGES: Int = 20

    fun victims(snapshotPaths: List<String>, keepLast: Int = KEEP_LAST): List<String> {
        if (snapshotPaths.size <= keepLast) return emptyList()
        val ordered = snapshotPaths.sortedWith(compareBy({ ChangePaths.snapshotTimestamp(it) }, { it }))
        val latest = ChangePaths.latestSnapshot(snapshotPaths) ?: return emptyList()
        return ordered.dropLast(keepLast).filter { it != latest }
    }
}

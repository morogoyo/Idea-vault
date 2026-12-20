package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.storage.LiveDatabaseFiles
import com.morogoyo.ideavault.core.sync.HealthStatus
import com.morogoyo.ideavault.core.sync.PutObjectResult
import com.morogoyo.ideavault.core.sync.RemoteObjectRef

class InMemorySyncAdapter(
    override val targetId: String = "memory",
) : SyncAdapter {
    private val objects = linkedMapOf<String, ByteArray>()
    private val hashes = linkedMapOf<String, String>()
    private var connected = false

    override suspend fun connect() {
        connected = true
    }

    override suspend fun listChanges(sinceSequence: Long?): List<RemoteObjectRef> {
        check(connected) { "adapter is not connected" }
        return objects.keys.map { path ->
            RemoteObjectRef(path = path, contentHash = hashes.getValue(path), sequence = null)
        }.filter { ref ->
            sinceSequence == null || (ref.sequence ?: 0L) > sinceSequence
        }
    }

    override suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult {
        check(connected) { "adapter is not connected" }
        require(!LiveDatabaseFiles.isForbiddenSyncObject(path)) {
            "live database files are never sync objects"
        }
        val existingHash = hashes[path]
        return when {
            existingHash == null -> {
                objects[path] = bytes
                hashes[path] = contentHash
                PutObjectResult.WRITTEN
            }
            existingHash == contentHash -> PutObjectResult.ALREADY_PRESENT_SAME_HASH
            else -> {
                val renamed = "$path.$contentHash"
                objects[renamed] = bytes
                hashes[renamed] = contentHash
                PutObjectResult.COLLISION_RENAMED
            }
        }
    }

    override suspend fun getObject(path: String): ByteArray? = objects[path]

    override suspend fun deleteObject(path: String) {
        objects.remove(path)
        hashes.remove(path)
    }

    override suspend fun healthCheck(): HealthStatus =
        if (connected) HealthStatus.HEALTHY else HealthStatus.UNREACHABLE

    override suspend fun disconnect() {
        connected = false
    }
}

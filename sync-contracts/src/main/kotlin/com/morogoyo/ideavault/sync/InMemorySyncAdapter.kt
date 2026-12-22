package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.sync.HealthStatus
import com.morogoyo.ideavault.core.sync.PutObjectResult
import com.morogoyo.ideavault.core.sync.RemoteObjectRef
import com.morogoyo.ideavault.core.sync.SyncObjectGuard

class InMemorySyncAdapter(
    override val targetId: String = "memory",
    private val failPuts: Boolean = false,
) : SyncAdapter {
    private val objects = linkedMapOf<String, ByteArray>()
    private val hashes = linkedMapOf<String, String>()
    private var connected = false
    val putOrder: MutableList<String> = mutableListOf()

    override suspend fun connect() {
        connected = true
    }

    override suspend fun listChanges(sinceSequence: Long?): List<RemoteObjectRef> {
        check(connected) { "adapter is not connected" }
        return objects.keys.map { path ->
            RemoteObjectRef(
                path = path,
                contentHash = hashes.getValue(path),
                sequence = path.substringAfterLast('/').substringBefore(".change").toLongOrNull(),
            )
        }.filter { ref ->
            sinceSequence == null || (ref.sequence ?: 0L) > sinceSequence
        }
    }

    override suspend fun listObjects(prefix: String): List<RemoteObjectRef> {
        check(connected) { "adapter is not connected" }
        return objects.keys.filter { it.startsWith(prefix) || prefix.isEmpty() }.map { path ->
            RemoteObjectRef(
                path = path,
                contentHash = hashes.getValue(path),
                sequence = path.substringAfterLast('/').substringBefore(".change").toLongOrNull(),
            )
        }
    }

    override suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult {
        check(connected) { "adapter is not connected" }
        SyncObjectGuard.requireAllowed(path)
        if (failPuts) error("simulated target failure")
        putOrder += path
        val existingHash = hashes[path]
        return when {
            existingHash == null -> {
                objects[path] = bytes.copyOf()
                hashes[path] = contentHash
                PutObjectResult.WRITTEN
            }
            existingHash == contentHash -> PutObjectResult.ALREADY_PRESENT_SAME_HASH
            else -> {
                val renamed = "$path.$contentHash"
                objects[renamed] = bytes.copyOf()
                hashes[renamed] = contentHash
                PutObjectResult.COLLISION_RENAMED
            }
        }
    }

    override suspend fun getObject(path: String): ByteArray? = objects[path]?.copyOf()

    override suspend fun headObject(path: String): RemoteObjectRef? {
        val hash = hashes[path] ?: return null
        return RemoteObjectRef(path, hash, path.substringAfterLast('/').substringBefore(".change").toLongOrNull())
    }

    override suspend fun deleteObject(path: String) {
        objects.remove(path)
        hashes.remove(path)
    }

    override suspend fun healthCheck(): HealthStatus =
        if (connected) HealthStatus.HEALTHY else HealthStatus.UNREACHABLE

    override suspend fun disconnect() {
        connected = false
    }

    fun stored(path: String): ByteArray? = objects[path]?.copyOf()

    fun paths(): Set<String> = objects.keys.toSet()
}

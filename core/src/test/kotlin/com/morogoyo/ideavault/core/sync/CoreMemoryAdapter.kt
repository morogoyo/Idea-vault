package com.morogoyo.ideavault.core.sync

class CoreMemoryAdapter(
    override val targetId: String,
    private val failPuts: Boolean = false,
) : CoreSyncAdapter {
    private val objects = linkedMapOf<String, ByteArray>()
    private val hashes = linkedMapOf<String, String>()
    private var connected = false
    val putOrder: MutableList<String> = mutableListOf()

    override suspend fun connect() {
        connected = true
    }

    override suspend fun listChanges(sinceSequence: Long?): List<RemoteObjectRef> =
        listObjects("").filter { sinceSequence == null || (it.sequence ?: 0L) > sinceSequence }

    override suspend fun listObjects(prefix: String): List<RemoteObjectRef> {
        check(connected)
        return objects.keys.filter { prefix.isEmpty() || it.startsWith(prefix) }.map { path ->
            RemoteObjectRef(path, hashes.getValue(path), ChangePaths.parseSequence(path))
        }
    }

    override suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult {
        check(connected)
        SyncObjectGuard.requireAllowed(path)
        if (failPuts) error("simulated target failure")
        putOrder += path
        val existing = hashes[path]
        return when {
            existing == null -> {
                objects[path] = bytes.copyOf()
                hashes[path] = contentHash
                PutObjectResult.WRITTEN
            }
            existing == contentHash -> PutObjectResult.ALREADY_PRESENT_SAME_HASH
            else -> {
                val renamed = "$path.$contentHash"
                objects[renamed] = bytes.copyOf()
                hashes[renamed] = contentHash
                PutObjectResult.COLLISION_RENAMED
            }
        }
    }

    override suspend fun getObject(path: String): ByteArray? = objects[path]?.copyOf()

    override suspend fun headObject(path: String): RemoteObjectRef? =
        hashes[path]?.let { RemoteObjectRef(path, it, ChangePaths.parseSequence(path)) }

    override suspend fun deleteObject(path: String) {
        objects.remove(path)
        hashes.remove(path)
    }

    override suspend fun healthCheck(): HealthStatus =
        if (connected) HealthStatus.HEALTHY else HealthStatus.UNREACHABLE

    override suspend fun disconnect() {
        connected = false
    }

    fun paths(): Set<String> = objects.keys.toSet()

    fun stored(path: String): ByteArray? = objects[path]
}

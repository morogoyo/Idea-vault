package com.morogoyo.ideavault.core.sync

/**
 * Core-facing sync adapter contract. `:sync-contracts` publishes the same
 * operations so adapters can depend on a dedicated module without Android APIs.
 */
interface CoreSyncAdapter {
    val targetId: String

    suspend fun connect()

    suspend fun listChanges(sinceSequence: Long?): List<RemoteObjectRef>

    suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult

    suspend fun getObject(path: String): ByteArray?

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

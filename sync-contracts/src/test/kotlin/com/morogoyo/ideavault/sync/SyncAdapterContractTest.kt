package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.sync.HealthStatus
import com.morogoyo.ideavault.core.sync.PutObjectResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncAdapterContractTest {
    @Test
    fun putGetAndIdempotentRetry() = runBlocking {
        val adapter = InMemorySyncAdapter()
        adapter.connect()
        val path = "idea-vault/changes/tablet-a/1.change"
        val bytes = "payload".toByteArray()
        assertEquals(PutObjectResult.WRITTEN, adapter.putObject(path, bytes, "hash-1"))
        assertEquals(PutObjectResult.ALREADY_PRESENT_SAME_HASH, adapter.putObject(path, bytes, "hash-1"))
        assertArrayEquals(bytes, adapter.getObject(path))
        assertEquals(HealthStatus.HEALTHY, adapter.healthCheck())
    }

    @Test
    fun collisionWithDifferentHashIsRenamedNeverOverwritten() = runBlocking {
        val adapter = InMemorySyncAdapter()
        adapter.connect()
        val path = "idea-vault/blobs/abc"
        adapter.putObject(path, "one".toByteArray(), "hash-1")
        val result = adapter.putObject(path, "two".toByteArray(), "hash-2")
        assertEquals(PutObjectResult.COLLISION_RENAMED, result)
        assertArrayEquals("one".toByteArray(), adapter.getObject(path))
        assertArrayEquals("two".toByteArray(), adapter.getObject("$path.hash-2"))
    }

    @Test
    fun liveDatabaseIsRejected() = runBlocking {
        val adapter = InMemorySyncAdapter()
        adapter.connect()
        val thrown = runCatching {
            adapter.putObject("idea-vault.db", byteArrayOf(1), "hash")
        }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }
}

package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.sync.HealthStatus
import com.morogoyo.ideavault.core.sync.PutObjectResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncAdapterContractTest {
    @Test
    fun putGetAndIdempotentRetry() = runBlocking {
        contractPutGet(InMemorySyncAdapter())
    }

    @Test
    fun collisionWithDifferentHashIsRenamedNeverOverwritten() = runBlocking {
        contractCollision(InMemorySyncAdapter())
    }

    @Test
    fun liveDatabaseIsRejected() = runBlocking {
        contractRejectsLiveDb(InMemorySyncAdapter())
    }

    @Test
    fun headListAndDeleteSemantics() = runBlocking {
        val adapter = InMemorySyncAdapter()
        adapter.connect()
        val path = "idea-vault/changes/tablet-a/1.change"
        adapter.putObject(path, "payload".toByteArray(), "hash-1")
        assertEquals(path, adapter.headObject(path)!!.path)
        assertTrue(adapter.listObjects("idea-vault/").any { it.path == path })
        adapter.deleteObject(path)
        assertNull(adapter.getObject(path))
        adapter.disconnect()
        assertEquals(HealthStatus.UNREACHABLE, adapter.healthCheck())
    }

    @Test
    fun walAndShmPathsAreRejected() = runBlocking {
        val adapter = InMemorySyncAdapter()
        adapter.connect()
        listOf("idea-vault.db-wal", "idea-vault.db-shm", "vault/live.db", "foo-wal", "foo-shm").forEach { path ->
            val thrown = runCatching { adapter.putObject(path, byteArrayOf(1), "hash") }.exceptionOrNull()
            assertTrue("$path should be rejected", thrown is IllegalArgumentException)
        }
    }
}

internal suspend fun contractPutGet(adapter: SyncAdapter) {
    adapter.connect()
    val path = "idea-vault/changes/tablet-a/1.change"
    val bytes = "payload".toByteArray()
    assertEquals(PutObjectResult.WRITTEN, adapter.putObject(path, bytes, sha(bytes)))
    assertEquals(PutObjectResult.ALREADY_PRESENT_SAME_HASH, adapter.putObject(path, bytes, sha(bytes)))
    assertArrayEquals(bytes, adapter.getObject(path))
    assertEquals(HealthStatus.HEALTHY, adapter.healthCheck())
}

internal suspend fun contractCollision(adapter: SyncAdapter) {
    adapter.connect()
    val path = "idea-vault/blobs/abc"
    adapter.putObject(path, "one".toByteArray(), sha("one".toByteArray()))
    val result = adapter.putObject(path, "two".toByteArray(), sha("two".toByteArray()))
    assertTrue(result == PutObjectResult.COLLISION_RENAMED || result == PutObjectResult.ALREADY_PRESENT_SAME_HASH)
    assertArrayEquals("one".toByteArray(), adapter.getObject(path))
}

internal suspend fun contractRejectsLiveDb(adapter: SyncAdapter) {
    adapter.connect()
    val thrown = runCatching {
        adapter.putObject("idea-vault.db", byteArrayOf(1), "hash")
    }.exceptionOrNull()
    assertTrue(thrown is IllegalArgumentException)
}

internal fun sha(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString(separator = "") { byte -> "%02x".format(byte) }

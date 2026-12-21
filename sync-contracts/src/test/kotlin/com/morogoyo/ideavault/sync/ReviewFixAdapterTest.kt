package com.morogoyo.ideavault.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFixAdapterTest {
    @Test
    fun m5WebDavWalkHandlesBasePath() = runBlocking {
        LoopbackWebDavServer("/remote.php/dav/files/user").use { server ->
            val adapter = WebDavSyncAdapter(
                targetId = "dav-base",
                config = WebDavConfig(
                    endpoint = server.endpoint,
                    username = "user",
                    password = "pass",
                    allowLoopbackHttpForTests = true,
                ),
            )
            adapter.connect()
            val path = "idea-vault/changes/tablet-a/1.change"
            adapter.putObject(path, "payload".toByteArray(), sha("payload".toByteArray()))
            val listed = adapter.listObjects("idea-vault/")
            assertTrue(listed.any { it.path == path })
            assertArrayEquals("payload".toByteArray(), adapter.getObject(path))
            assertFalse(listed.any { it.path.contains("remote.php") })
        }
    }

    @Test
    fun m6S3ListingFollowsContinuationTokens() = runBlocking {
        LoopbackS3Server("vault").use { server ->
            val adapter = S3SyncAdapter(
                targetId = "s3-page",
                config = S3Config(
                    endpoint = server.endpoint,
                    region = "us-east-1",
                    bucket = "vault",
                    accessKey = "AKIATESTKEY",
                    secretKey = "test-secret-key",
                    allowLoopbackHttpForTests = true,
                ),
            )
            adapter.connect()
            repeat(1001) { index ->
                val path = "idea-vault/blobs/${index.toString().padStart(64, '0')}"
                adapter.putObject(path, "x$index".toByteArray(), sha("x$index".toByteArray()))
            }
            assertEquals(1001, adapter.listObjects("idea-vault/blobs/").size)
        }
    }

    @Test
    fun m1S3PrefixAppliesToPutGetListDelete() = runBlocking {
        LoopbackS3Server("vault").use { server ->
            val adapter = S3SyncAdapter(
                targetId = "s3-prefix",
                config = S3Config(
                    endpoint = server.endpoint,
                    region = "us-east-1",
                    bucket = "vault",
                    prefix = "tenant-a",
                    accessKey = "AKIATESTKEY",
                    secretKey = "test-secret-key",
                    allowLoopbackHttpForTests = true,
                ),
            )
            adapter.connect()
            val path = "idea-vault/changes/tablet-a/1.change"
            adapter.putObject(path, "prefixed".toByteArray(), sha("prefixed".toByteArray()))
            assertTrue(server.paths().any { it.startsWith("tenant-a/") })
            assertArrayEquals("prefixed".toByteArray(), adapter.getObject(path))
            assertTrue(adapter.listObjects("idea-vault/").any { it.path == path })
            adapter.deleteObject(path)
            assertEquals(null, adapter.getObject(path))
        }
    }

    @Test
    fun m2SigV4CanonicalUriDoesNotDoubleEncode() {
        val signed = AwsSigV4.sign(
            method = "GET",
            url = "https://s3.example.test/vault/idea-vault/changes/tablet-a/1.change",
            headers = emptyMap(),
            payload = ByteArray(0),
            accessKey = "AKIATESTKEY",
            secretKey = "test-secret-key",
            region = "us-east-1",
            now = java.time.Instant.parse("2026-01-02T03:04:05Z"),
        )
        assertTrue(signed.canonicalRequest.contains("/vault/idea-vault/changes/tablet-a/1.change"))
        assertFalse(signed.canonicalRequest.contains("%2F"))
        val encoded = AwsSigV4.sign(
            method = "GET",
            url = "https://s3.example.test/vault/folder%20name/object",
            headers = emptyMap(),
            payload = ByteArray(0),
            accessKey = "AKIATESTKEY",
            secretKey = "test-secret-key",
            region = "us-east-1",
            now = java.time.Instant.parse("2026-01-02T03:04:05Z"),
        )
        assertTrue(encoded.canonicalRequest.contains("/vault/folder%20name/object"))
        assertFalse(encoded.canonicalRequest.contains("%2520"))
    }
}

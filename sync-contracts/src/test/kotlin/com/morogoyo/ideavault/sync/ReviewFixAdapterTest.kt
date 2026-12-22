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
    fun m7IdeaVaultPrefixStillListsCanonicalPaths() = runBlocking {
        LoopbackS3Server("vault").use { server ->
            val adapter = S3SyncAdapter(
                targetId = "s3-idea-vault-prefix",
                config = S3Config(
                    endpoint = server.endpoint,
                    region = "us-east-1",
                    bucket = "vault",
                    prefix = "idea-vault",
                    accessKey = "AKIATESTKEY",
                    secretKey = "test-secret-key",
                    allowLoopbackHttpForTests = true,
                ),
            )
            adapter.connect()
            val path = "idea-vault/changes/tablet-a/1.change"
            adapter.putObject(path, "prefixed".toByteArray(), sha("prefixed".toByteArray()))
            adapter.putObject("idea-vault/snapshots/tablet-a-5.snapshot", "snap".toByteArray(), sha("snap".toByteArray()))
            val listed = adapter.listObjects("idea-vault/")
            assertTrue(listed.any { it.path == path })
            assertTrue(listed.any { it.path == "idea-vault/snapshots/tablet-a-5.snapshot" })
            assertArrayEquals("prefixed".toByteArray(), adapter.getObject(path))
            assertTrue(server.paths().any { it.startsWith("idea-vault/idea-vault/") })
        }
    }

    @Test
    fun m7IdeaVaultPrefixRestoreRoundTrip() = runBlocking {
        LoopbackS3Server("vault").use { server ->
            val adapter = S3SyncAdapter(
                targetId = "s3-idea-vault-restore",
                config = S3Config(
                    endpoint = server.endpoint,
                    region = "us-east-1",
                    bucket = "vault",
                    prefix = "idea-vault",
                    accessKey = "AKIATESTKEY",
                    secretKey = "test-secret-key",
                    allowLoopbackHttpForTests = true,
                ),
            )
            val source = openPrefixedReplica("tablet-a")
            val idea = com.morogoyo.ideavault.core.Idea(
                id = com.morogoyo.ideavault.core.IdeaId("prefixed-restore"),
                createdAtEpochMs = 1,
                updatedAtEpochMs = 2,
                mode = com.morogoyo.ideavault.core.CaptureMode.TEXT,
                typedText = "prefix restore",
                deviceId = com.morogoyo.ideavault.core.DeviceId("tablet-a"),
            )
            source.replica.ideas.upsert(idea)
            source.sync.recordIdeaChange(idea)
            val material = com.morogoyo.ideavault.core.backup.BackupCrypto.createEncryptedMaterial(
                "prefix-pass",
                listOf(com.morogoyo.ideavault.core.DeviceId("tablet-a")),
            )
            source.sync.syncTarget(
                adapter,
                com.morogoyo.ideavault.core.sync.BackupSession(material.manifest, material.dataKey, true),
            )
            val dest = openPrefixedReplica("tablet-b")
            com.morogoyo.ideavault.core.sync.RestoreEngine(dest.replica, dest.snapshots, { JdbcSqlEngine(it) }).restore(
                adapter,
                com.morogoyo.ideavault.core.sync.RestoreSecret.Passphrase("prefix-pass"),
            )
            org.junit.Assert.assertEquals(
                "prefix restore",
                dest.replica.ideas.get(com.morogoyo.ideavault.core.IdeaId("prefixed-restore"))!!.typedText,
            )
            source.close()
            dest.close()
            material.wipe()
        }
    }

    @Test
    fun m6TruncatedListingWithoutTokenFailsCleanly() = runBlocking {
        val transport = HttpTransport { request ->
            if (request.url.contains("max-keys=1")) {
                HttpResponse(200, emptyMap(), "<ListBucketResult><IsTruncated>false</IsTruncated></ListBucketResult>".toByteArray())
            } else {
                HttpResponse(
                    200,
                    emptyMap(),
                    "<ListBucketResult><IsTruncated>true</IsTruncated><Key>idea-vault/a</Key></ListBucketResult>".toByteArray(),
                )
            }
        }
        val adapter = S3SyncAdapter(
            targetId = "s3-trunc",
            config = S3Config(
                endpoint = "https://s3.example.test",
                region = "us-east-1",
                bucket = "vault",
                accessKey = "AKIATESTKEY",
                secretKey = "test-secret-key",
            ),
            transport = transport,
        )
        adapter.connect()
        val thrown = runCatching { adapter.listObjects("idea-vault/") }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
        assertTrue(thrown!!.message!!.contains("continuation token"))
    }

    @Test
    fun m6LaterListPage404FailsCleanly() = runBlocking {
        var pages = 0
        val transport = HttpTransport { request ->
            if (request.url.contains("max-keys=1")) {
                HttpResponse(200, emptyMap(), "<ListBucketResult><IsTruncated>false</IsTruncated></ListBucketResult>".toByteArray())
            } else {
                pages++
                if (pages == 1) {
                    HttpResponse(
                        200,
                        emptyMap(),
                        "<ListBucketResult><IsTruncated>true</IsTruncated><NextContinuationToken>page-2</NextContinuationToken><Key>idea-vault/a</Key></ListBucketResult>".toByteArray(),
                    )
                } else {
                    HttpResponse(404, emptyMap(), ByteArray(0))
                }
            }
        }
        val adapter = S3SyncAdapter(
            targetId = "s3-404",
            config = S3Config(
                endpoint = "https://s3.example.test",
                region = "us-east-1",
                bucket = "vault",
                accessKey = "AKIATESTKEY",
                secretKey = "test-secret-key",
            ),
            transport = transport,
        )
        adapter.connect()
        val thrown = runCatching { adapter.listObjects("idea-vault/") }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
        assertTrue(thrown!!.message!!.contains("404"))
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

    private fun openPrefixedReplica(device: String): PrefixedReplica {
        val (engine, path) = JdbcSqlEngine.temporary()
        com.morogoyo.ideavault.core.storage.LocalSchema.applyV1(engine)
        com.morogoyo.ideavault.core.storage.SchemaMigrator(engine, FileSnapshotStore(engine, path))
            .migrateTo(com.morogoyo.ideavault.core.storage.SchemaVersion.CURRENT)
        val replica = com.morogoyo.ideavault.core.sync.VaultReplica.sqlite(
            engine,
            com.morogoyo.ideavault.core.storage.InMemoryBlobStore(),
            com.morogoyo.ideavault.core.DeviceId(device),
        )
        return PrefixedReplica(
            jdbc = engine,
            replica = replica,
            snapshots = FileSnapshotStore(engine, path),
            sync = com.morogoyo.ideavault.core.sync.SyncEngine(
                replica,
                com.morogoyo.ideavault.core.SystemClock,
                com.morogoyo.ideavault.core.sync.JdbcSnapshotExporter(engine),
            ),
        )
    }
}

private data class PrefixedReplica(
    val jdbc: JdbcSqlEngine,
    val replica: com.morogoyo.ideavault.core.sync.VaultReplica,
    val snapshots: FileSnapshotStore,
    val sync: com.morogoyo.ideavault.core.sync.SyncEngine,
) {
    fun close() = jdbc.close()
}

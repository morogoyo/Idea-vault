package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.SystemClock
import com.morogoyo.ideavault.core.backup.BackupCrypto
import com.morogoyo.ideavault.core.backup.BackupLayout
import com.morogoyo.ideavault.core.storage.FileSnapshotStore
import com.morogoyo.ideavault.core.storage.JdbcSqlEngine
import com.morogoyo.ideavault.core.storage.LiveDatabaseFiles
import com.morogoyo.ideavault.core.storage.LocalSchema
import com.morogoyo.ideavault.core.storage.SchemaMigrator
import com.morogoyo.ideavault.core.storage.SchemaVersion
import com.morogoyo.ideavault.core.sync.CoreMemoryAdapter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class SyncEngineDrillTest {
    @Test
    fun liveDatabaseWalAndShmAreNeverSyncObjects() {
        assertTrue(LiveDatabaseFiles.isForbiddenSyncObject("idea-vault.db"))
        assertTrue(LiveDatabaseFiles.isForbiddenSyncObject("idea-vault.db-wal"))
        assertTrue(LiveDatabaseFiles.isForbiddenSyncObject("idea-vault.db-shm"))
        assertTrue(BackupLayout.isLiveDatabasePath("snapshots/idea-vault.db"))
        val thrown = runCatching { SyncObjectGuard.requireAllowed("idea-vault.db-wal") }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }

    @Test
    fun blobsAreUploadedBeforeReferencingChanges() = runBlocking {
        val source = replica("tablet-a")
        val audio = source.replica.blobs.put("voice-bytes".toByteArray())
        val idea = idea("voice-1", "tablet-a", audio = audio.sha256)
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val adapter = CoreMemoryAdapter("mem-a")
        val session = encryptedSession()
        source.engine.syncTarget(adapter, session)
        val blobIndex = adapter.putOrder.indexOfFirst { it.contains("/blobs/") }
        val changeIndex = adapter.putOrder.indexOfFirst { it.contains("/changes/") }
        assertTrue(blobIndex >= 0)
        assertTrue(changeIndex >= 0)
        assertTrue("blob must upload before change", blobIndex < changeIndex)
        source.close()
    }

    @Test
    fun twoCopyConcurrentEditsCreateConflictCopies() = runBlocking {
        val left = replica("device-a")
        val right = replica("device-b")
        val original = idea("shared", "device-a", text = "original")
        left.replica.ideas.upsert(original)
        right.replica.ideas.upsert(original)
        val leftEdit = original.copy(
            typedText = "left edit",
            revision = 2,
            parentRevision = 1,
            deviceId = DeviceId("device-a"),
            updatedAtEpochMs = 10,
        )
        val rightEdit = original.copy(
            typedText = "right edit",
            revision = 2,
            parentRevision = 1,
            deviceId = DeviceId("device-b"),
            updatedAtEpochMs = 11,
        )
        left.replica.ideas.upsert(leftEdit)
        right.replica.ideas.upsert(rightEdit)
        left.engine.recordIdeaChange(leftEdit)
        right.engine.recordIdeaChange(rightEdit)
        val adapter = CoreMemoryAdapter("shared-target")
        val session = encryptedSession()
        left.engine.syncTarget(adapter, session)
        right.engine.syncTarget(adapter, session)
        left.engine.syncTarget(adapter, session)
        val conflicts = left.replica.syncStore.openConflicts() + right.replica.syncStore.openConflicts()
        assertTrue(conflicts.isNotEmpty())
        val texts = setOf(
            left.replica.ideas.get(IdeaId("shared"))!!.typedText,
            conflicts.first().losingIdea.typedText,
        )
        assertTrue(texts.contains("left edit") || texts.contains("right edit"))
        left.close()
        right.close()
    }

    @Test
    fun multiTargetFanOutFailureOnADoesNotBlockB() = runBlocking {
        val source = replica("tablet-a")
        val idea = idea("fan-1", "tablet-a", text = "fan out")
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val failing = CoreMemoryAdapter("target-a", failPuts = true)
        val healthy = CoreMemoryAdapter("target-b")
        source.replica.syncStore.upsertTarget(target("target-a"))
        source.replica.syncStore.upsertTarget(target("target-b"))
        val result = source.engine.syncAll(listOf(failing, healthy), encryptedSession())
        assertFalse(result.results.first { it.targetId == "target-a" }.success)
        assertTrue(result.results.first { it.targetId == "target-b" }.success)
        assertTrue(healthy.paths().any { it.contains("manifest.json") })
        source.close()
    }

    @Test
    fun snapshotRetentionAlwaysKeepsLatestGoodSnapshot() {
        val paths = (1..7).map { "idea-vault/snapshots/tablet-a-$it.snapshot" }
        val victims = SnapshotRetention.victims(paths, keepLast = 5)
        assertEquals(2, victims.size)
        assertFalse(victims.contains(paths.last()))
        assertTrue(victims.none { it == paths.maxOrNull() })
    }

    @Test
    fun restoreDrillPassphraseAndRecoveryAgainstMemoryTarget() = runBlocking {
        restoreDrill(CoreMemoryAdapter("restore-mem"))
    }

    @Test
    fun migrateV2ToV3AndRollbackOnFailure() {
        val (engine, dbPath) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        SchemaMigrator(engine, FileSnapshotStore(engine, dbPath)).migrateTo(2)
        assertEquals(2, engine.userVersion())
        SchemaMigrator(engine, FileSnapshotStore(engine, dbPath)).migrateTo(3)
        assertEquals(3, engine.userVersion())
        assertEquals(3, SchemaVersion.CURRENT)
        engine.close()

        val (engine2, dbPath2) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine2)
        SchemaMigrator(engine2, FileSnapshotStore(engine2, dbPath2)).migrateTo(2)
        engine2.execute(
            "INSERT INTO ideas (id, created_at, updated_at, mode, title, typed_text, transcript, ocr_text, transcript_status, status, deleted, revision, device_id) VALUES ('keep', 1, 2, 'TEXT', '', 'survives', '', '', 'NONE', 'ACTIVE', 0, 1, 'tablet-a')",
        )
        val failing = SchemaMigrator(
            engine = engine2,
            snapshots = FileSnapshotStore(engine2, dbPath2),
            migrations = listOf(
                com.morogoyo.ideavault.core.storage.Migration(
                    from = 2,
                    to = 3,
                    statements = listOf("CREATE TABLE broken_v3 (", "SELECT * FROM missing_sync_table"),
                ),
            ),
        )
        val thrown = runCatching { failing.migrateTo(3) }.exceptionOrNull()
        assertTrue(thrown is com.morogoyo.ideavault.core.storage.MigrationFailedException)
        assertEquals(2, engine2.userVersion())
        val text = engine2.query("SELECT typed_text FROM ideas WHERE id = 'keep'").first()["typed_text"]
        assertEquals("survives", text.toString())
        engine2.close()
        Files.deleteIfExists(dbPath)
        Files.deleteIfExists(dbPath2)
    }

    private suspend fun restoreDrill(adapter: CoreMemoryAdapter) {
        val source = replica("tablet-a")
        source.replica.projects.upsert(Project(ProjectId("work"), "Work", createdAtEpochMs = 1, updatedAtEpochMs = 1))
        val blob = source.replica.blobs.put("ink-bytes".toByteArray())
        val idea = idea("restore-1", "tablet-a", text = "restore me", ink = blob.sha256)
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val material = BackupCrypto.createEncryptedMaterial("restore-pass", listOf(DeviceId("tablet-a")))
        val session = BackupSession(material.manifest, material.dataKey, true)
        source.engine.syncTarget(adapter, session)

        val destPass = replica("tablet-b")
        RestoreEngine(destPass.replica, destPass.snapshots, destPass.openSnapshot).restore(
            adapter,
            RestoreSecret.Passphrase("restore-pass"),
        )
        assertEquals("restore me", destPass.replica.ideas.get(IdeaId("restore-1"))!!.typedText)
        assertArrayEquals("ink-bytes".toByteArray(), destPass.replica.blobs.get(blob))
        destPass.close()

        val destRecovery = replica("tablet-c")
        RestoreEngine(destRecovery.replica, destRecovery.snapshots, destRecovery.openSnapshot).restore(
            adapter,
            RestoreSecret.Recovery(material.recoveryKeyFormatted),
        )
        assertEquals("restore me", destRecovery.replica.ideas.get(IdeaId("restore-1"))!!.typedText)
        destRecovery.close()

        val destWrong = replica("tablet-d")
        destWrong.replica.ideas.upsert(idea("local-keep", "tablet-d", text = "keep local"))
        val failed = runCatching {
            RestoreEngine(destWrong.replica, destWrong.snapshots, destWrong.openSnapshot).restore(
                adapter,
                RestoreSecret.Passphrase("wrong"),
            )
        }.exceptionOrNull()
        assertTrue(failed is RestoreFailedException)
        assertEquals("keep local", destWrong.replica.ideas.get(IdeaId("local-keep"))!!.typedText)
        destWrong.close()
        source.close()
        material.wipe()
    }

    private fun encryptedSession(): BackupSession {
        val material = BackupCrypto.createEncryptedMaterial("drill-pass", listOf(DeviceId("tablet-a")))
        return BackupSession(material.manifest, material.dataKey, true)
    }

    private fun replica(device: String): TestReplica {
        val (engine, path) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        SchemaMigrator(engine, FileSnapshotStore(engine, path)).migrateTo(SchemaVersion.CURRENT)
        val blobs = com.morogoyo.ideavault.core.storage.InMemoryBlobStore()
        val replica = VaultReplica.sqlite(engine, blobs, DeviceId(device))
        return TestReplica(engine, path, replica, FileSnapshotStore(engine, path), SyncEngine(replica, SystemClock, JdbcSnapshotExporter(engine)))
    }

    private fun idea(
        id: String,
        device: String,
        text: String = "note",
        audio: String? = null,
        ink: String? = null,
    ): Idea = Idea(
        id = IdeaId(id),
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 2L,
        mode = if (audio != null) CaptureMode.VOICE else if (ink != null) CaptureMode.STYLUS else CaptureMode.TEXT,
        typedText = text,
        audioBlob = audio?.let { com.morogoyo.ideavault.core.BlobHash(it) },
        inkBlob = ink?.let { com.morogoyo.ideavault.core.BlobHash(it) },
        deviceId = DeviceId(device),
    )

    private fun target(id: String) = com.morogoyo.ideavault.core.storage.StoredSyncTarget(
        id = id,
        kind = "S3_COMPATIBLE",
        displayName = id,
        enabled = true,
        endpoint = "https://example.invalid",
        region = "us-east-1",
        bucket = "vault",
        prefix = "",
        pathStyle = true,
        certFingerprint = null,
        createdAtEpochMs = 1L,
    )
}

private data class TestReplica(
    val jdbc: JdbcSqlEngine,
    val path: java.nio.file.Path,
    val replica: VaultReplica,
    val snapshots: FileSnapshotStore,
    val engine: SyncEngine,
) {
    val openSnapshot: (java.nio.file.Path) -> com.morogoyo.ideavault.core.storage.SqlEngine = { JdbcSqlEngine(it) }

    fun close() {
        jdbc.close()
    }
}

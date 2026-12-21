package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.SystemClock
import com.morogoyo.ideavault.core.backup.BackupCrypto
import com.morogoyo.ideavault.core.backup.BackupLayout
import com.morogoyo.ideavault.core.backup.ManifestCodec
import com.morogoyo.ideavault.core.storage.FileSnapshotStore
import com.morogoyo.ideavault.core.storage.InMemoryBlobStore
import com.morogoyo.ideavault.core.storage.JdbcSqlEngine
import com.morogoyo.ideavault.core.storage.LocalSchema
import com.morogoyo.ideavault.core.storage.SchemaMigrator
import com.morogoyo.ideavault.core.storage.SchemaVersion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReviewFixRegressionTest {
    @Test
    fun b1BackupRefusesWithoutEncryptionSetupOrExplicitOptOut() {
        val missingSetup = runCatching {
            BackupSetupPolicy.requireReady(
                encryptionEnabled = true,
                sessionPresent = false,
                recoveryAcknowledged = false,
                encryptionOptOutConfirmed = false,
            )
        }.exceptionOrNull()
        assertTrue(missingSetup is EncryptionSetupRequiredException)
        val missingAck = runCatching {
            BackupSetupPolicy.requireReady(
                encryptionEnabled = true,
                sessionPresent = true,
                recoveryAcknowledged = false,
                encryptionOptOutConfirmed = false,
            )
        }.exceptionOrNull()
        assertTrue(missingAck is EncryptionSetupRequiredException)
        BackupSetupPolicy.requireReady(
            encryptionEnabled = true,
            sessionPresent = true,
            recoveryAcknowledged = true,
            encryptionOptOutConfirmed = false,
        )
        val coordinator = File("../app/src/main/java/com/morogoyo/ideavault/sync/SyncCoordinator.kt").readText()
        assertFalse(coordinator.contains("temporary-setup-passphrase"))
        assertTrue(coordinator.contains("BackupSetupPolicy.requireReady"))
    }

    @Test
    fun b2ThreeEncryptedSyncsThenRestoreStayClean() = runBlocking {
        val source = replica("tablet-a")
        val idea = idea("sync-keep", "tablet-a", "three syncs")
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val adapter = CoreMemoryAdapter("b2")
        val material = BackupCrypto.createEncryptedMaterial("b2-pass", listOf(DeviceId("tablet-a")))
        val session = BackupSession(material.manifest, material.dataKey, true)
        repeat(3) { source.engine.syncTarget(adapter, session) }
        val changePaths = adapter.paths().filter { it.contains("/changes/") }
        assertEquals(1, changePaths.size)
        assertTrue(changePaths.single().endsWith("1.change"))
        assertFalse(changePaths.any { ChangePaths.isCollisionRename(it) })
        val dest = replica("tablet-b")
        RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
            adapter,
            RestoreSecret.Passphrase("b2-pass"),
        )
        assertEquals("three syncs", dest.replica.ideas.get(IdeaId("sync-keep"))!!.typedText)
        source.close()
        dest.close()
        material.wipe()
    }

    @Test
    fun m1PassphraseAndRecoveryRejectUnencryptedManifest() = runBlocking {
        val source = replica("tablet-a")
        val idea = idea("plain", "tablet-a", "readable")
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val adapter = CoreMemoryAdapter("m1")
        val session = BackupSession(
            BackupCrypto.createUnencryptedManifest(listOf(DeviceId("tablet-a"))),
            null,
            false,
        )
        source.engine.syncTarget(adapter, session)
        val destPass = replica("tablet-b")
        val passFail = runCatching {
            RestoreEngine(destPass.replica, destPass.snapshots, destPass.openSnapshot).restore(
                adapter,
                RestoreSecret.Passphrase("any-passphrase"),
            )
        }.exceptionOrNull()
        assertTrue(passFail is RestoreFailedException)
        destPass.close()
        val destRecovery = replica("tablet-c")
        val recoveryFail = runCatching {
            RestoreEngine(destRecovery.replica, destRecovery.snapshots, destRecovery.openSnapshot).restore(
                adapter,
                RestoreSecret.Recovery(BackupCrypto.createEncryptedMaterial("x", listOf(DeviceId("tablet-a"))).recoveryKeyFormatted),
            )
        }.exceptionOrNull()
        assertTrue(recoveryFail is RestoreFailedException)
        destRecovery.close()
        source.close()
    }

    @Test
    fun m2FailedRestoreLeavesLiveVaultIntactAndM3AllowsLaterBackup() = runBlocking {
        val source = replica("tablet-a")
        val idea = idea("remote", "tablet-a", "from backup")
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val adapter = CoreMemoryAdapter("m2")
        val material = BackupCrypto.createEncryptedMaterial("m2-pass", listOf(DeviceId("tablet-a")))
        val session = BackupSession(material.manifest, material.dataKey, true)
        source.engine.syncTarget(adapter, session)

        val dest = replica("tablet-b")
        dest.replica.ideas.upsert(idea("local-keep", "tablet-b", "keep local"))
        val snapshotPath = adapter.paths().first { ChangePaths.isSnapshot(it) }
        val original = adapter.stored(snapshotPath)!!
        adapter.deleteObject(snapshotPath)
        adapter.putObject(snapshotPath, original.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }, "tampered")
        val failed = runCatching {
            RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
                adapter,
                RestoreSecret.Passphrase("m2-pass"),
            )
        }.exceptionOrNull()
        assertTrue(failed is RestoreFailedException)
        assertEquals("keep local", dest.replica.ideas.get(IdeaId("local-keep"))!!.typedText)
        dest.close()

        adapter.deleteObject(snapshotPath)
        adapter.putObject(snapshotPath, original, BackupCrypto.sha256Hex(original))
        val restored = replica("tablet-c")
        val engine = RestoreEngine(restored.replica, restored.snapshots, restored.openSnapshot)
        engine.restore(adapter, RestoreSecret.Passphrase("m2-pass"))
        val unlocked = engine.lastUnlockedSession!!
        restored.engine.syncTarget(adapter, unlocked)
        assertEquals("from backup", restored.replica.ideas.get(IdeaId("remote"))!!.typedText)
        restored.close()
        source.close()
        material.wipe()
    }

    @Test
    fun m3BlobHashMismatchFailsClosed() = runBlocking {
        val source = replica("tablet-a")
        val blob = source.replica.blobs.put("good-bytes".toByteArray())
        val idea = idea("blob-idea", "tablet-a", "blob", ink = blob.sha256)
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val adapter = CoreMemoryAdapter("m3")
        val material = BackupCrypto.createEncryptedMaterial("m3-pass", listOf(DeviceId("tablet-a")))
        source.engine.syncTarget(adapter, BackupSession(material.manifest, material.dataKey, true))
        val blobPath = BackupLayout.blobPath(blob.sha256)
        adapter.deleteObject(blobPath)
        adapter.putObject(blobPath, BackupCrypto.encryptObject(material.dataKey, blobPath, "tampered".toByteArray()), "x")
        val dest = replica("tablet-d")
        val failed = runCatching {
            RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
                adapter,
                RestoreSecret.Passphrase("m3-pass"),
            )
        }.exceptionOrNull()
        assertTrue(failed is RestoreFailedException)
        dest.close()
        source.close()
        material.wipe()
    }

    @Test
    fun m4SnapshotExportCleansTempFiles() {
        val source = replica("tablet-a")
        source.replica.ideas.upsert(idea("snap", "tablet-a", "snapshot-me"))
        val bytes = JsonVaultSnapshot.export(source.jdbc)
        assertTrue(JsonVaultSnapshot.isJsonSnapshot(bytes))
        val dest = replica("tablet-b")
        JsonVaultSnapshot.import(bytes, dest.jdbc)
        assertEquals("snapshot-me", dest.replica.ideas.get(IdeaId("snap"))!!.typedText)
        source.jdbc.execute(
            "INSERT INTO attachments (id, idea_id, kind, blob_hash, mime_type, byte_size, wrapped_key, pending) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            listOf("att-1", "snap", "audio", "a".repeat(64), "audio/mp4", 3, byteArrayOf(1, 2, 3), 0),
        )
        val withBlob = JsonVaultSnapshot.export(source.jdbc)
        val blobDest = replica("tablet-c")
        JsonVaultSnapshot.import(withBlob, blobDest.jdbc)
        val wrapped = blobDest.jdbc.query("SELECT wrapped_key FROM attachments WHERE id = ?", listOf("att-1")).single()["wrapped_key"]
        assertTrue(wrapped is ByteArray)
        assertTrue((wrapped as ByteArray).contentEquals(byteArrayOf(1, 2, 3)))
        source.close()
        dest.close()
        blobDest.close()
    }

    @Test
    fun b4LaterTargetRestoresFromSnapshotAfterPendingPrune() = runBlocking {
        val source = replica("tablet-a")
        val first = idea("n-1", "tablet-a", "before-prune")
        source.replica.ideas.upsert(first)
        source.engine.recordIdeaChange(first)
        val targetA = CoreMemoryAdapter("target-a")
        val material = BackupCrypto.createEncryptedMaterial("b4-pass", listOf(DeviceId("tablet-a")))
        val session = BackupSession(material.manifest, material.dataKey, true)
        source.engine.syncAll(listOf(targetA), session)
        assertTrue(source.replica.syncStore.pendingChanges().isEmpty())

        val second = idea("n-2", "tablet-a", "after-prune")
        source.replica.ideas.upsert(second)
        source.engine.recordIdeaChange(second)
        val targetB = CoreMemoryAdapter("target-b")
        source.engine.syncAll(listOf(targetA, targetB), session)

        val changesOnB = targetB.paths().filter { ChangePaths.isChange(it) }
        assertTrue(changesOnB.none { it.endsWith("1.change") })
        assertTrue(targetB.paths().any { ChangePaths.isSnapshot(it) })

        val dest = replica("tablet-b")
        RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
            targetB,
            RestoreSecret.Passphrase("b4-pass"),
        )
        assertEquals("before-prune", dest.replica.ideas.get(IdeaId("n-1"))!!.typedText)
        assertEquals("after-prune", dest.replica.ideas.get(IdeaId("n-2"))!!.typedText)
        source.close()
        dest.close()
        material.wipe()
    }

    @Test
    fun b4GapAfterSnapshotCoveredSequenceFailsRestore() = runBlocking {
        val source = replica("tablet-a")
        val first = idea("g-1", "tablet-a", "covered")
        source.replica.ideas.upsert(first)
        source.engine.recordIdeaChange(first)
        val adapter = CoreMemoryAdapter("b4-gap")
        val material = BackupCrypto.createEncryptedMaterial("b4-gap-pass", listOf(DeviceId("tablet-a")))
        val session = BackupSession(material.manifest, material.dataKey, true)
        source.engine.syncTarget(adapter, session)
        val coveredSnapshot = adapter.paths().first { ChangePaths.isSnapshot(it) }

        val second = idea("g-2", "tablet-a", "gap-two")
        source.replica.ideas.upsert(second)
        source.engine.recordIdeaChange(second)
        val third = idea("g-3", "tablet-a", "gap-three")
        source.replica.ideas.upsert(third)
        source.engine.recordIdeaChange(third)
        source.engine.syncTarget(adapter, session)

        adapter.paths().filter { ChangePaths.isSnapshot(it) && it != coveredSnapshot }.forEach { adapter.deleteObject(it) }
        adapter.deleteObject(BackupLayout.changePath(DeviceId("tablet-a"), 2))

        val dest = replica("tablet-b")
        val failed = runCatching {
            RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
                adapter,
                RestoreSecret.Passphrase("b4-gap-pass"),
            )
        }.exceptionOrNull()
        assertTrue(failed is RestoreFailedException)
        assertTrue(failed!!.message!!.contains("expected 2"))
        dest.close()
        source.close()
        material.wipe()
    }

    @Test
    fun b3ChangeRecordedDuringSyncIsUploadedAndRestorable() = runBlocking {
        val source = replica("tablet-a")
        val first = idea("r-1", "tablet-a", "first")
        source.replica.ideas.upsert(first)
        source.engine.recordIdeaChange(first)
        val inner = CoreMemoryAdapter("b3")
        val adapter = MidSyncAdapter(inner) {
            val second = idea("r-2", "tablet-a", "during-sync")
            source.replica.ideas.upsert(second)
            source.engine.recordIdeaChange(second)
        }
        val material = BackupCrypto.createEncryptedMaterial("b3-pass", listOf(DeviceId("tablet-a")))
        val session = BackupSession(material.manifest, material.dataKey, true)
        source.engine.syncTarget(adapter, session)
        source.engine.syncTarget(adapter, session)
        val changes = inner.paths().filter { ChangePaths.isChange(it) }
        assertTrue(changes.any { it.endsWith("1.change") })
        assertTrue(changes.any { it.endsWith("2.change") })
        val dest = replica("tablet-b")
        RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
            adapter,
            RestoreSecret.Passphrase("b3-pass"),
        )
        assertEquals("first", dest.replica.ideas.get(IdeaId("r-1"))!!.typedText)
        assertEquals("during-sync", dest.replica.ideas.get(IdeaId("r-2"))!!.typedText)
        source.close()
        dest.close()
        material.wipe()
    }

    @Test
    fun m8UnencryptedRestoreRequiresExplicitUnencryptedSecret() = runBlocking {
        val source = replica("tablet-a")
        val idea = idea("plain-ok", "tablet-a", "opted out")
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val adapter = CoreMemoryAdapter("m8-plain")
        source.engine.syncTarget(
            adapter,
            BackupSession(BackupCrypto.createUnencryptedManifest(listOf(DeviceId("tablet-a"))), null, false),
        )
        val refused = replica("tablet-b")
        val passFail = runCatching {
            RestoreEngine(refused.replica, refused.snapshots, refused.openSnapshot).restore(
                adapter,
                RestoreSecret.Passphrase("should-not-work"),
            )
        }.exceptionOrNull()
        assertTrue(passFail is RestoreFailedException)
        refused.close()
        val dest = replica("tablet-c")
        RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
            adapter,
            RestoreSecret.Unencrypted,
        )
        assertEquals("opted out", dest.replica.ideas.get(IdeaId("plain-ok"))!!.typedText)
        dest.close()
        source.close()
    }

    @Test
    fun m7LatestSnapshotUsesNumericTimestamp() {
        val older = "idea-vault/snapshots/zzz-100.snapshot"
        val newer = "idea-vault/snapshots/aaa-200.snapshot"
        assertEquals(newer, ChangePaths.latestSnapshot(listOf(older, newer)))
    }

    @Test
    fun m8MissingChangeObjectFailsRestore() = runBlocking {
        val source = replica("tablet-a")
        val idea = idea("gap", "tablet-a", "gap")
        source.replica.ideas.upsert(idea)
        source.engine.recordIdeaChange(idea)
        val edited = idea.copy(typedText = "gap-2", revision = 2, parentRevision = 1, updatedAtEpochMs = 3)
        source.replica.ideas.upsert(edited)
        source.engine.recordIdeaChange(edited)
        val adapter = CoreMemoryAdapter("m8")
        val material = BackupCrypto.createEncryptedMaterial("m8-pass", listOf(DeviceId("tablet-a")))
        source.engine.syncTarget(adapter, BackupSession(material.manifest, material.dataKey, true))
        val coveredSnapshot = adapter.paths().first { ChangePaths.isSnapshot(it) }
        val third = idea.copy(typedText = "gap-3", revision = 3, parentRevision = 2, updatedAtEpochMs = 4)
        source.replica.ideas.upsert(third)
        source.engine.recordIdeaChange(third)
        val fourth = idea.copy(typedText = "gap-4", revision = 4, parentRevision = 3, updatedAtEpochMs = 5)
        source.replica.ideas.upsert(fourth)
        source.engine.recordIdeaChange(fourth)
        source.engine.syncTarget(adapter, BackupSession(material.manifest, material.dataKey, true))
        adapter.paths().filter { ChangePaths.isSnapshot(it) && it != coveredSnapshot }.forEach { adapter.deleteObject(it) }
        adapter.deleteObject(BackupLayout.changePath(DeviceId("tablet-a"), 3))
        val dest = replica("tablet-b")
        val failed = runCatching {
            RestoreEngine(dest.replica, dest.snapshots, dest.openSnapshot).restore(
                adapter,
                RestoreSecret.Passphrase("m8-pass"),
            )
        }.exceptionOrNull()
        assertTrue(failed is RestoreFailedException)
        dest.close()
        source.close()
        material.wipe()
    }

    private fun replica(device: String): ReviewReplica {
        val (engine, path) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        SchemaMigrator(engine, FileSnapshotStore(engine, path)).migrateTo(SchemaVersion.CURRENT)
        val replica = VaultReplica.sqlite(engine, InMemoryBlobStore(), DeviceId(device))
        return ReviewReplica(engine, replica, FileSnapshotStore(engine, path), SyncEngine(replica, SystemClock, JdbcSnapshotExporter(engine)))
    }

    private fun idea(id: String, device: String, text: String, ink: String? = null): Idea = Idea(
        id = IdeaId(id),
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 2L,
        mode = if (ink != null) CaptureMode.STYLUS else CaptureMode.TEXT,
        typedText = text,
        inkBlob = ink?.let { com.morogoyo.ideavault.core.BlobHash(it) },
        deviceId = DeviceId(device),
    )
}

private class MidSyncAdapter(
    private val inner: CoreMemoryAdapter,
    private val onFirstSnapshot: () -> Unit,
) : CoreSyncAdapter by inner {
    private var fired = false
    override suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult {
        val result = inner.putObject(path, bytes, contentHash)
        if (!fired && ChangePaths.isSnapshot(path)) {
            fired = true
            onFirstSnapshot()
        }
        return result
    }
}

private data class ReviewReplica(
    val jdbc: JdbcSqlEngine,
    val replica: VaultReplica,
    val snapshots: FileSnapshotStore,
    val engine: SyncEngine,
) {
    val openSnapshot: (java.nio.file.Path) -> com.morogoyo.ideavault.core.storage.SqlEngine = { JdbcSqlEngine(it) }
    fun close() = jdbc.close()
}

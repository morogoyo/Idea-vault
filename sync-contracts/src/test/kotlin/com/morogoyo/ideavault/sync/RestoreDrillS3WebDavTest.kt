package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt
import com.morogoyo.ideavault.core.PromptType
import com.morogoyo.ideavault.core.SystemClock
import com.morogoyo.ideavault.core.backup.BackupCrypto
import com.morogoyo.ideavault.core.storage.InMemoryBlobStore
import com.morogoyo.ideavault.core.storage.LocalSchema
import com.morogoyo.ideavault.core.storage.SchemaMigrator
import com.morogoyo.ideavault.core.storage.SchemaVersion
import com.morogoyo.ideavault.core.sync.BackupSession
import com.morogoyo.ideavault.core.sync.JdbcSnapshotExporter
import com.morogoyo.ideavault.core.sync.RestoreEngine
import com.morogoyo.ideavault.core.sync.RestoreSecret
import com.morogoyo.ideavault.core.sync.SyncEngine
import com.morogoyo.ideavault.core.sync.VaultReplica
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreDrillS3WebDavTest {
    @Test
    fun s3RestoreDrillPassphraseAndRecovery() = runBlocking {
        LoopbackS3Server("vault").use { server ->
            val adapter = S3SyncAdapter(
                targetId = "s3-restore",
                config = S3Config(
                    endpoint = server.endpoint,
                    region = "us-east-1",
                    bucket = "vault",
                    accessKey = "AKIATESTKEY",
                    secretKey = "test-secret-key",
                    allowLoopbackHttpForTests = true,
                ),
            )
            restoreBothSecrets(adapter)
        }
    }

    @Test
    fun webDavRestoreDrillPassphraseAndRecovery() = runBlocking {
        LoopbackWebDavServer().use { server ->
            val adapter = WebDavSyncAdapter(
                targetId = "dav-restore",
                config = WebDavConfig(
                    endpoint = server.endpoint,
                    username = "user",
                    password = "pass",
                    allowLoopbackHttpForTests = true,
                ),
            )
            restoreBothSecrets(adapter)
        }
    }

    private suspend fun restoreBothSecrets(adapter: SyncAdapter) {
        val source = openReplica("tablet-a")
        source.replica.projects.upsert(Project(ProjectId("work"), "Work", createdAtEpochMs = 1, updatedAtEpochMs = 1))
        val blob = source.replica.blobs.put("audio-restore".toByteArray())
        val idea = Idea(
            id = IdeaId("idea-restore"),
            createdAtEpochMs = 1,
            updatedAtEpochMs = 2,
            mode = CaptureMode.VOICE,
            typedText = "voice restore",
            audioBlob = blob,
            deviceId = DeviceId("tablet-a"),
        )
        source.replica.ideas.upsert(idea)
        val prompt = Prompt(
            id = "prompt-1",
            ideaId = idea.id,
            type = PromptType.NEXT_STEP,
            question = "What next?",
            createdAtEpochMs = 3,
        )
        source.replica.prompts.upsert(prompt)
        source.sync.recordIdeaChange(idea)
        source.sync.recordProjectChange(source.replica.projects.get(ProjectId("work"))!!)
        source.sync.recordPromptChange(prompt)
        val material = BackupCrypto.createEncryptedMaterial("s3-dav-pass", listOf(DeviceId("tablet-a")))
        source.sync.syncTarget(adapter, BackupSession(material.manifest, material.dataKey, true))

        val destPass = openReplica("fresh-pass")
        RestoreEngine(destPass.replica, destPass.snapshots, { JdbcSqlEngine(it) }).restore(
            adapter,
            RestoreSecret.Passphrase("s3-dav-pass"),
        )
        assertEquals("voice restore", destPass.replica.ideas.get(IdeaId("idea-restore"))!!.typedText)
        assertEquals("Work", destPass.replica.projects.get(ProjectId("work"))!!.name)
        assertEquals("What next?", destPass.replica.prompts.get("prompt-1")!!.question)
        assertArrayEquals("audio-restore".toByteArray(), destPass.replica.blobs.get(blob))
        destPass.close()

        val destRecovery = openReplica("fresh-recovery")
        RestoreEngine(destRecovery.replica, destRecovery.snapshots, { JdbcSqlEngine(it) }).restore(
            adapter,
            RestoreSecret.Recovery(material.recoveryKeyFormatted),
        )
        assertEquals("voice restore", destRecovery.replica.ideas.get(IdeaId("idea-restore"))!!.typedText)
        destRecovery.close()
        source.close()
        material.wipe()
    }

    private fun openReplica(device: String): DrillReplica {
        val (engine, path) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        SchemaMigrator(engine, FileSnapshotStore(engine, path)).migrateTo(SchemaVersion.CURRENT)
        val replica = VaultReplica.sqlite(engine, InMemoryBlobStore(), DeviceId(device))
        return DrillReplica(
            jdbc = engine,
            replica = replica,
            snapshots = FileSnapshotStore(engine, path),
            sync = SyncEngine(replica, SystemClock, JdbcSnapshotExporter(engine)),
        )
    }
}

private data class DrillReplica(
    val jdbc: JdbcSqlEngine,
    val replica: VaultReplica,
    val snapshots: FileSnapshotStore,
    val sync: SyncEngine,
) {
    fun close() = jdbc.close()
}

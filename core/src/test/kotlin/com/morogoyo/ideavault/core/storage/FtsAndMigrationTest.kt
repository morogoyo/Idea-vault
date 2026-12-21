package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.TranscriptStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.file.Files

class FtsAndMigrationTest {
    @Test
    fun fts5FindsTypedTranscriptAndOcrText() {
        val (engine, _) = JdbcSqlEngine.temporary()
        engine.useAndClose {
            LocalSchema.applyV1(engine)
            val store = SqlVaultStore(engine)
            store.upsert(idea("1", typed = "widget capture from the home screen"))
            store.upsert(idea("2", transcript = "voice note about ceramic hinges"))
            store.upsert(idea("3", ocr = "handwritten supplier list"))
            store.upsert(idea("4", title = "Garden plan", typed = "tomatoes"))

            assertEquals(listOf("1"), store.search("widget").map { it.id.value })
            assertEquals(listOf("2"), store.search("hinges").map { it.id.value })
            assertEquals(listOf("3"), store.search("supplier").map { it.id.value })
            assertEquals(listOf("4"), store.search("Garden").map { it.id.value })
            assertTrue(store.search("missing-token").isEmpty())
            assertTrue(store.search("!!!").isEmpty())
        }
    }

    @Test
    fun draftsPersistAndRecoverFromSqlite() {
        val (engine, _) = JdbcSqlEngine.temporary()
        engine.useAndClose {
            LocalSchema.applyV1(engine)
            val store = SqlVaultStore(engine)
            store.saveDraft(
                com.morogoyo.ideavault.core.Draft(
                    id = "draft-1",
                    mode = CaptureMode.TEXT,
                    typedText = "recovered draft",
                    updatedAtEpochMs = 42L,
                ),
            )
            assertEquals("recovered draft", store.latestDraft(CaptureMode.TEXT)!!.typedText)
        }
    }

    @Test
    fun e17FailedMigrationRollsBackToVacuumIntoSnapshot() {
        val (engine, dbPath) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        val store = SqlVaultStore(engine)
        store.upsert(idea("keep-me", typed = "survives rollback"))
        val snapshots = FileSnapshotStore(engine, dbPath)
        val migrator = SchemaMigrator(
            engine = engine,
            snapshots = snapshots,
            migrations = listOf(
                Migration(
                    from = 1,
                    to = 2,
                    statements = listOf("CREATE TABLE broken_upgrade (", "SELECT * FROM definitely_missing"),
                ),
            ),
        )
        try {
            migrator.migrateTo(2)
            fail("migration should fail")
        } catch (error: MigrationFailedException) {
            assertTrue(error.message!!.contains("snapshot"))
        }
        assertEquals(1, engine.userVersion())
        val restored = SqlVaultStore(engine)
        assertEquals("survives rollback", restored.get(IdeaId("keep-me"))!!.typedText)
        engine.close()
        Files.deleteIfExists(dbPath)
    }

    @Test
    fun successfulMigrationAdvancesUserVersionAfterSnapshot() {
        val (engine, dbPath) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        val migrator = SchemaMigrator(
            engine = engine,
            snapshots = FileSnapshotStore(engine, dbPath),
            migrations = listOf(
                Migration(
                    from = 1,
                    to = 2,
                    statements = listOf("ALTER TABLE ideas ADD COLUMN exported INTEGER NOT NULL DEFAULT 0"),
                ),
            ),
        )
        migrator.migrateTo(2)
        assertEquals(2, engine.userVersion())
        assertTrue(Files.notExists(dbPath.resolveSibling("pre-migration.snapshot")))
        engine.close()
    }

    @Test
    fun transactionRollsBackFailedIdeaAndFtsWrites() {
        val (engine, _) = JdbcSqlEngine.temporary()
        engine.useAndClose {
            LocalSchema.applyV1(engine)
            val store = SqlVaultStore(engine)
            try {
                engine.inTransaction {
                    store.upsert(idea("tx-1", typed = "should roll back"))
                    engine.execute("INSERT INTO missing_table(id) VALUES (1)")
                }
                fail("transaction should fail")
            } catch (_: Exception) {
            }
            assertTrue(store.listRecent(10).isEmpty())
            assertTrue(store.search("roll").isEmpty())
        }
    }

    @Test
    fun transactionCommitsIdeaAndFtsTogether() {
        val (engine, _) = JdbcSqlEngine.temporary()
        engine.useAndClose {
            LocalSchema.applyV1(engine)
            val store = SqlVaultStore(engine)
            store.upsert(idea("tx-2", typed = "committed hinges"))
            assertEquals("committed hinges", store.get(IdeaId("tx-2"))!!.typedText)
            assertEquals(listOf("tx-2"), store.search("hinges").map { it.id.value })
        }
    }

    private fun idea(
        id: String,
        title: String = "",
        typed: String = "",
        transcript: String = "",
        ocr: String = "",
    ): Idea = Idea(
        id = IdeaId(id),
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 2L,
        mode = CaptureMode.TEXT,
        title = title,
        typedText = typed,
        transcript = transcript,
        ocrText = ocr,
        transcriptStatus = if (transcript.isBlank()) TranscriptStatus.NONE else TranscriptStatus.READY,
        deviceId = DeviceId("tablet-a"),
    )
}

private fun JdbcSqlEngine.useAndClose(block: () -> Unit) {
    try {
        block()
    } finally {
        close()
    }
}

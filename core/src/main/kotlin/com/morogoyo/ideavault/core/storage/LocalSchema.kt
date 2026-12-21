package com.morogoyo.ideavault.core.storage

object LocalSchema {
    val v1Statements: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS ideas (
          id TEXT PRIMARY KEY NOT NULL,
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL,
          mode TEXT NOT NULL,
          title TEXT NOT NULL DEFAULT '',
          typed_text TEXT NOT NULL DEFAULT '',
          transcript TEXT NOT NULL DEFAULT '',
          ocr_text TEXT NOT NULL DEFAULT '',
          transcript_status TEXT NOT NULL DEFAULT 'NONE',
          audio_blob TEXT,
          ink_blob TEXT,
          ink_preview_blob TEXT,
          project_id TEXT,
          priority INTEGER,
          status TEXT NOT NULL,
          deleted INTEGER NOT NULL DEFAULT 0,
          revision INTEGER NOT NULL,
          parent_revision INTEGER,
          device_id TEXT NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS drafts (
          id TEXT PRIMARY KEY NOT NULL,
          mode TEXT NOT NULL,
          typed_text TEXT NOT NULL DEFAULT '',
          ink_payload TEXT NOT NULL DEFAULT '',
          audio_blob TEXT,
          updated_at INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS attachments (
          id TEXT PRIMARY KEY NOT NULL,
          idea_id TEXT,
          kind TEXT NOT NULL,
          blob_hash TEXT NOT NULL,
          mime_type TEXT NOT NULL,
          byte_size INTEGER NOT NULL,
          wrapped_key BLOB NOT NULL,
          pending INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS transcription_queue (
          idea_id TEXT PRIMARY KEY NOT NULL,
          audio_blob TEXT NOT NULL,
          queued_at INTEGER NOT NULL,
          attempts INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS ideas_fts USING fts5(
          idea_id UNINDEXED,
          title,
          body,
          transcript,
          ocr,
          tokenize = 'porter'
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS ideas_updated_at ON ideas(updated_at DESC)",
        "CREATE INDEX IF NOT EXISTS drafts_mode_updated ON drafts(mode, updated_at DESC)",
    )

    fun applyV1(engine: SqlEngine) {
        v1Statements.forEach { engine.execute(it) }
        engine.setUserVersion(1)
    }
}

data class Migration(
    val from: Int,
    val to: Int,
    val statements: List<String>,
)

class MigrationFailedException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

interface SnapshotStore {
    fun vacuumIntoSnapshot(): String
    fun restore(snapshotPath: String)
    fun deleteSnapshot(snapshotPath: String)
}

/**
 * Pre-migration snapshot + rollback (E-17, REQ-IV-35).
 */
class SchemaMigrator(
    private val engine: SqlEngine,
    private val snapshots: SnapshotStore,
    private val migrations: List<Migration> = emptyList(),
) {
    fun migrateTo(targetVersion: Int) {
        val current = engine.userVersion()
        if (current == 0) {
            LocalSchema.applyV1(engine)
        }
        val afterCreate = engine.userVersion()
        if (afterCreate >= targetVersion) return
        val snapshot = snapshots.vacuumIntoSnapshot()
        try {
            engine.inTransaction {
                migrations
                    .filter { it.from >= afterCreate && it.to <= targetVersion }
                    .sortedBy { it.to }
                    .forEach { migration ->
                        if (engine.userVersion() != migration.from) {
                            throw MigrationFailedException(
                                "expected user_version ${migration.from} before migrating to ${migration.to}",
                            )
                        }
                        migration.statements.forEach { engine.execute(it) }
                        engine.setUserVersion(migration.to)
                    }
                if (engine.userVersion() != targetVersion) {
                    throw MigrationFailedException(
                        "schema ended at ${engine.userVersion()} instead of $targetVersion",
                    )
                }
            }
            snapshots.deleteSnapshot(snapshot)
        } catch (error: Throwable) {
            snapshots.restore(snapshot)
            snapshots.deleteSnapshot(snapshot)
            throw MigrationFailedException("migration failed; restored pre-migration snapshot", error)
        }
    }
}

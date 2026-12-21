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

    val v2Statements: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS projects (
          id TEXT PRIMARY KEY NOT NULL,
          name TEXT NOT NULL,
          archived INTEGER NOT NULL DEFAULT 0,
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS prompts (
          id TEXT PRIMARY KEY NOT NULL,
          idea_id TEXT NOT NULL,
          type TEXT NOT NULL,
          question TEXT NOT NULL,
          state TEXT NOT NULL,
          snooze_until INTEGER,
          answer TEXT,
          shown_count INTEGER NOT NULL DEFAULT 0,
          last_shown_at INTEGER,
          created_at INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS suggestion_dismissals (
          idea_id TEXT NOT NULL,
          project_id TEXT NOT NULL,
          PRIMARY KEY (idea_id, project_id)
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS settings (
          key TEXT PRIMARY KEY NOT NULL,
          value TEXT NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS ideas_project_id ON ideas(project_id)",
        "CREATE INDEX IF NOT EXISTS prompts_idea_id ON prompts(idea_id)",
        "CREATE INDEX IF NOT EXISTS prompts_state ON prompts(state)",
        """
        INSERT OR IGNORE INTO projects (id, name, archived, created_at, updated_at)
        VALUES ('work', 'Work', 0, 0, 0)
        """.trimIndent(),
        """
        INSERT OR IGNORE INTO projects (id, name, archived, created_at, updated_at)
        VALUES ('personal', 'Personal', 0, 0, 0)
        """.trimIndent(),
        """
        INSERT OR IGNORE INTO projects (id, name, archived, created_at, updated_at)
        VALUES ('side-projects', 'Side Projects', 0, 0, 0)
        """.trimIndent(),
        """
        INSERT OR IGNORE INTO settings (key, value) VALUES ('prompts_enabled', 'true')
        """.trimIndent(),
    )

    val v1ToV2: Migration = Migration(
        from = 1,
        to = 2,
        statements = v2Statements,
    )

    fun applyV1(engine: SqlEngine) {
        v1Statements.forEach { engine.execute(it) }
        engine.setUserVersion(1)
    }

    fun defaultMigrations(): List<Migration> = listOf(v1ToV2)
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
    private val migrations: List<Migration> = LocalSchema.defaultMigrations(),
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

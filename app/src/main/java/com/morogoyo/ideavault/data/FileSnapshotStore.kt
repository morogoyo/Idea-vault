package com.morogoyo.ideavault.data

import com.morogoyo.ideavault.core.storage.SnapshotStore
import java.io.File

class FileSnapshotStore(
    private val engine: SqlCipherEngine,
    private val databaseFile: File,
    private val snapshotDir: File,
) : SnapshotStore {
    override fun vacuumIntoSnapshot(): String {
        snapshotDir.mkdirs()
        val snapshot = File(snapshotDir, "pre-migration.snapshot")
        if (snapshot.exists()) snapshot.delete()
        engine.vacuumInto(snapshot.absolutePath)
        verifyEncryptedSnapshot(snapshot)
        return snapshot.absolutePath
    }

    override fun restore(snapshotPath: String) {
        val snapshot = File(snapshotPath)
        verifyEncryptedSnapshot(snapshot)
        engine.close()
        snapshot.copyTo(databaseFile, overwrite = true)
        File(databaseFile.absolutePath + "-wal").delete()
        File(databaseFile.absolutePath + "-shm").delete()
        engine.reopen()
    }

    override fun deleteSnapshot(snapshotPath: String) {
        File(snapshotPath).delete()
    }

    private fun verifyEncryptedSnapshot(snapshot: File) {
        require(snapshot.exists() && snapshot.length() > 0L) { "pre-migration snapshot is missing" }
        val header = snapshot.inputStream().use { input ->
            val bytes = ByteArray(16)
            val read = input.read(bytes)
            if (read <= 0) ByteArray(0) else bytes.copyOf(read)
        }
        val plaintextSqlite = "SQLite format 3".toByteArray(Charsets.US_ASCII)
        require(!header.decodeToString().startsWith("SQLite format 3")) {
            "pre-migration snapshot is not encrypted"
        }
        require(!header.contentEquals(plaintextSqlite.copyOf(header.size.coerceAtMost(plaintextSqlite.size))) || header.size < 15) {
            "pre-migration snapshot is not encrypted"
        }
    }
}

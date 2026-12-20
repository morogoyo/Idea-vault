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
        return snapshot.absolutePath
    }

    override fun restore(snapshotPath: String) {
        engine.close()
        File(snapshotPath).copyTo(databaseFile, overwrite = true)
        File(databaseFile.absolutePath + "-wal").delete()
        File(databaseFile.absolutePath + "-shm").delete()
        engine.reopen()
    }
}

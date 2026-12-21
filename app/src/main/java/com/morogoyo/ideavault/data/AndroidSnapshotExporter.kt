package com.morogoyo.ideavault.data

import com.morogoyo.ideavault.core.storage.SqlEngine
import com.morogoyo.ideavault.core.sync.JsonVaultSnapshot
import com.morogoyo.ideavault.core.sync.SnapshotExporter
import java.io.File

/**
 * Portable backup snapshot built entirely in memory. No plaintext SQLite copy
 * is written to cache or app storage.
 */
class AndroidSnapshotExporter(
    private val engine: SqlEngine,
    private val workDir: File,
) : SnapshotExporter {
    override fun exportBytes(): ByteArray {
        sweep()
        return JsonVaultSnapshot.export(engine)
    }

    override fun importBytes(bytes: ByteArray) {
        sweep()
        if (JsonVaultSnapshot.isJsonSnapshot(bytes)) {
            JsonVaultSnapshot.import(bytes, engine)
        } else {
            error("restore snapshot format is not supported")
        }
    }

    fun sweep() {
        workDir.listFiles()?.forEach { file ->
            file.delete()
        }
    }
}

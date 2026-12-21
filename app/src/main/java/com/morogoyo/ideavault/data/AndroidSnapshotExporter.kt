package com.morogoyo.ideavault.data

import android.database.sqlite.SQLiteDatabase
import com.morogoyo.ideavault.core.storage.LocalSchema
import com.morogoyo.ideavault.core.storage.SqlEngine
import com.morogoyo.ideavault.core.sync.SnapshotExporter
import com.morogoyo.ideavault.core.sync.copyReplica
import java.io.File

/**
 * Portable backup snapshot. SQLCipher VACUUM INTO stays encrypted with the
 * device key, so remote snapshots are exported as a standard SQLite file and
 * then wrapped with the backup data key.
 */
class AndroidSnapshotExporter(
    private val engine: SqlEngine,
    private val cacheDir: File,
) : SnapshotExporter {
    override fun exportBytes(): ByteArray {
        cacheDir.mkdirs()
        val file = File(cacheDir, "backup-snapshot.sqlite")
        if (file.exists()) file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            LocalSchema.v1Statements.forEach { db.execSQL(it) }
            LocalSchema.v2Statements.forEach { db.execSQL(it) }
            LocalSchema.v3Statements.forEach { db.execSQL(it) }
            listOf(
                "ideas",
                "projects",
                "prompts",
                "settings",
                "suggestion_dismissals",
                "attachments",
                "drafts",
            ).forEach { table ->
                engine.query("SELECT * FROM $table").forEach { row ->
                    val columns = row.keys.toList()
                    val placeholders = columns.joinToString(",") { "?" }
                    db.execSQL(
                        "INSERT INTO $table (${columns.joinToString(",")}) VALUES ($placeholders)",
                        columns.map { key -> row[key]?.toString() }.toTypedArray(),
                    )
                }
            }
        } finally {
            db.close()
        }
        return file.readBytes().also { file.delete() }
    }

    override fun importBytes(bytes: ByteArray) {
        cacheDir.mkdirs()
        val file = File(cacheDir, "restore-snapshot.sqlite")
        file.writeBytes(bytes)
        val source = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            copyFromAndroid(source, engine)
        } finally {
            source.close()
            file.delete()
        }
    }

    private fun copyFromAndroid(source: SQLiteDatabase, destination: SqlEngine) {
        val tempEngine = object : SqlEngine {
            override fun execute(sql: String, args: List<Any?>) = Unit
            override fun query(sql: String, args: List<Any?>): List<Map<String, Any?>> {
                val cursor = source.rawQuery(sql, args.map { it?.toString() }.toTypedArray())
                cursor.use { result ->
                    val rows = mutableListOf<Map<String, Any?>>()
                    while (result.moveToNext()) {
                        val row = linkedMapOf<String, Any?>()
                        for (index in 0 until result.columnCount) {
                            row[result.getColumnName(index)] = when (result.getType(index)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> null
                                android.database.Cursor.FIELD_TYPE_INTEGER -> result.getLong(index)
                                android.database.Cursor.FIELD_TYPE_FLOAT -> result.getDouble(index)
                                android.database.Cursor.FIELD_TYPE_BLOB -> result.getBlob(index)
                                else -> result.getString(index)
                            }
                        }
                        rows += row
                    }
                    return rows
                }
            }
            override fun userVersion(): Int = 3
            override fun setUserVersion(version: Int) = Unit
            override fun vacuumInto(destinationPath: String) = Unit
            override fun close() = Unit
            override fun <T> inTransaction(block: () -> T): T = block()
        }
        copyReplica(tempEngine, destination)
    }
}

package com.morogoyo.ideavault.data

import com.morogoyo.ideavault.core.storage.SqlEngine
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

class SqlCipherEngine(
    private val databaseFile: File,
    rawKey: ByteArray,
) : SqlEngine {
    private val passphrase: ByteArray = rawKey.copyOf()
    private var db: SQLiteDatabase = open()

    private fun open(): SQLiteDatabase {
        databaseFile.parentFile?.mkdirs()
        return SQLiteDatabase.openOrCreateDatabase(databaseFile, passphrase, null, null)
    }

    override fun execute(sql: String, args: List<Any?>) {
        if (args.isEmpty()) {
            db.execSQL(sql)
        } else {
            db.execSQL(sql, args.toTypedArray())
        }
    }

    override fun query(sql: String, args: List<Any?>): List<Map<String, Any?>> {
        val cursor = if (args.isEmpty()) {
            db.rawQuery(sql, emptyArray())
        } else {
            db.rawQuery(sql, args.map { it?.toString() }.toTypedArray())
        }
        cursor.use { result ->
            val rows = mutableListOf<Map<String, Any?>>()
            while (result.moveToNext()) {
                val row = linkedMapOf<String, Any?>()
                for (index in 0 until result.columnCount) {
                    val name = result.getColumnName(index)
                    row[name] = when (result.getType(index)) {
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

    override fun userVersion(): Int = db.version

    override fun setUserVersion(version: Int) {
        db.version = version
    }

    override fun vacuumInto(destinationPath: String) {
        val destination = File(destinationPath).canonicalFile
        require(!destination.path.contains('\'')) { "snapshot path must not contain quotes" }
        db.rawExecSQL("VACUUM INTO '${destination.path}'")
    }

    override fun close() {
        db.close()
    }

    override fun <T> inTransaction(block: () -> T): T {
        if (db.inTransaction()) {
            return block()
        }
        db.beginTransaction()
        return try {
            val result = block()
            db.setTransactionSuccessful()
            result
        } finally {
            db.endTransaction()
        }
    }

    fun reopen() {
        close()
        db = open()
    }

    companion object {
        @Volatile
        private var libsLoaded = false

        fun loadLibs() {
            if (!libsLoaded) {
                System.loadLibrary("sqlcipher")
                libsLoaded = true
            }
        }
    }
}

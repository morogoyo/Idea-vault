package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.backup.JsonLite
import com.morogoyo.ideavault.core.storage.SqlEngine

/**
 * In-memory portable snapshot used by the Android exporter so a plaintext
 * SQLite copy never has to sit on disk.
 */
object JsonVaultSnapshot {
    private val tables = listOf(
        "ideas",
        "projects",
        "prompts",
        "settings",
        "suggestion_dismissals",
        "attachments",
        "drafts",
    )

    fun export(engine: SqlEngine): ByteArray = engine.inTransaction {
        val payload = linkedMapOf<String, Any?>(
            "format" to "idea-vault-json-snapshot-v1",
            "tables" to tables.associateWith { table -> engine.query("SELECT * FROM $table") },
        )
        JsonLite.stringify(payload).toByteArray(Charsets.UTF_8)
    }

    fun isJsonSnapshot(bytes: ByteArray): Boolean =
        bytes.isNotEmpty() && bytes[0] == '{'.code.toByte()

    fun import(bytes: ByteArray, destination: SqlEngine) {
        val root = JsonLite.parseObject(bytes.toString(Charsets.UTF_8))
        @Suppress("UNCHECKED_CAST")
        val tableMap = root["tables"] as? Map<String, Any?> ?: error("snapshot tables missing")
        destination.inTransaction {
            tables.forEach { table ->
                destination.execute("DELETE FROM $table")
                val rows = tableMap[table] as? List<*> ?: emptyList<Any>()
                rows.forEach { raw ->
                    @Suppress("UNCHECKED_CAST")
                    val row = raw as Map<String, Any?>
                    val columns = row.keys.toList()
                    val placeholders = columns.joinToString(",") { "?" }
                    destination.execute(
                        "INSERT INTO $table (${columns.joinToString(",")}) VALUES ($placeholders)",
                        columns.map { row[it] },
                    )
                }
            }
        }
    }
}

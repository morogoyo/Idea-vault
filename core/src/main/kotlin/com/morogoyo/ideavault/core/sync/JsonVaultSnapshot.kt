package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.backup.JsonLite
import com.morogoyo.ideavault.core.storage.SqlEngine
import com.morogoyo.ideavault.core.storage.SqlSyncStore
import java.util.Base64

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
            "coveredSequences" to SqlSyncStore(engine).coveredSequences(),
            "tables" to tables.associateWith { table ->
                engine.query("SELECT * FROM $table").map { row -> encodeRow(row) }
            },
        )
        JsonLite.stringify(payload).toByteArray(Charsets.UTF_8)
    }

    fun isJsonSnapshot(bytes: ByteArray): Boolean =
        bytes.isNotEmpty() && bytes[0] == '{'.code.toByte()

    fun coveredSequences(bytes: ByteArray): Map<String, Long> {
        if (!isJsonSnapshot(bytes)) return emptyMap()
        val root = JsonLite.parseObject(bytes.toString(Charsets.UTF_8))
        val raw = root["coveredSequences"] as? Map<*, *> ?: return emptyMap()
        return raw.entries.associate { (key, value) ->
            key.toString() to when (value) {
                is Number -> value.toLong()
                is String -> value.toLongOrNull() ?: 0L
                else -> 0L
            }
        }
    }

    fun referencedBlobs(bytes: ByteArray): List<String> {
        if (!isJsonSnapshot(bytes)) return emptyList()
        val root = JsonLite.parseObject(bytes.toString(Charsets.UTF_8))
        @Suppress("UNCHECKED_CAST")
        val tableMap = root["tables"] as? Map<String, Any?> ?: return emptyList()
        val hashes = linkedSetOf<String>()
        listOf("ideas", "drafts").forEach { table ->
            val rows = tableMap[table] as? List<*> ?: return@forEach
            rows.forEach { raw ->
                val row = raw as? Map<*, *> ?: return@forEach
                listOf("audio_blob", "ink_blob", "ink_preview_blob").forEach { column ->
                    val value = row[column]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                    if (value != null) hashes += value
                }
            }
        }
        val attachments = tableMap["attachments"] as? List<*> ?: emptyList<Any>()
        attachments.forEach { raw ->
            val row = raw as? Map<*, *> ?: return@forEach
            val value = row["blob_hash"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            if (value != null) hashes += value
        }
        return hashes.toList()
    }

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
                    val row = decodeRow(raw as Map<String, Any?>)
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

    private fun encodeRow(row: Map<String, Any?>): Map<String, Any?> =
        row.mapValues { (_, value) ->
            if (value is ByteArray) {
                linkedMapOf("\$b64" to Base64.getEncoder().encodeToString(value))
            } else {
                value
            }
        }

    private fun decodeRow(row: Map<String, Any?>): Map<String, Any?> =
        row.mapValues { (_, value) ->
            val tagged = value as? Map<*, *>
            val encoded = tagged?.get("\$b64") as? String
            if (encoded != null) Base64.getDecoder().decode(encoded) else value
        }
}

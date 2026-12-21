package com.morogoyo.ideavault.core.storage

interface SqlEngine {
    fun execute(sql: String, args: List<Any?> = emptyList())
    fun query(sql: String, args: List<Any?> = emptyList()): List<Map<String, Any?>>
    fun userVersion(): Int
    fun setUserVersion(version: Int)
    fun vacuumInto(destinationPath: String)
    fun close()
    fun <T> inTransaction(block: () -> T): T
}

object FtsQuery {
    fun matchExpression(raw: String): String {
        val tokens = raw.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(separator = " ") { token ->
            "\"${token.replace("\"", "")}\"*"
        }
    }
}

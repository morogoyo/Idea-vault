package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.storage.SnapshotStore
import com.morogoyo.ideavault.core.storage.SqlEngine

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Types

class JdbcSqlEngine(
    private val dbPath: Path,
) : SqlEngine {
    private var connection: Connection = open()

    private fun open(): Connection {
        Class.forName("org.sqlite.JDBC")
        return DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}").also { conn ->
            conn.createStatement().use { statement ->
                statement.execute("PRAGMA foreign_keys = ON")
            }
        }
    }

    override fun execute(sql: String, args: List<Any?>) {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, args)
            statement.execute()
        }
    }

    override fun query(sql: String, args: List<Any?>): List<Map<String, Any?>> {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, args)
            statement.executeQuery().use { result ->
                val rows = mutableListOf<Map<String, Any?>>()
                val meta = result.metaData
                while (result.next()) {
                    val row = linkedMapOf<String, Any?>()
                    for (index in 1..meta.columnCount) {
                        val name = meta.getColumnLabel(index)
                        row[name] = result.getObject(index)
                    }
                    rows += row
                }
                return rows
            }
        }
    }

    override fun userVersion(): Int =
        query("PRAGMA user_version").firstOrNull()?.values?.firstOrNull().let { value ->
            when (value) {
                is Number -> value.toInt()
                is String -> value.toInt()
                else -> 0
            }
        }

    override fun setUserVersion(version: Int) {
        execute("PRAGMA user_version = $version")
    }

    override fun vacuumInto(destinationPath: String) {
        require(!destinationPath.contains('\'')) { "snapshot path must not contain quotes" }
        execute("VACUUM INTO '$destinationPath'")
    }

    override fun close() {
        connection.close()
    }

    override fun <T> inTransaction(block: () -> T): T {
        if (!connection.autoCommit) {
            return block()
        }
        val previous = connection.autoCommit
        connection.autoCommit = false
        return try {
            val result = block()
            connection.commit()
            result
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = previous
        }
    }

    fun reopen() {
        close()
        connection = open()
    }

    private fun bind(statement: java.sql.PreparedStatement, args: List<Any?>) {
        args.forEachIndexed { index, value ->
            val position = index + 1
            when (value) {
                null -> statement.setNull(position, Types.NULL)
                is ByteArray -> statement.setBytes(position, value)
                is Int -> statement.setInt(position, value)
                is Long -> statement.setLong(position, value)
                is Boolean -> statement.setInt(position, if (value) 1 else 0)
                else -> statement.setString(position, value.toString())
            }
        }
    }

    companion object {
        fun temporary(): Pair<JdbcSqlEngine, Path> {
            val dir = Files.createTempDirectory("idea-vault-sqlite")
            val db = dir.resolve("vault.db")
            return JdbcSqlEngine(db) to db
        }
    }
}

class FileSnapshotStore(
    private val engine: JdbcSqlEngine,
    private val dbPath: Path,
) : SnapshotStore {
    override fun vacuumIntoSnapshot(): String {
        val snapshot = dbPath.resolveSibling("pre-migration.snapshot")
        Files.deleteIfExists(snapshot)
        engine.vacuumInto(snapshot.toAbsolutePath().toString())
        return snapshot.toAbsolutePath().toString()
    }

    override fun restore(snapshotPath: String) {
        engine.close()
        Files.copy(
            Path.of(snapshotPath),
            dbPath,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
        engine.reopen()
    }

    override fun deleteSnapshot(snapshotPath: String) {
        Files.deleteIfExists(Path.of(snapshotPath))
    }
}

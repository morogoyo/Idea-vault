package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt

/**
 * Schema version recorded by the local store (`PRAGMA user_version` on SQLite).
 */
object SchemaVersion {
    const val CURRENT: Int = 3
}

data class SchemaDescriptor(
    val version: Int = SchemaVersion.CURRENT,
    val entities: List<String> = listOf(
        "Idea",
        "IdeaRevision",
        "ConflictCopy",
        "Project",
        "Prompt",
        "IdeaLink",
        "Embedding",
        "SyncTarget",
        "SyncState",
        "DeviceSeq",
        "BlobRef",
        "Setting",
    ),
)

interface IdeaStore {
    fun schema(): SchemaDescriptor
    fun upsert(idea: Idea)
    fun get(id: IdeaId): Idea?
    fun listRecent(limit: Int): List<Idea>
    fun delete(id: IdeaId)
}

interface ProjectStore {
    fun upsert(project: Project)
    fun get(id: ProjectId): Project?
    fun listActive(): List<Project>
    fun listAll(): List<Project> = listActive()
}

interface PromptStore {
    fun upsert(prompt: Prompt)
    fun listOpen(limit: Int): List<Prompt>
}

/**
 * Live database files are never sync objects.
 */
object LiveDatabaseFiles {
    val forbiddenSyncNames: Set<String> = setOf(
        "idea-vault.db",
        "idea-vault.db-wal",
        "idea-vault.db-shm",
    )

    fun isForbiddenSyncObject(path: String): Boolean {
        val name = path.substringAfterLast('/')
        val lower = name.lowercase()
        return name in forbiddenSyncNames ||
            lower.endsWith(".db") ||
            lower.endsWith("-wal") ||
            lower.endsWith("-shm") ||
            lower.endsWith(".db-wal") ||
            lower.endsWith(".db-shm") ||
            lower.contains(".db-wal") ||
            lower.contains(".db-shm")
    }
}

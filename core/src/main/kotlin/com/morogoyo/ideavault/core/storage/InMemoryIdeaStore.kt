package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId

class InMemoryIdeaStore : IdeaStore {
    private val ideas = linkedMapOf<IdeaId, Idea>()

    override fun schema(): SchemaDescriptor = SchemaDescriptor(version = SchemaVersion.CURRENT)

    override fun upsert(idea: Idea) {
        ideas[idea.id] = idea
    }

    override fun get(id: IdeaId): Idea? = ideas[id]

    override fun listRecent(limit: Int): List<Idea> {
        require(limit >= 0) { "limit must be >= 0" }
        return ideas.values
            .filter { !it.deleted }
            .sortedByDescending { it.updatedAtEpochMs }
            .take(limit)
    }

    override fun delete(id: IdeaId) {
        val existing = ideas[id] ?: return
        ideas[id] = existing.copy(deleted = true, status = com.morogoyo.ideavault.core.IdeaStatus.TRASHED)
    }
}

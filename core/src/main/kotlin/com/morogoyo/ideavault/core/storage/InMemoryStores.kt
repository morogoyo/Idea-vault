package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.Attachment
import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.ContentHash
import com.morogoyo.ideavault.core.Draft
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.IdeaStatus

class InMemoryIdeaRepository : IdeaRepository {
    private val ideas = linkedMapOf<IdeaId, Idea>()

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

    override fun listIncludingDeleted(): List<Idea> = ideas.values.toList()

    override fun search(query: String, limit: Int): List<Idea> {
        val tokens = FtsQuery.matchExpression(query)
            .split(' ')
            .map { it.removePrefix("\"").removeSuffix("\"*").removeSuffix("\"") }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        return listRecent(Int.MAX_VALUE)
            .filter { idea ->
                val haystack = idea.searchableText().lowercase()
                tokens.all { haystack.contains(it) }
            }
            .take(limit)
    }

    override fun delete(id: IdeaId) {
        val existing = ideas[id] ?: return
        ideas[id] = existing.copy(deleted = true, status = IdeaStatus.TRASHED)
    }

    override fun purge(id: IdeaId) {
        ideas.remove(id)
    }
}

class InMemoryDraftRepository : DraftRepository {
    private val drafts = linkedMapOf<String, Draft>()

    override fun saveDraft(draft: Draft) {
        drafts[draft.id] = draft
    }

    override fun getDraft(id: String): Draft? = drafts[id]

    override fun latestDraft(mode: CaptureMode): Draft? =
        drafts.values.filter { it.mode == mode }.maxByOrNull { it.updatedAtEpochMs }

    override fun listDrafts(): List<Draft> = drafts.values.toList()

    override fun deleteDraft(id: String) {
        drafts.remove(id)
    }
}

class InMemoryAttachmentRepository : AttachmentRepository {
    private val attachments = linkedMapOf<String, Attachment>()

    override fun upsertAttachment(attachment: Attachment) {
        attachments[attachment.id] = attachment
    }

    override fun getAttachment(id: String): Attachment? = attachments[id]

    override fun listAttachments(ideaId: IdeaId): List<Attachment> =
        attachments.values.filter { it.ideaId == ideaId }

    override fun deleteAttachment(id: String) {
        attachments.remove(id)
    }
}

class InMemoryBlobStore : BlobStore {
    private val blobs = linkedMapOf<BlobHash, ByteArray>()

    override fun put(bytes: ByteArray): BlobHash {
        val hash = ContentHash.sha256Hex(bytes)
        blobs[hash] = bytes.copyOf()
        return hash
    }

    override fun get(hash: BlobHash): ByteArray? = blobs[hash]?.copyOf()

    override fun delete(hash: BlobHash) {
        blobs.remove(hash)
    }

    override fun contains(hash: BlobHash): Boolean = hash in blobs
}

class InMemoryTranscriptionQueue : TranscriptionQueue {
    private val items = linkedMapOf<IdeaId, QueuedTranscription>()

    override fun enqueue(ideaId: IdeaId, audio: BlobHash, queuedAtEpochMs: Long) {
        items[ideaId] = QueuedTranscription(ideaId, audio, queuedAtEpochMs, attempts = 0)
    }

    override fun pending(): List<QueuedTranscription> =
        items.values.sortedBy { it.queuedAtEpochMs }

    override fun remove(ideaId: IdeaId) {
        items.remove(ideaId)
    }
}

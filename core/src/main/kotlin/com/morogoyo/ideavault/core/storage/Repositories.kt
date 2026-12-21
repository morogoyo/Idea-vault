package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.Attachment
import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.Draft
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId

interface IdeaRepository {
    fun upsert(idea: Idea)
    fun get(id: IdeaId): Idea?
    fun listRecent(limit: Int = 200): List<Idea>
    fun listIncludingDeleted(): List<Idea>
    fun search(query: String, limit: Int = 200): List<Idea>
    fun delete(id: IdeaId)
    fun purge(id: IdeaId)
}

interface DraftRepository {
    fun saveDraft(draft: Draft)
    fun getDraft(id: String): Draft?
    fun latestDraft(mode: CaptureMode): Draft?
    fun listDrafts(): List<Draft>
    fun deleteDraft(id: String)
}

interface AttachmentRepository {
    fun upsertAttachment(attachment: Attachment)
    fun getAttachment(id: String): Attachment?
    fun listAttachments(ideaId: IdeaId): List<Attachment>
    fun deleteAttachment(id: String)
}

interface BlobStore {
    fun put(bytes: ByteArray): BlobHash
    fun get(hash: BlobHash): ByteArray?
    fun delete(hash: BlobHash)
    fun contains(hash: BlobHash): Boolean
}

interface TranscriptionQueue {
    fun enqueue(ideaId: IdeaId, audio: BlobHash, queuedAtEpochMs: Long)
    fun pending(): List<QueuedTranscription>
    fun remove(ideaId: IdeaId)
}

data class QueuedTranscription(
    val ideaId: IdeaId,
    val audio: BlobHash,
    val queuedAtEpochMs: Long,
    val attempts: Int,
)

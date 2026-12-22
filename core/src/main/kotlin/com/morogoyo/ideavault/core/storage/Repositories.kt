package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.Attachment
import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.Draft
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt

interface IdeaRepository {
    fun upsert(idea: Idea)
    fun get(id: IdeaId): Idea?
    fun listRecent(limit: Int = 200): List<Idea>
    fun listIncludingDeleted(): List<Idea>
    fun search(query: String, limit: Int = 200): List<Idea>
    fun listByProject(projectId: ProjectId?, limit: Int = 200): List<Idea>
    fun countByProject(): Map<ProjectId, Int> =
        listRecent(Int.MAX_VALUE).mapNotNull { it.projectId }.groupingBy { it }.eachCount()
    fun delete(id: IdeaId)
    fun purge(id: IdeaId)
}

interface ProjectRepository {
    fun upsert(project: Project)
    fun get(id: ProjectId): Project?
    fun listActive(): List<Project>
    fun listAll(): List<Project>
}

interface PromptRepository {
    fun upsert(prompt: Prompt)
    fun get(id: String): Prompt?
    fun listAll(): List<Prompt>
    fun listForIdea(ideaId: IdeaId): List<Prompt>
}

interface SuggestionDismissalRepository {
    fun dismiss(ideaId: IdeaId, projectId: ProjectId)
    fun isDismissed(ideaId: IdeaId, projectId: ProjectId): Boolean
    fun dismissedFor(ideaId: IdeaId): Set<ProjectId>
}

interface SettingsRepository {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

object VaultSettingsKeys {
    const val PROMPTS_ENABLED: String = "prompts_enabled"
    const val PROMPTS_SURFACED_DAY: String = "prompts_surfaced_day"
    const val PROMPTS_SURFACED_COUNT: String = "prompts_surfaced_count"
    const val BACKUP_ENCRYPTION_ENABLED: String = "backup_encryption_enabled"
    const val BACKUP_RECOVERY_CONFIRMED: String = "backup_recovery_confirmed"
    const val BACKUP_SETUP_COMPLETE: String = "backup_setup_complete"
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

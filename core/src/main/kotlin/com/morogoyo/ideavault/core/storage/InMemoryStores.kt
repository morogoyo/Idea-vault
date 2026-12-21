package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.Attachment
import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.ContentHash
import com.morogoyo.ideavault.core.Draft
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.IdeaStatus
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt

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

    override fun listByProject(projectId: ProjectId?, limit: Int): List<Idea> {
        require(limit >= 0) { "limit must be >= 0" }
        return listRecent(Int.MAX_VALUE)
            .filter { idea ->
                if (projectId == null) idea.projectId == null else idea.projectId == projectId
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

class InMemoryProjectRepository : ProjectRepository {
    private val projects = linkedMapOf<ProjectId, Project>()

    override fun upsert(project: Project) {
        projects[project.id] = project
    }

    override fun get(id: ProjectId): Project? = projects[id]

    override fun listActive(): List<Project> =
        projects.values.filter { !it.archived }.sortedBy { it.name.lowercase() }

    override fun listAll(): List<Project> =
        projects.values.sortedBy { it.name.lowercase() }
}

class InMemoryPromptRepository : PromptRepository {
    private val prompts = linkedMapOf<String, Prompt>()

    override fun upsert(prompt: Prompt) {
        prompts[prompt.id] = prompt
    }

    override fun get(id: String): Prompt? = prompts[id]

    override fun listAll(): List<Prompt> = prompts.values.toList()

    override fun listForIdea(ideaId: IdeaId): List<Prompt> =
        prompts.values.filter { it.ideaId == ideaId }
}

class InMemorySuggestionDismissalRepository : SuggestionDismissalRepository {
    private val dismissed = linkedMapOf<Pair<String, String>, Unit>()

    override fun dismiss(ideaId: IdeaId, projectId: ProjectId) {
        dismissed[ideaId.value to projectId.value] = Unit
    }

    override fun isDismissed(ideaId: IdeaId, projectId: ProjectId): Boolean =
        (ideaId.value to projectId.value) in dismissed

    override fun dismissedFor(ideaId: IdeaId): Set<ProjectId> =
        dismissed.keys.filter { it.first == ideaId.value }.map { ProjectId(it.second) }.toSet()
}

class InMemorySettingsRepository : SettingsRepository {
    private val values = linkedMapOf<String, String>()

    override fun get(key: String): String? = values[key]

    override fun put(key: String, value: String) {
        values[key] = value
    }
}

package com.morogoyo.ideavault.core.usecase

import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.Clock
import com.morogoyo.ideavault.core.ContentHash
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Draft
import com.morogoyo.ideavault.core.IdGenerator
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.IdeaStatus
import com.morogoyo.ideavault.core.InkCodec
import com.morogoyo.ideavault.core.InkDocument
import com.morogoyo.ideavault.core.TranscriptStatus
import com.morogoyo.ideavault.core.ai.ProviderResult
import com.morogoyo.ideavault.core.ai.SpeechToTextProvider
import com.morogoyo.ideavault.core.capture.EmptyCaptureGuard
import com.morogoyo.ideavault.core.storage.BlobStore
import com.morogoyo.ideavault.core.storage.DraftRepository
import com.morogoyo.ideavault.core.storage.IdeaRepository
import com.morogoyo.ideavault.core.storage.TranscriptionQueue

sealed class SaveResult {
    data class Saved(val idea: Idea) : SaveResult()
    data object DiscardedEmpty : SaveResult()
}

class CreateIdeaUseCase(
    private val ideas: IdeaRepository,
    private val blobs: BlobStore,
    private val queue: TranscriptionQueue,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val deviceId: DeviceId,
) {
    fun captureText(text: String, draftId: String? = null, drafts: DraftRepository? = null): SaveResult {
        if (!EmptyCaptureGuard.shouldSaveText(text)) {
            draftId?.let { drafts?.deleteDraft(it) }
            return SaveResult.DiscardedEmpty
        }
        val now = clock.nowEpochMs()
        val idea = Idea(
            id = IdeaId(ids.nextId()),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            mode = CaptureMode.TEXT,
            typedText = text.trim(),
            deviceId = deviceId,
        )
        ideas.upsert(idea)
        draftId?.let { drafts?.deleteDraft(it) }
        return SaveResult.Saved(idea)
    }

    fun captureInk(
        document: InkDocument,
        previewPng: ByteArray?,
        draftId: String? = null,
        drafts: DraftRepository? = null,
    ): SaveResult {
        if (!EmptyCaptureGuard.shouldSaveInk(document)) {
            draftId?.let { drafts?.deleteDraft(it) }
            return SaveResult.DiscardedEmpty
        }
        val inkBytes = InkCodec.encode(document).toByteArray(Charsets.UTF_8)
        val inkHash = blobs.put(inkBytes)
        val previewHash = previewPng?.takeIf { it.isNotEmpty() }?.let { blobs.put(it) }
        val now = clock.nowEpochMs()
        val idea = Idea(
            id = IdeaId(ids.nextId()),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            mode = CaptureMode.STYLUS,
            inkBlob = inkHash,
            inkPreviewBlob = previewHash,
            deviceId = deviceId,
        )
        ideas.upsert(idea)
        draftId?.let { drafts?.deleteDraft(it) }
        return SaveResult.Saved(idea)
    }

    fun captureVoice(
        audioBytes: ByteArray,
        draftId: String? = null,
        drafts: DraftRepository? = null,
    ): SaveResult {
        if (!EmptyCaptureGuard.shouldSaveVoice(audioBytes)) {
            draftId?.let { drafts?.deleteDraft(it) }
            return SaveResult.DiscardedEmpty
        }
        val audioHash = blobs.put(audioBytes)
        val now = clock.nowEpochMs()
        val idea = Idea(
            id = IdeaId(ids.nextId()),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            mode = CaptureMode.VOICE,
            transcriptStatus = TranscriptStatus.QUEUED,
            audioBlob = audioHash,
            deviceId = deviceId,
        )
        ideas.upsert(idea)
        queue.enqueue(idea.id, audioHash, now)
        draftId?.let { drafts?.deleteDraft(it) }
        return SaveResult.Saved(idea)
    }
}

class EditIdeaUseCase(
    private val ideas: IdeaRepository,
    private val clock: Clock,
) {
    fun editText(id: IdeaId, typedText: String): Idea? {
        val existing = ideas.get(id) ?: return null
        val updated = existing.copy(
            typedText = typedText,
            updatedAtEpochMs = maxOf(clock.nowEpochMs(), existing.createdAtEpochMs),
            revision = existing.revision + 1,
            parentRevision = existing.revision,
        )
        ideas.upsert(updated)
        return updated
    }
}

class DeleteIdeaUseCase(
    private val ideas: IdeaRepository,
    private val clock: Clock,
    private val blobs: BlobStore? = null,
    private val drafts: DraftRepository? = null,
) {
    fun delete(id: IdeaId): Idea? {
        val existing = ideas.get(id) ?: return null
        val trashed = existing.copy(
            deleted = true,
            status = IdeaStatus.TRASHED,
            updatedAtEpochMs = maxOf(clock.nowEpochMs(), existing.createdAtEpochMs),
            revision = existing.revision + 1,
            parentRevision = existing.revision,
        )
        ideas.upsert(trashed)
        return trashed
    }

    fun purge(id: IdeaId): Idea? {
        val existing = ideas.get(id) ?: ideas.listIncludingDeleted().firstOrNull { it.id == id } ?: return null
        ideas.purge(id)
        pruneUnreferenced(existing.audioBlob)
        pruneUnreferenced(existing.inkBlob)
        pruneUnreferenced(existing.inkPreviewBlob)
        return existing
    }

    private fun pruneUnreferenced(hash: com.morogoyo.ideavault.core.BlobHash?) {
        if (hash == null || blobs == null) return
        val stillUsedByIdea = ideas.listIncludingDeleted().any { idea ->
            idea.audioBlob == hash || idea.inkBlob == hash || idea.inkPreviewBlob == hash
        }
        val stillUsedByDraft = drafts?.listDrafts()?.any { it.audioBlob == hash } == true
        if (!stillUsedByIdea && !stillUsedByDraft) {
            blobs.delete(hash)
        }
    }
}

class ListIdeasUseCase(
    private val ideas: IdeaRepository,
) {
    fun list(limit: Int = 200): List<Idea> = ideas.listRecent(limit)
}

class SearchIdeasUseCase(
    private val ideas: IdeaRepository,
) {
    fun search(query: String, limit: Int = 200): List<Idea> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) ideas.listRecent(limit) else ideas.search(trimmed, limit)
    }
}

class DraftUseCases(
    private val drafts: DraftRepository,
    private val blobs: BlobStore,
    private val clock: Clock,
) {
    fun autosaveText(id: String, text: String): Draft {
        val draft = Draft(
            id = id,
            mode = CaptureMode.TEXT,
            typedText = text,
            updatedAtEpochMs = clock.nowEpochMs(),
        )
        drafts.saveDraft(draft)
        return draft
    }

    fun autosaveInk(id: String, document: InkDocument): Draft {
        val draft = Draft(
            id = id,
            mode = CaptureMode.STYLUS,
            inkPayload = InkCodec.encode(document),
            updatedAtEpochMs = clock.nowEpochMs(),
        )
        drafts.saveDraft(draft)
        return draft
    }

    fun autosaveVoice(id: String, audioBytes: ByteArray): Draft {
        val hash = if (audioBytes.isEmpty()) null else blobs.put(audioBytes)
        val draft = Draft(
            id = id,
            mode = CaptureMode.VOICE,
            audioBlob = hash,
            updatedAtEpochMs = clock.nowEpochMs(),
        )
        drafts.saveDraft(draft)
        return draft
    }

    fun recover(mode: CaptureMode): Draft? = drafts.latestDraft(mode)?.takeIf { it.hasRecoverableContent() }

    fun recoverInk(draft: Draft): InkDocument = InkCodec.decode(draft.inkPayload)

    fun recoverAudio(draft: Draft): ByteArray? = draft.audioBlob?.let { blobs.get(it) }

    fun discard(id: String) {
        drafts.deleteDraft(id)
    }
}

class TranscribeQueuedUseCase(
    private val ideas: IdeaRepository,
    private val blobs: BlobStore,
    private val queue: TranscriptionQueue,
    private val speech: SpeechToTextProvider,
    private val clock: Clock,
) {
    suspend fun processPending(): List<Idea> {
        val updated = mutableListOf<Idea>()
        queue.pending().forEach { item ->
            val idea = ideas.get(item.ideaId) ?: run {
                queue.remove(item.ideaId)
                return@forEach
            }
            val audio = blobs.get(item.audio)
            if (audio == null) {
                val failed = idea.copy(
                    transcriptStatus = TranscriptStatus.FAILED,
                    updatedAtEpochMs = maxOf(clock.nowEpochMs(), idea.createdAtEpochMs),
                )
                ideas.upsert(failed)
                updated += failed
                return@forEach
            }
            when (val result = speech.transcribe(audio)) {
                is ProviderResult.Available -> {
                    val text = result.value.trim()
                    val status = if (text.isEmpty()) TranscriptStatus.NO_SPEECH else TranscriptStatus.READY
                    val ready = idea.copy(
                        transcript = text,
                        transcriptStatus = status,
                        updatedAtEpochMs = maxOf(clock.nowEpochMs(), idea.createdAtEpochMs),
                    )
                    ideas.upsert(ready)
                    queue.remove(item.ideaId)
                    updated += ready
                }
                is ProviderResult.Unavailable -> {
                    val queued = idea.copy(
                        transcriptStatus = TranscriptStatus.QUEUED,
                        updatedAtEpochMs = maxOf(clock.nowEpochMs(), idea.createdAtEpochMs),
                    )
                    ideas.upsert(queued)
                    updated += queued
                }
            }
        }
        return updated
    }
}

class ApplyOcrIfAvailableUseCase(
    private val ideas: IdeaRepository,
    private val blobs: BlobStore,
    private val ocr: com.morogoyo.ideavault.core.ai.HandwritingOcrProvider,
    private val clock: Clock,
) {
    suspend fun apply(id: IdeaId): Idea? {
        val idea = ideas.get(id) ?: return null
        val ink = idea.inkBlob?.let { blobs.get(it) } ?: return idea
        return when (val result = ocr.recognize(ink)) {
            is ProviderResult.Available -> {
                val updated = idea.copy(
                    ocrText = result.value,
                    updatedAtEpochMs = maxOf(clock.nowEpochMs(), idea.createdAtEpochMs),
                )
                ideas.upsert(updated)
                updated
            }
            is ProviderResult.Unavailable -> idea
        }
    }
}

fun blobHashOf(bytes: ByteArray): BlobHash = ContentHash.sha256Hex(bytes)

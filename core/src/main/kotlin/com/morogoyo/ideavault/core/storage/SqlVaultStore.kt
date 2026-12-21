package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.Attachment
import com.morogoyo.ideavault.core.AttachmentKind
import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Draft
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.IdeaStatus
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.TranscriptStatus

class SqlVaultStore(
    private val engine: SqlEngine,
) : IdeaRepository, DraftRepository, AttachmentRepository, TranscriptionQueue {

    override fun upsert(idea: Idea) {
        engine.inTransaction {
            upsertLocked(idea)
        }
    }

    private fun upsertLocked(idea: Idea) {
        engine.execute(
            """
            INSERT INTO ideas (
              id, created_at, updated_at, mode, title, typed_text, transcript, ocr_text,
              transcript_status, audio_blob, ink_blob, ink_preview_blob, project_id, priority,
              status, deleted, revision, parent_revision, device_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
              created_at = excluded.created_at,
              updated_at = excluded.updated_at,
              mode = excluded.mode,
              title = excluded.title,
              typed_text = excluded.typed_text,
              transcript = excluded.transcript,
              ocr_text = excluded.ocr_text,
              transcript_status = excluded.transcript_status,
              audio_blob = excluded.audio_blob,
              ink_blob = excluded.ink_blob,
              ink_preview_blob = excluded.ink_preview_blob,
              project_id = excluded.project_id,
              priority = excluded.priority,
              status = excluded.status,
              deleted = excluded.deleted,
              revision = excluded.revision,
              parent_revision = excluded.parent_revision,
              device_id = excluded.device_id
            """.trimIndent(),
            listOf(
                idea.id.value,
                idea.createdAtEpochMs,
                idea.updatedAtEpochMs,
                idea.mode.name,
                idea.title,
                idea.typedText,
                idea.transcript,
                idea.ocrText,
                idea.transcriptStatus.name,
                idea.audioBlob?.sha256,
                idea.inkBlob?.sha256,
                idea.inkPreviewBlob?.sha256,
                idea.projectId?.value,
                idea.priority,
                idea.status.name,
                if (idea.deleted) 1 else 0,
                idea.revision,
                idea.parentRevision,
                idea.deviceId.value,
            ),
        )
        engine.execute("DELETE FROM ideas_fts WHERE idea_id = ?", listOf(idea.id.value))
        if (!idea.deleted) {
            engine.execute(
                "INSERT INTO ideas_fts (idea_id, title, body, transcript, ocr) VALUES (?, ?, ?, ?, ?)",
                listOf(idea.id.value, idea.title, idea.typedText, idea.transcript, idea.ocrText),
            )
        }
    }

    override fun get(id: IdeaId): Idea? =
        engine.query("SELECT * FROM ideas WHERE id = ?", listOf(id.value)).firstOrNull()?.toIdea()

    override fun listRecent(limit: Int): List<Idea> {
        require(limit >= 0) { "limit must be >= 0" }
        return engine.query(
            "SELECT * FROM ideas WHERE deleted = 0 ORDER BY updated_at DESC LIMIT ?",
            listOf(limit),
        ).map { it.toIdea() }
    }

    override fun listIncludingDeleted(): List<Idea> =
        engine.query("SELECT * FROM ideas ORDER BY updated_at DESC").map { it.toIdea() }

    override fun listByProject(projectId: ProjectId?, limit: Int): List<Idea> {
        require(limit >= 0) { "limit must be >= 0" }
        return if (projectId == null) {
            engine.query(
                "SELECT * FROM ideas WHERE deleted = 0 AND (project_id IS NULL OR project_id = '') ORDER BY updated_at DESC LIMIT ?",
                listOf(limit),
            ).map { it.toIdea() }
        } else {
            engine.query(
                "SELECT * FROM ideas WHERE deleted = 0 AND project_id = ? ORDER BY updated_at DESC LIMIT ?",
                listOf(projectId.value, limit),
            ).map { it.toIdea() }
        }
    }

    override fun countByProject(): Map<ProjectId, Int> =
        engine.query(
            """
            SELECT project_id, COUNT(*) AS idea_count
            FROM ideas
            WHERE deleted = 0 AND project_id IS NOT NULL AND project_id != ''
            GROUP BY project_id
            """.trimIndent(),
        ).associate { row ->
            ProjectId(row["project_id"].toString()) to ((row["idea_count"] as? Number)?.toInt() ?: 0)
        }

    override fun search(query: String, limit: Int): List<Idea> {
        require(limit >= 0) { "limit must be >= 0" }
        val match = FtsQuery.matchExpression(query)
        if (match.isEmpty()) return emptyList()
        return engine.query(
            """
            SELECT ideas.* FROM ideas_fts
            JOIN ideas ON ideas.id = ideas_fts.idea_id
            WHERE ideas_fts MATCH ? AND ideas.deleted = 0
            ORDER BY rank
            LIMIT ?
            """.trimIndent(),
            listOf(match, limit),
        ).map { it.toIdea() }
    }

    override fun delete(id: IdeaId) {
        val existing = get(id) ?: return
        upsert(
            existing.copy(
                deleted = true,
                status = IdeaStatus.TRASHED,
            ),
        )
    }

    override fun purge(id: IdeaId) {
        engine.inTransaction {
            engine.execute("DELETE FROM ideas_fts WHERE idea_id = ?", listOf(id.value))
            engine.execute("DELETE FROM ideas WHERE id = ?", listOf(id.value))
        }
    }

    override fun saveDraft(draft: Draft) {
        engine.execute(
            """
            INSERT INTO drafts (id, mode, typed_text, ink_payload, audio_blob, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
              mode = excluded.mode,
              typed_text = excluded.typed_text,
              ink_payload = excluded.ink_payload,
              audio_blob = excluded.audio_blob,
              updated_at = excluded.updated_at
            """.trimIndent(),
            listOf(
                draft.id,
                draft.mode.name,
                draft.typedText,
                draft.inkPayload,
                draft.audioBlob?.sha256,
                draft.updatedAtEpochMs,
            ),
        )
    }

    override fun getDraft(id: String): Draft? =
        engine.query("SELECT * FROM drafts WHERE id = ?", listOf(id)).firstOrNull()?.toDraft()

    override fun latestDraft(mode: CaptureMode): Draft? =
        engine.query(
            "SELECT * FROM drafts WHERE mode = ? ORDER BY updated_at DESC LIMIT 1",
            listOf(mode.name),
        ).firstOrNull()?.toDraft()

    override fun listDrafts(): List<Draft> =
        engine.query("SELECT * FROM drafts ORDER BY updated_at DESC").map { it.toDraft() }

    override fun deleteDraft(id: String) {
        engine.execute("DELETE FROM drafts WHERE id = ?", listOf(id))
    }

    override fun upsertAttachment(attachment: Attachment) {
        engine.execute(
            """
            INSERT INTO attachments (id, idea_id, kind, blob_hash, mime_type, byte_size, wrapped_key, pending)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
              idea_id = excluded.idea_id,
              kind = excluded.kind,
              blob_hash = excluded.blob_hash,
              mime_type = excluded.mime_type,
              byte_size = excluded.byte_size,
              wrapped_key = excluded.wrapped_key,
              pending = excluded.pending
            """.trimIndent(),
            listOf(
                attachment.id,
                attachment.ideaId?.value,
                attachment.kind.name,
                attachment.blob.sha256,
                attachment.mimeType,
                attachment.byteSize,
                attachment.wrappedKey,
                if (attachment.pending) 1 else 0,
            ),
        )
    }

    override fun getAttachment(id: String): Attachment? =
        engine.query("SELECT * FROM attachments WHERE id = ?", listOf(id)).firstOrNull()?.toAttachment()

    override fun listAttachments(ideaId: IdeaId): List<Attachment> =
        engine.query("SELECT * FROM attachments WHERE idea_id = ?", listOf(ideaId.value)).map { it.toAttachment() }

    override fun deleteAttachment(id: String) {
        engine.execute("DELETE FROM attachments WHERE id = ?", listOf(id))
    }

    override fun enqueue(ideaId: IdeaId, audio: BlobHash, queuedAtEpochMs: Long) {
        engine.execute(
            """
            INSERT INTO transcription_queue (idea_id, audio_blob, queued_at, attempts)
            VALUES (?, ?, ?, 0)
            ON CONFLICT(idea_id) DO UPDATE SET
              audio_blob = excluded.audio_blob,
              queued_at = excluded.queued_at
            """.trimIndent(),
            listOf(ideaId.value, audio.sha256, queuedAtEpochMs),
        )
    }

    override fun pending(): List<QueuedTranscription> =
        engine.query("SELECT * FROM transcription_queue ORDER BY queued_at ASC").map { row ->
            QueuedTranscription(
                ideaId = IdeaId(row.string("idea_id")),
                audio = BlobHash(row.string("audio_blob")),
                queuedAtEpochMs = row.long("queued_at"),
                attempts = row.long("attempts").toInt(),
            )
        }

    override fun remove(ideaId: IdeaId) {
        engine.execute("DELETE FROM transcription_queue WHERE idea_id = ?", listOf(ideaId.value))
    }

    private fun Map<String, Any?>.toIdea(): Idea = Idea(
        id = IdeaId(string("id")),
        createdAtEpochMs = long("created_at"),
        updatedAtEpochMs = long("updated_at"),
        mode = CaptureMode.valueOf(string("mode")),
        title = string("title"),
        typedText = string("typed_text"),
        transcript = string("transcript"),
        ocrText = string("ocr_text"),
        transcriptStatus = TranscriptStatus.valueOf(string("transcript_status")),
        audioBlob = optionalHash("audio_blob"),
        inkBlob = optionalHash("ink_blob"),
        inkPreviewBlob = optionalHash("ink_preview_blob"),
        projectId = optionalString("project_id")?.let { ProjectId(it) },
        priority = optionalLong("priority")?.toInt(),
        status = IdeaStatus.valueOf(string("status")),
        deleted = long("deleted") != 0L,
        revision = long("revision"),
        parentRevision = optionalLong("parent_revision"),
        deviceId = DeviceId(string("device_id")),
    )

    private fun Map<String, Any?>.toDraft(): Draft = Draft(
        id = string("id"),
        mode = CaptureMode.valueOf(string("mode")),
        typedText = string("typed_text"),
        inkPayload = string("ink_payload"),
        audioBlob = optionalHash("audio_blob"),
        updatedAtEpochMs = long("updated_at"),
    )

    private fun Map<String, Any?>.toAttachment(): Attachment = Attachment(
        id = string("id"),
        ideaId = optionalString("idea_id")?.let { IdeaId(it) },
        kind = AttachmentKind.valueOf(string("kind")),
        blob = BlobHash(string("blob_hash")),
        mimeType = string("mime_type"),
        byteSize = long("byte_size"),
        wrappedKey = bytes("wrapped_key"),
        pending = long("pending") != 0L,
    )
}

private fun Map<String, Any?>.string(key: String): String = this[key]?.toString().orEmpty()

private fun Map<String, Any?>.optionalString(key: String): String? =
    this[key]?.toString()?.takeIf { it.isNotEmpty() }

private fun Map<String, Any?>.long(key: String): Long = when (val value = this[key]) {
    is Number -> value.toLong()
    is String -> value.toLong()
    else -> 0L
}

private fun Map<String, Any?>.optionalLong(key: String): Long? = when (val value = this[key]) {
    null -> null
    is Number -> value.toLong()
    is String -> value.toLongOrNull()
    else -> null
}

private fun Map<String, Any?>.optionalHash(key: String): BlobHash? =
    optionalString(key)?.let { BlobHash(it) }

private fun Map<String, Any?>.bytes(key: String): ByteArray = when (val value = this[key]) {
    is ByteArray -> value
    is String -> value.toByteArray()
    else -> ByteArray(0)
}

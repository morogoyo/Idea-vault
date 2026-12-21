package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.IdeaStatus
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt
import com.morogoyo.ideavault.core.PromptState
import com.morogoyo.ideavault.core.PromptType
import com.morogoyo.ideavault.core.TranscriptStatus
import com.morogoyo.ideavault.core.backup.JsonLite
import com.morogoyo.ideavault.core.backup.jsonBoolean
import com.morogoyo.ideavault.core.backup.jsonList
import com.morogoyo.ideavault.core.backup.jsonLong
import com.morogoyo.ideavault.core.backup.jsonLongOrNull
import com.morogoyo.ideavault.core.backup.jsonObject
import com.morogoyo.ideavault.core.backup.jsonString
import com.morogoyo.ideavault.core.backup.jsonStringOrNull

enum class ChangeKind {
    IDEA_UPSERT,
    IDEA_TOMBSTONE,
    PROJECT_UPSERT,
    PROMPT_UPSERT,
}

data class ChangeRecord(
    val sequence: Long,
    val deviceId: DeviceId,
    val parentRevision: Long?,
    val kind: ChangeKind,
    val idea: Idea? = null,
    val project: Project? = null,
    val prompt: Prompt? = null,
    val blobHashes: List<String> = emptyList(),
) {
    init {
        require(sequence >= 1) { "sequence must be >= 1" }
    }

    fun referencedBlobs(): List<String> {
        val fromIdea = listOfNotNull(
            idea?.audioBlob?.sha256,
            idea?.inkBlob?.sha256,
            idea?.inkPreviewBlob?.sha256,
        )
        return (blobHashes + fromIdea).distinct()
    }
}

object ChangeCodec {
    fun encode(record: ChangeRecord): ByteArray = JsonLite.stringify(toMap(record)).toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): ChangeRecord {
        val root = JsonLite.parseObject(bytes.toString(Charsets.UTF_8))
        val kind = ChangeKind.valueOf(root.jsonString("kind"))
        return ChangeRecord(
            sequence = root.jsonLong("sequence"),
            deviceId = DeviceId(root.jsonString("deviceId")),
            parentRevision = root.jsonLongOrNull("parentRevision"),
            kind = kind,
            idea = root.jsonObject("idea")?.toIdea(),
            project = root.jsonObject("project")?.toProject(),
            prompt = root.jsonObject("prompt")?.toPrompt(),
            blobHashes = root.jsonList("blobHashes").map { it.toString() },
        )
    }

    private fun toMap(record: ChangeRecord): Map<String, Any?> = linkedMapOf(
        "sequence" to record.sequence,
        "deviceId" to record.deviceId.value,
        "parentRevision" to record.parentRevision,
        "kind" to record.kind.name,
        "idea" to record.idea?.toMap(),
        "project" to record.project?.toMap(),
        "prompt" to record.prompt?.toMap(),
        "blobHashes" to record.referencedBlobs(),
    )

    private fun Idea.toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id.value,
        "createdAtEpochMs" to createdAtEpochMs,
        "updatedAtEpochMs" to updatedAtEpochMs,
        "mode" to mode.name,
        "title" to title,
        "typedText" to typedText,
        "transcript" to transcript,
        "ocrText" to ocrText,
        "transcriptStatus" to transcriptStatus.name,
        "audioBlob" to audioBlob?.sha256,
        "inkBlob" to inkBlob?.sha256,
        "inkPreviewBlob" to inkPreviewBlob?.sha256,
        "projectId" to projectId?.value,
        "priority" to priority,
        "status" to status.name,
        "deleted" to deleted,
        "revision" to revision,
        "parentRevision" to parentRevision,
        "deviceId" to deviceId.value,
    )

    private fun Map<String, Any?>.toIdea(): Idea = Idea(
        id = IdeaId(jsonString("id")),
        createdAtEpochMs = jsonLong("createdAtEpochMs"),
        updatedAtEpochMs = jsonLong("updatedAtEpochMs").coerceAtLeast(jsonLong("createdAtEpochMs")),
        mode = CaptureMode.valueOf(jsonString("mode")),
        title = jsonString("title"),
        typedText = jsonString("typedText"),
        transcript = jsonString("transcript"),
        ocrText = jsonString("ocrText"),
        transcriptStatus = TranscriptStatus.valueOf(jsonString("transcriptStatus").ifBlank { "NONE" }),
        audioBlob = jsonStringOrNull("audioBlob")?.let { BlobHash(it) },
        inkBlob = jsonStringOrNull("inkBlob")?.let { BlobHash(it) },
        inkPreviewBlob = jsonStringOrNull("inkPreviewBlob")?.let { BlobHash(it) },
        projectId = jsonStringOrNull("projectId")?.let { ProjectId(it) },
        priority = jsonLongOrNull("priority")?.toInt(),
        status = IdeaStatus.valueOf(jsonString("status").ifBlank { "ACTIVE" }),
        deleted = jsonBoolean("deleted"),
        revision = jsonLong("revision").coerceAtLeast(1),
        parentRevision = jsonLongOrNull("parentRevision"),
        deviceId = DeviceId(jsonString("deviceId")),
    )

    private fun Project.toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id.value,
        "name" to name,
        "archived" to archived,
        "createdAtEpochMs" to createdAtEpochMs,
        "updatedAtEpochMs" to updatedAtEpochMs,
    )

    private fun Map<String, Any?>.toProject(): Project = Project(
        id = ProjectId(jsonString("id")),
        name = jsonString("name"),
        archived = jsonBoolean("archived"),
        createdAtEpochMs = jsonLong("createdAtEpochMs"),
        updatedAtEpochMs = jsonLong("updatedAtEpochMs").coerceAtLeast(jsonLong("createdAtEpochMs")),
    )

    private fun Prompt.toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "ideaId" to ideaId.value,
        "type" to type.name,
        "question" to question,
        "state" to state.name,
        "snoozeUntilEpochMs" to snoozeUntilEpochMs,
        "answer" to answer,
        "shownCount" to shownCount,
        "lastShownAtEpochMs" to lastShownAtEpochMs,
        "createdAtEpochMs" to createdAtEpochMs,
    )

    private fun Map<String, Any?>.toPrompt(): Prompt = Prompt(
        id = jsonString("id"),
        ideaId = IdeaId(jsonString("ideaId")),
        type = PromptType.valueOf(jsonString("type")),
        question = jsonString("question"),
        state = PromptState.valueOf(jsonString("state").ifBlank { "OPEN" }),
        snoozeUntilEpochMs = jsonLongOrNull("snoozeUntilEpochMs"),
        answer = jsonStringOrNull("answer"),
        shownCount = jsonLong("shownCount").toInt(),
        lastShownAtEpochMs = jsonLongOrNull("lastShownAtEpochMs"),
        createdAtEpochMs = jsonLong("createdAtEpochMs"),
    )
}

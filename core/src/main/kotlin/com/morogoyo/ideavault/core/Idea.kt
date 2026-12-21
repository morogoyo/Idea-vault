package com.morogoyo.ideavault.core

enum class CaptureMode {
    TEXT,
    STYLUS,
    VOICE,
}

enum class IdeaStatus {
    ACTIVE,
    ARCHIVED,
    TRASHED,
}

enum class TranscriptStatus {
    NONE,
    QUEUED,
    RUNNING,
    READY,
    UNAVAILABLE,
    FAILED,
    NO_SPEECH,
}

data class Idea(
    val id: IdeaId,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val mode: CaptureMode,
    val title: String = "",
    val typedText: String = "",
    val transcript: String = "",
    val ocrText: String = "",
    val transcriptStatus: TranscriptStatus = TranscriptStatus.NONE,
    val audioBlob: BlobHash? = null,
    val inkBlob: BlobHash? = null,
    val inkPreviewBlob: BlobHash? = null,
    val projectId: ProjectId? = null,
    val priority: Int? = null,
    val status: IdeaStatus = IdeaStatus.ACTIVE,
    val deleted: Boolean = false,
    val revision: Long = 1,
    val parentRevision: Long? = null,
    val deviceId: DeviceId,
) {
    init {
        require(createdAtEpochMs >= 0) { "createdAtEpochMs must be >= 0" }
        require(updatedAtEpochMs >= createdAtEpochMs) { "updatedAtEpochMs must be >= createdAtEpochMs" }
        require(revision >= 1) { "revision must be >= 1" }
        require(priority == null || priority in 0..3) { "priority must be in 0..3 when set" }
    }

    fun searchableText(): String =
        listOf(title, typedText, transcript, ocrText)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(separator = "\n")

    fun snippet(): String {
        val text = searchableText().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return when {
            text.isNotBlank() -> text
            mode == CaptureMode.STYLUS -> "Handwritten note"
            mode == CaptureMode.VOICE -> "Voice idea"
            else -> "Idea"
        }
    }

    fun isEmptyCapture(): Boolean =
        title.isBlank() &&
            typedText.isBlank() &&
            transcript.isBlank() &&
            ocrText.isBlank() &&
            audioBlob == null &&
            inkBlob == null
}

data class IdeaRevision(
    val ideaId: IdeaId,
    val revision: Long,
    val parentRevision: Long?,
    val deviceId: DeviceId,
    val snapshot: Idea,
)

data class ConflictCopy(
    val ideaId: IdeaId,
    val losingRevision: IdeaRevision,
    val winningRevision: Long,
)

data class IdeaLink(
    val from: IdeaId,
    val to: IdeaId,
    val kind: Kind,
) {
    enum class Kind { LINK, BUILD_ON, MERGED_FROM }
}

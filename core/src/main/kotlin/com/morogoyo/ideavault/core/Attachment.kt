package com.morogoyo.ideavault.core

enum class AttachmentKind {
    AUDIO,
    INK_STROKES,
    INK_PREVIEW,
}

data class Attachment(
    val id: String,
    val ideaId: IdeaId?,
    val kind: AttachmentKind,
    val blob: BlobHash,
    val mimeType: String,
    val byteSize: Long,
    val wrappedKey: ByteArray,
    val pending: Boolean = false,
) {
    init {
        require(id.isNotBlank()) { "Attachment id must not be blank" }
        require(mimeType.isNotBlank()) { "mimeType must not be blank" }
        require(byteSize >= 0) { "byteSize must be >= 0" }
        require(wrappedKey.isNotEmpty()) { "wrappedKey must not be empty" }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Attachment) return false
        return id == other.id &&
            ideaId == other.ideaId &&
            kind == other.kind &&
            blob == other.blob &&
            mimeType == other.mimeType &&
            byteSize == other.byteSize &&
            wrappedKey.contentEquals(other.wrappedKey) &&
            pending == other.pending
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + (ideaId?.hashCode() ?: 0)
        result = 31 * result + kind.hashCode()
        result = 31 * result + blob.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + byteSize.hashCode()
        result = 31 * result + wrappedKey.contentHashCode()
        result = 31 * result + pending.hashCode()
        return result
    }
}

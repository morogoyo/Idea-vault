package com.morogoyo.ideavault.core

data class Draft(
    val id: String,
    val mode: CaptureMode,
    val typedText: String = "",
    val inkPayload: String = "",
    val audioBlob: BlobHash? = null,
    val updatedAtEpochMs: Long,
) {
    init {
        require(id.isNotBlank()) { "Draft id must not be blank" }
        require(updatedAtEpochMs >= 0) { "updatedAtEpochMs must be >= 0" }
    }

    fun hasRecoverableContent(): Boolean =
        typedText.isNotBlank() || inkPayload.isNotBlank() || audioBlob != null
}

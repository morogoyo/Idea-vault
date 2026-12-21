package com.morogoyo.ideavault.core.capture

import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.InkDocument

enum class MicAccess {
    GRANTED,
    DENIED,
    NOT_REQUESTED,
}

/**
 * Empty-capture guard (E-01). Nothing is saved when a capture has no text,
 * strokes, or audio.
 */
object EmptyCaptureGuard {
    fun shouldSaveText(text: String): Boolean = text.isNotBlank()

    fun shouldSaveInk(document: InkDocument): Boolean = !document.isEmpty()

    fun shouldSaveVoice(audioBytes: ByteArray): Boolean = audioBytes.isNotEmpty()

    fun shouldSave(
        mode: CaptureMode,
        typedText: String = "",
        ink: InkDocument = InkDocument(),
        audioBytes: ByteArray = ByteArray(0),
    ): Boolean = when (mode) {
        CaptureMode.TEXT -> shouldSaveText(typedText)
        CaptureMode.STYLUS -> shouldSaveInk(ink)
        CaptureMode.VOICE -> shouldSaveVoice(audioBytes)
    }
}

/**
 * Microphone denial (E-05) never blocks typing or ink capture.
 */
object CaptureModeAvailability {
    fun isAvailable(mode: CaptureMode, micAccess: MicAccess): Boolean = when (mode) {
        CaptureMode.TEXT, CaptureMode.STYLUS -> true
        CaptureMode.VOICE -> micAccess == MicAccess.GRANTED
    }

    fun fallbackModes(micAccess: MicAccess): List<CaptureMode> =
        CaptureMode.entries.filter { isAvailable(it, micAccess) }
}

/**
 * Explicit Discard / Cancel must not create an idea. Text Close may still save
 * non-empty text, matching REQ-IV-04.
 */
object CaptureClosePolicy {
    fun savesOnClose(mode: com.morogoyo.ideavault.core.CaptureMode, explicitDiscard: Boolean): Boolean {
        if (explicitDiscard) return false
        return mode == com.morogoyo.ideavault.core.CaptureMode.TEXT
    }
}

object LowStoragePolicy {
    const val WARNING_BYTES: Long = 50L * 1024L * 1024L

    fun shouldWarn(usableBytes: Long): Boolean = usableBytes in 0 until WARNING_BYTES

    fun mayDeleteExistingIdeasAutomatically(): Boolean = false
}

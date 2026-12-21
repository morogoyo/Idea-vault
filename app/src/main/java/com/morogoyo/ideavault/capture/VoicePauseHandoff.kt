package com.morogoyo.ideavault.capture

/**
 * Models the synchronous pause handoff: stop recording, keep bytes, and clear
 * the active handle so destroy cannot cancel or delete the capture.
 */
class VoicePauseHandoff {
    var recording: Boolean = false
        private set
    var activeHandle: String? = null
        private set
    var capturedBytes: ByteArray? = null
        private set

    fun start(handle: String) {
        recording = true
        activeHandle = handle
        capturedBytes = null
    }

    fun pauseAndCapture(bytes: ByteArray) {
        capturedBytes = bytes
        recording = false
        activeHandle = null
    }

    fun destroyWouldCancelActiveRecording(): Boolean = recording && activeHandle != null
}

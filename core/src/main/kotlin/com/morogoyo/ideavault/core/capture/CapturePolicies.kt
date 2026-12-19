package com.morogoyo.ideavault.core.capture

/**
 * Unlock-gated voice capture (D7). Recording is allowed only when the device
 * keyguard is not locked.
 */
object VoiceCaptureGate {
    fun canStartRecording(keyguardLocked: Boolean): Boolean = !keyguardLocked

    fun waitingForUnlock(requestedVoice: Boolean, keyguardLocked: Boolean): Boolean =
        requestedVoice && keyguardLocked
}

enum class PointerTool {
    FINGER,
    STYLUS,
    ERASER,
    UNKNOWN,
}

/**
 * Palm rejection: finger touches never draw while a stylus is down or was seen
 * recently, unless finger drawing is explicitly enabled and no stylus is down.
 */
object PalmRejection {
    fun shouldDraw(
        tool: PointerTool,
        stylusCurrentlyDown: Boolean,
        stylusSeenRecently: Boolean,
        fingerDrawingEnabled: Boolean,
    ): Boolean {
        return when (tool) {
            PointerTool.STYLUS, PointerTool.ERASER -> true
            PointerTool.FINGER -> {
                if (stylusCurrentlyDown || stylusSeenRecently) {
                    fingerDrawingEnabled && !stylusCurrentlyDown
                } else {
                    true
                }
            }
            PointerTool.UNKNOWN -> false
        }
    }
}

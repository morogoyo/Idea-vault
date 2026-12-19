package com.morogoyo.ideavault.core.capture

/**
 * Unlock-gated voice capture (D7). Recording is allowed only when the device
 * keyguard is not locked.
 */
object VoiceCaptureGate {
    fun isLocked(deviceLocked: Boolean, keyguardLocked: Boolean): Boolean =
        deviceLocked || keyguardLocked

    fun canStartRecording(keyguardLocked: Boolean, deviceLocked: Boolean = keyguardLocked): Boolean =
        !isLocked(deviceLocked = deviceLocked, keyguardLocked = keyguardLocked)

    fun waitingForUnlock(
        requestedVoice: Boolean,
        keyguardLocked: Boolean,
        deviceLocked: Boolean = keyguardLocked,
    ): Boolean = requestedVoice && isLocked(deviceLocked = deviceLocked, keyguardLocked = keyguardLocked)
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

    fun toolFromMotionType(toolType: Int): PointerTool = when (toolType) {
        MotionEventTools.TOOL_TYPE_FINGER -> PointerTool.FINGER
        MotionEventTools.TOOL_TYPE_STYLUS -> PointerTool.STYLUS
        MotionEventTools.TOOL_TYPE_ERASER -> PointerTool.ERASER
        else -> PointerTool.UNKNOWN
    }

    fun shouldDrawMotionEvent(
        toolType: Int,
        canceled: Boolean,
        stylusCurrentlyDown: Boolean,
        stylusSeenRecently: Boolean,
        fingerDrawingEnabled: Boolean,
    ): Boolean {
        if (canceled) return false
        return shouldDraw(
            tool = toolFromMotionType(toolType),
            stylusCurrentlyDown = stylusCurrentlyDown,
            stylusSeenRecently = stylusSeenRecently,
            fingerDrawingEnabled = fingerDrawingEnabled,
        )
    }
}

/**
 * Values match platform MotionEvent tool types and FLAG_CANCELED so the ink
 * canvas can pass those integers without putting platform APIs in :core.
 */
object MotionEventTools {
    const val TOOL_TYPE_FINGER: Int = 1
    const val TOOL_TYPE_STYLUS: Int = 2
    const val TOOL_TYPE_ERASER: Int = 4
    const val FLAG_CANCELED: Int = 0x20
}

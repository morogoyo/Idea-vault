package com.morogoyo.ideavault.capture

import com.morogoyo.ideavault.core.capture.VoiceCaptureGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceLockGateTest {
    @Test
    fun recordingDoesNotStartWhileLocked() {
        assertFalse(VoiceCaptureGate.canStartRecording(keyguardLocked = true))
        assertTrue(VoiceCaptureGate.waitingForUnlock(requestedVoice = true, keyguardLocked = true))
        assertFalse(VoiceCaptureGate.canStartRecording(keyguardLocked = false, deviceLocked = true))
        assertTrue(VoiceCaptureGate.isLocked(deviceLocked = true, keyguardLocked = false))
    }

    @Test
    fun recordingMayStartAfterUnlock() {
        assertTrue(VoiceCaptureGate.canStartRecording(keyguardLocked = false))
        assertFalse(VoiceCaptureGate.waitingForUnlock(requestedVoice = true, keyguardLocked = false))
    }

    @Test
    fun captureModeNormalizesWidgetExtras() {
        assertTrue(CaptureModeExtra.normalize("VOICE") == CaptureModeExtra.VOICE)
        assertTrue(CaptureModeExtra.normalize("stylus") == CaptureModeExtra.STYLUS)
        assertTrue(CaptureModeExtra.normalize(null) == CaptureModeExtra.TEXT)
    }
}

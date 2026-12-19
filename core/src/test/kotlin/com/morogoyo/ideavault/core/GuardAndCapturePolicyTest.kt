package com.morogoyo.ideavault.core

import com.morogoyo.ideavault.core.capture.PalmRejection
import com.morogoyo.ideavault.core.capture.PointerTool
import com.morogoyo.ideavault.core.capture.VoiceCaptureGate
import com.morogoyo.ideavault.core.guard.PureKotlinImportGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardAndCapturePolicyTest {
    @Test
    fun guardAllowsPureKotlinImports() {
        val source = """
            package example
            import kotlin.math.max
            import kotlinx.coroutines.flow.Flow
        """.trimIndent()
        assertTrue(PureKotlinImportGuard.scan("Ok.kt", source).isEmpty())
    }

    @Test
    fun guardFailsOnAndroidAndAndroidxImports() {
        val androidImport = "import " + "android.os.Bundle"
        val androidxImport = "import " + "androidx.compose.runtime.Composable"
        val source = """
            package example
            $androidImport
            $androidxImport
        """.trimIndent()
        val violations = PureKotlinImportGuard.scan("Bad.kt", source)
        assertEquals(2, violations.size)
        assertEquals(2, violations[0].lineNumber)
        assertEquals(3, violations[1].lineNumber)
    }

    @Test
    fun voiceRecordingIsBlockedWhileKeyguardLocked() {
        assertFalse(VoiceCaptureGate.canStartRecording(keyguardLocked = true))
        assertTrue(VoiceCaptureGate.canStartRecording(keyguardLocked = false))
        assertTrue(VoiceCaptureGate.waitingForUnlock(requestedVoice = true, keyguardLocked = true))
        assertFalse(VoiceCaptureGate.waitingForUnlock(requestedVoice = true, keyguardLocked = false))
    }

    @Test
    fun palmTouchesDoNotDrawWhileStylusIsDown() {
        assertFalse(
            PalmRejection.shouldDraw(
                tool = PointerTool.FINGER,
                stylusCurrentlyDown = true,
                stylusSeenRecently = true,
                fingerDrawingEnabled = false,
            ),
        )
        assertTrue(
            PalmRejection.shouldDraw(
                tool = PointerTool.STYLUS,
                stylusCurrentlyDown = true,
                stylusSeenRecently = true,
                fingerDrawingEnabled = false,
            ),
        )
        assertTrue(
            PalmRejection.shouldDraw(
                tool = PointerTool.FINGER,
                stylusCurrentlyDown = false,
                stylusSeenRecently = false,
                fingerDrawingEnabled = false,
            ),
        )
    }
}

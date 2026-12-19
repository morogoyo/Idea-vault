package com.morogoyo.ideavault.core

import com.morogoyo.ideavault.core.capture.MotionEventTools
import com.morogoyo.ideavault.core.capture.PalmRejection
import com.morogoyo.ideavault.core.capture.PointerTool
import com.morogoyo.ideavault.core.capture.VoiceCaptureGate
import com.morogoyo.ideavault.core.guard.CoreBuildFileGuard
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
        val platform = "andr" + "oid"
        val support = "andro" + "idx"
        val source = """
            package example
            import $platform.os.Bundle
            import $support.compose.runtime.Composable
        """.trimIndent()
        val violations = PureKotlinImportGuard.scan("Bad.kt", source)
        assertEquals(2, violations.size)
        assertEquals(2, violations[0].lineNumber)
        assertEquals(3, violations[1].lineNumber)
    }

    @Test
    fun guardFailsOnFullyQualifiedAndroidReferences() {
        val platform = "andr" + "oid"
        val source = """
            package example
            val name = $platform.os.Build.MODEL
        """.trimIndent()
        val violations = PureKotlinImportGuard.scan("Qualified.kt", source)
        assertEquals(1, violations.size)
        assertEquals(2, violations[0].lineNumber)
    }

    @Test
    fun coreBuildFileGuardRejectsAndroidDependencies() {
        val bad = """
            plugins { alias(libs.plugins.kotlin.android) }
            dependencies { implementation("andr${"oidx"}.core:core-ktx:1.0.0") }
        """.trimIndent()
        assertTrue(CoreBuildFileGuard.violations(bad).isNotEmpty())
        val good = """
            plugins { alias(libs.plugins.kotlin.jvm) }
            dependencies { implementation(libs.kotlinx.coroutines.core) }
        """.trimIndent()
        assertTrue(CoreBuildFileGuard.violations(good).isEmpty())
    }

    @Test
    fun voiceRecordingIsBlockedWhileKeyguardLocked() {
        assertFalse(VoiceCaptureGate.canStartRecording(keyguardLocked = true))
        assertTrue(VoiceCaptureGate.canStartRecording(keyguardLocked = false))
        assertTrue(VoiceCaptureGate.waitingForUnlock(requestedVoice = true, keyguardLocked = true))
        assertFalse(VoiceCaptureGate.waitingForUnlock(requestedVoice = true, keyguardLocked = false))
        assertTrue(VoiceCaptureGate.isLocked(deviceLocked = true, keyguardLocked = false))
        assertFalse(VoiceCaptureGate.canStartRecording(keyguardLocked = false, deviceLocked = true))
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

    @Test
    fun canceledPalmMotionEventsNeverDraw() {
        assertFalse(
            PalmRejection.shouldDrawMotionEvent(
                toolType = MotionEventTools.TOOL_TYPE_FINGER,
                canceled = true,
                stylusCurrentlyDown = false,
                stylusSeenRecently = false,
                fingerDrawingEnabled = false,
            ),
        )
        assertFalse(
            PalmRejection.shouldDrawMotionEvent(
                toolType = MotionEventTools.TOOL_TYPE_FINGER,
                canceled = false,
                stylusCurrentlyDown = true,
                stylusSeenRecently = true,
                fingerDrawingEnabled = false,
            ),
        )
        assertTrue(
            PalmRejection.shouldDrawMotionEvent(
                toolType = MotionEventTools.TOOL_TYPE_STYLUS,
                canceled = false,
                stylusCurrentlyDown = true,
                stylusSeenRecently = true,
                fingerDrawingEnabled = false,
            ),
        )
    }
}

package com.morogoyo.ideavault

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.morogoyo.ideavault.capture.CaptureActivity
import com.morogoyo.ideavault.capture.CaptureModeExtra
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measurement harness skeleton for Spike B. Records elapsed timestamps only.
 * Does not assert fabricated hardware latency numbers.
 */
@RunWith(AndroidJUnit4::class)
class CaptureOpenLatencyHarnessTest {
    @Test
    fun recordCaptureOpenTimestampsWithoutAssertingDeviceLatency() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(CaptureModeExtra.TEXT, CaptureModeExtra.STYLUS, CaptureModeExtra.VOICE).forEach { mode ->
            val started = SystemClock.elapsedRealtimeNanos()
            val intent = Intent(context, CaptureActivity::class.java)
                .putExtra(CaptureModeExtra.KEY, mode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<CaptureActivity>(intent).use { scenario ->
                scenario.onActivity {
                    val elapsedMs = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
                    Log.i(TAG, "capture-open mode=$mode elapsedMs=$elapsedMs (unverified harness sample)")
                }
            }
        }
    }

    companion object {
        private const val TAG = "IdeaVaultLatency"
    }
}

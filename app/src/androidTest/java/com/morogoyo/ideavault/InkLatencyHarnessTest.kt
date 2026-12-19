package com.morogoyo.ideavault

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Ink latency measurement stub. Physical stylus timings must be recorded on a
 * tablet; this harness only proves the measurement entry point exists.
 */
@RunWith(AndroidJUnit4::class)
class InkLatencyHarnessTest {
    @Test
    fun recordHarnessClockWithoutFabricatingInkLatency() {
        val started = SystemClock.elapsedRealtimeNanos()
        val elapsedMs = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
        Log.i(TAG, "ink-harness elapsedMs=$elapsedMs (clock overhead only; not a stylus latency figure)")
    }

    companion object {
        private const val TAG = "IdeaVaultInkLatency"
    }
}

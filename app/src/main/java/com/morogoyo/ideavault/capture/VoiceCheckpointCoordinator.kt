package com.morogoyo.ideavault.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pause-save jobs are generation-tokened so Discard/Save can cancel an older
 * coroutine before it resurrects draft-voice. Writes share one mutex with
 * Discard/Save so a stale pause-save cannot land after the draft is cleared.
 */
class VoiceCheckpointCoordinator {
    private val mutex = Mutex()

    @Volatile
    var generation: Long = 0L
        private set

    @Volatile
    var job: Job? = null
        private set

    fun start(scope: CoroutineScope, block: suspend (token: Long) -> Unit): Long {
        val token = generation + 1
        generation = token
        job?.cancel()
        job = scope.launch {
            if (!isCurrent(token)) return@launch
            block(token)
        }
        return token
    }

    fun invalidate() {
        generation += 1
        job?.cancel()
        job = null
    }

    fun isCurrent(token: Long): Boolean = token == generation

    suspend fun <T> serialized(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun persistIfCurrent(
        token: Long,
        write: suspend () -> Unit,
        undoIfStale: suspend () -> Unit,
    ): Boolean = mutex.withLock {
        if (!isCurrent(token)) return@withLock false
        write()
        if (!isCurrent(token)) {
            undoIfStale()
            return@withLock false
        }
        true
    }
}

object VoiceTempFilePolicy {
    fun persistEncryptedThenDeleteTemp(
        persistEncrypted: () -> Unit,
        deleteTemp: () -> Unit,
    ) {
        persistEncrypted()
        deleteTemp()
    }

    suspend fun persistEncryptedThenDeleteTempSuspending(
        persistEncrypted: suspend () -> Unit,
        deleteTemp: () -> Unit,
    ) {
        persistEncrypted()
        deleteTemp()
    }

    inline fun cleanupTempAfterCapture(
        capture: () -> Unit,
        deleteTemp: () -> Unit,
    ) {
        try {
            capture()
        } finally {
            deleteTemp()
        }
    }
}

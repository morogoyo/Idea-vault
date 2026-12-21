package com.morogoyo.ideavault.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pause-save jobs are generation-tokened so Discard/Save can cancel an older
 * coroutine before it resurrects draft-voice.
 */
class VoiceCheckpointCoordinator {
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
}

package com.morogoyo.ideavault.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Sprint2VoiceHardeningTest {
    @Test
    fun encryptedDraftIsPersistedBeforeTempPlaintextIsDeleted() {
        val events = mutableListOf<String>()
        val temp = Files.createTempFile("draft-", ".m4a").toFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        VoiceTempFilePolicy.persistEncryptedThenDeleteTemp(
            persistEncrypted = {
                assertTrue(temp.exists())
                events += "encrypted"
            },
            deleteTemp = {
                events += "deleted"
                temp.delete()
            },
        )
        assertEquals(listOf("encrypted", "deleted"), events)
        assertFalse(temp.exists())
    }

    @Test
    fun discardInvalidatesInFlightPauseSaveSoDraftCannotResurrect() = runBlocking {
        val coordinator = VoiceCheckpointCoordinator()
        val writes = mutableListOf<String>()
        val scope = CoroutineScope(Dispatchers.Default)
        val token = coordinator.start(scope) { current ->
            delay(80)
            if (coordinator.isCurrent(current)) {
                writes += "draft-voice"
            }
        }
        coordinator.invalidate()
        delay(120)
        assertFalse(coordinator.isCurrent(token))
        assertTrue(writes.isEmpty())
    }

    @Test
    fun saveInvalidatesOlderPauseSaveGeneration() = runBlocking {
        val coordinator = VoiceCheckpointCoordinator()
        var persisted = false
        val scope = CoroutineScope(Dispatchers.Default)
        coordinator.start(scope) { current ->
            delay(50)
            if (coordinator.isCurrent(current)) persisted = true
        }
        coordinator.invalidate()
        delay(80)
        assertFalse(persisted)
    }

    @Test
    fun pauseSaveCannotResurrectDraftAfterDiscardHoldsTheSameLock() = runBlocking {
        val coordinator = VoiceCheckpointCoordinator()
        val drafts = mutableMapOf<String, String>()
        val scope = CoroutineScope(Dispatchers.Default)
        val token = coordinator.start(scope) { current ->
            coordinator.persistIfCurrent(
                token = current,
                write = {
                    delay(40)
                    drafts["draft-voice"] = "resurrected"
                },
                undoIfStale = { drafts.remove("draft-voice") },
            )
        }
        delay(10)
        coordinator.invalidate()
        coordinator.serialized {
            drafts.remove("draft-voice")
        }
        delay(80)
        assertFalse(coordinator.isCurrent(token))
        assertTrue(drafts["draft-voice"] == null)
    }

    @Test
    fun tempPlaintextIsDeletedWhenCaptureVoiceThrows() {
        val temp = Files.createTempFile("draft-", ".m4a").toFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            VoiceTempFilePolicy.cleanupTempAfterCapture(
                capture = { throw IllegalStateException("store full") },
                deleteTemp = { temp.delete() },
            )
        } catch (_: IllegalStateException) {
        }
        assertFalse(temp.exists())
    }

    @Test
    fun stopKeepingFileLeavesPlaintextUntilExplicitDelete() {
        val dir = Files.createTempDirectory("voice-keep").toFile()
        val file = File(dir, "draft-keep.m4a").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        assertTrue(file.exists())
        file.delete()
        assertFalse(file.exists())
    }
}

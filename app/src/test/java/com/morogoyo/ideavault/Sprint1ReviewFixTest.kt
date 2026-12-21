package com.morogoyo.ideavault

import com.morogoyo.ideavault.capture.PlaintextAudioCleanup
import com.morogoyo.ideavault.capture.VoicePauseHandoff
import com.morogoyo.ideavault.capture.VoiceSalvagePolicy
import com.morogoyo.ideavault.core.crypto.AesGcm
import com.morogoyo.ideavault.core.crypto.SoftwareKeyWrapper
import com.morogoyo.ideavault.data.EncryptedFileBlobStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Sprint1ReviewFixTest {
    @Test
    fun startupSweepRemovesLeftoverDraftAndPlaybackFiles() {
        val cache = Files.createTempDirectory("idea-vault-cache").toFile()
        val noBackup = Files.createTempDirectory("idea-vault-nobackup").toFile()
        val drafts = File(cache, "voice-drafts").apply { mkdirs() }
        val playback = File(cache, "playback").apply { mkdirs() }
        val capture = File(noBackup, "voice-capture").apply { mkdirs() }
        val draft = File(drafts, "draft-1.m4a").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val play = File(cache, "play-abc.m4a").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val playInDir = File(playback, "play-xyz.m4a").apply { writeBytes(byteArrayOf(7)) }
        val captureDraft = File(capture, "draft-9.m4a").apply { writeBytes(byteArrayOf(8)) }
        File(cache, "keep.txt").writeText("keep")

        val removed = PlaintextAudioCleanup.sweep(cache, noBackup)

        assertTrue(removed >= 4)
        assertFalse(draft.exists())
        assertFalse(play.exists())
        assertFalse(playInDir.exists())
        assertFalse(captureDraft.exists())
        assertTrue(File(cache, "keep.txt").exists())
    }

    @Test
    fun blobWritesAreAtomicAndContainsRequiresBlobAndKey() {
        val dir = Files.createTempDirectory("idea-vault-blobs").toFile()
        val store = EncryptedFileBlobStore(dir, SoftwareKeyWrapper(AesGcm.randomKey()))
        val payload = "encrypted-audio".toByteArray()
        val hash = store.put(payload)
        assertTrue(store.contains(hash))
        assertArrayEquals(payload, store.get(hash))

        File(dir, "${hash.sha256}.key").delete()
        assertFalse(store.contains(hash))
        assertTrue(store.get(hash) == null)

        val rewritten = store.put(payload)
        assertTrue(store.contains(rewritten))
        assertArrayEquals(payload, store.get(rewritten))
        assertTrue(File(dir, "${hash.sha256}.blob").exists())
        assertTrue(File(dir, "${hash.sha256}.key").exists())
        assertFalse(File(dir, "${hash.sha256}.blob.tmp").exists())
        assertFalse(File(dir, "${hash.sha256}.key.tmp").exists())

        store.delete(hash)
        assertFalse(store.contains(hash))
        assertFalse(File(dir, "${hash.sha256}.blob").exists())
        assertFalse(File(dir, "${hash.sha256}.key").exists())
    }

    @Test
    fun salvageSkipsActiveAndCurrentProcessRecordings() {
        val dir = Files.createTempDirectory("idea-vault-salvage").toFile()
        val leftover = File(dir, "draft-old.m4a").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(1_000L)
        }
        val live = File(dir, "draft-live.m4a").apply {
            writeBytes(byteArrayOf(4, 5, 6))
            setLastModified(System.currentTimeMillis())
        }
        val snapshot = setOf(leftover.absolutePath)
        assertTrue(VoiceSalvagePolicy.shouldSalvage(leftover, snapshot, activeRecordingPath = null))
        assertFalse(VoiceSalvagePolicy.shouldSalvage(live, snapshot, activeRecordingPath = null))
        assertFalse(
            VoiceSalvagePolicy.shouldSalvage(
                leftover,
                snapshot,
                activeRecordingPath = leftover.absolutePath,
            ),
        )
    }

    @Test
    fun pauseHandoffClearsActiveHandleBeforeDestroyCanCancel() {
        val handoff = VoicePauseHandoff()
        handoff.start("/tmp/draft-live.m4a")
        assertTrue(handoff.destroyWouldCancelActiveRecording())
        handoff.pauseAndCapture(byteArrayOf(1, 2, 3, 4))
        assertFalse(handoff.recording)
        assertTrue(handoff.activeHandle == null)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), handoff.capturedBytes)
        assertFalse(handoff.destroyWouldCancelActiveRecording())
    }
}

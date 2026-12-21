package com.morogoyo.ideavault.core

import com.morogoyo.ideavault.core.ai.OfflineSpeechToText
import com.morogoyo.ideavault.core.ai.ProviderResult
import com.morogoyo.ideavault.core.ai.SpeechToTextProvider
import com.morogoyo.ideavault.core.ai.UnavailableEmbedding
import com.morogoyo.ideavault.core.ai.UnavailableHandwritingOcr
import com.morogoyo.ideavault.core.ai.UnavailableSpeechToText
import com.morogoyo.ideavault.core.capture.CaptureClosePolicy
import com.morogoyo.ideavault.core.capture.CaptureDiscard
import com.morogoyo.ideavault.core.capture.CaptureModeAvailability
import com.morogoyo.ideavault.core.capture.EmptyCaptureGuard
import com.morogoyo.ideavault.core.capture.LowStoragePolicy
import com.morogoyo.ideavault.core.capture.MicAccess
import com.morogoyo.ideavault.core.crypto.AesGcm
import com.morogoyo.ideavault.core.crypto.KeystoreWrapPolicy
import com.morogoyo.ideavault.core.crypto.SoftwareKeyWrapper
import com.morogoyo.ideavault.core.storage.InMemoryBlobStore
import com.morogoyo.ideavault.core.storage.InMemoryDraftRepository
import com.morogoyo.ideavault.core.storage.InMemoryIdeaRepository
import com.morogoyo.ideavault.core.storage.InMemoryTranscriptionQueue
import com.morogoyo.ideavault.core.usecase.ApplyOcrIfAvailableUseCase
import com.morogoyo.ideavault.core.usecase.CreateIdeaUseCase
import com.morogoyo.ideavault.core.usecase.DeleteIdeaUseCase
import com.morogoyo.ideavault.core.usecase.DraftUseCases
import com.morogoyo.ideavault.core.usecase.EditIdeaUseCase
import com.morogoyo.ideavault.core.usecase.ListIdeasUseCase
import com.morogoyo.ideavault.core.usecase.SaveResult
import com.morogoyo.ideavault.core.usecase.SearchIdeasUseCase
import com.morogoyo.ideavault.core.usecase.TranscribeQueuedUseCase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint1UseCaseTest {
    private val clock = Clock { 1_700_000_000_000L }
    private val ids = object : IdGenerator {
        private var n = 0
        override fun nextId(): String = "idea-${++n}"
    }
    private val device = DeviceId("tablet-a")

    @Test
    fun e01EmptyCapturesAreNotSaved() {
        val ideas = InMemoryIdeaRepository()
        val create = createUseCase(ideas)
        assertEquals(SaveResult.DiscardedEmpty, create.captureText("   "))
        assertEquals(SaveResult.DiscardedEmpty, create.captureInk(InkDocument(), previewPng = null))
        assertEquals(SaveResult.DiscardedEmpty, create.captureVoice(ByteArray(0)))
        assertTrue(ideas.listRecent(10).isEmpty())
        assertFalse(EmptyCaptureGuard.shouldSaveText(""))
        assertTrue(EmptyCaptureGuard.shouldSaveText("keep me"))
    }

    @Test
    fun e02DraftsRecoverAfterInterruptedCapture() {
        val drafts = InMemoryDraftRepository()
        val blobs = InMemoryBlobStore()
        val draftUseCases = DraftUseCases(drafts, blobs, clock)
        draftUseCases.autosaveText("draft-text", "unfinished thought")
        val recovered = draftUseCases.recover(CaptureMode.TEXT)
        assertNotNull(recovered)
        assertEquals("unfinished thought", recovered!!.typedText)

        val ink = InkDocument(
            strokes = listOf(
                InkStroke(points = listOf(InkPoint(1f, 1f), InkPoint(4f, 8f))),
            ),
        )
        draftUseCases.autosaveInk("draft-ink", ink)
        val recoveredInk = draftUseCases.recover(CaptureMode.STYLUS)
        assertEquals(1, draftUseCases.recoverInk(recoveredInk!!).strokes.size)
    }

    @Test
    fun e02VoiceDraftRecoveryRestoresEncryptedAudio() {
        val drafts = InMemoryDraftRepository()
        val blobs = InMemoryBlobStore()
        val draftUseCases = DraftUseCases(drafts, blobs, clock)
        val audio = byteArrayOf(1, 2, 3, 4, 5)
        draftUseCases.autosaveVoice("draft-voice", audio)
        val recovered = draftUseCases.recover(CaptureMode.VOICE)
        assertNotNull(recovered)
        assertArrayEquals(audio, draftUseCases.recoverAudio(recovered!!))
        assertTrue(blobs.contains(recovered.audioBlob!!))
    }

    @Test
    fun discardAndCancelClearDraftsWithoutSavingIdeas() {
        val ideas = InMemoryIdeaRepository()
        val drafts = InMemoryDraftRepository()
        val blobs = InMemoryBlobStore()
        val draftUseCases = DraftUseCases(drafts, blobs, clock)
        draftUseCases.autosaveInk(
            "draft-ink",
            InkDocument(listOf(InkStroke(listOf(InkPoint(0f, 0f), InkPoint(3f, 3f))))),
        )
        draftUseCases.autosaveVoice("draft-voice", byteArrayOf(9, 8, 7))
        val voiceHash = drafts.getDraft("draft-voice")!!.audioBlob!!
        CaptureDiscard.discardDraft(drafts, ideas, "draft-ink", blobs)
        CaptureDiscard.discardDraft(drafts, ideas, "draft-voice", blobs)
        assertNull(drafts.getDraft("draft-ink"))
        assertNull(drafts.getDraft("draft-voice"))
        assertFalse(blobs.contains(voiceHash))
        assertTrue(ideas.listRecent(10).isEmpty())
        assertFalse(CaptureClosePolicy.savesOnClose(CaptureMode.STYLUS, explicitDiscard = true))
        assertFalse(CaptureClosePolicy.savesOnClose(CaptureMode.VOICE, explicitDiscard = true))
    }

    @Test
    fun e03OfflineVoiceSavesAudioAndQueuesTranscription() = runBlocking {
        val ideas = InMemoryIdeaRepository()
        val blobs = InMemoryBlobStore()
        val queue = InMemoryTranscriptionQueue()
        val create = CreateIdeaUseCase(ideas, blobs, queue, clock, ids, device)
        val saved = create.captureVoice("audio-bytes".toByteArray()) as SaveResult.Saved
        assertEquals(TranscriptStatus.QUEUED, saved.idea.transcriptStatus)
        assertNotNull(saved.idea.audioBlob)
        assertArrayEquals("audio-bytes".toByteArray(), blobs.get(saved.idea.audioBlob!!))
        assertEquals(1, queue.pending().size)

        val processed = TranscribeQueuedUseCase(ideas, blobs, queue, OfflineSpeechToText, clock).processPending()
        assertEquals(TranscriptStatus.QUEUED, processed.single().transcriptStatus)
        assertEquals(1, queue.pending().size)
        assertArrayEquals("audio-bytes".toByteArray(), blobs.get(saved.idea.audioBlob!!))
    }

    @Test
    fun e04MissingModelsFallBackWithoutLosingTheIdea() = runBlocking {
        val ideas = InMemoryIdeaRepository()
        val blobs = InMemoryBlobStore()
        val queue = InMemoryTranscriptionQueue()
        val create = CreateIdeaUseCase(ideas, blobs, queue, clock, ids, device)
        val voice = create.captureVoice(byteArrayOf(1, 2, 3)) as SaveResult.Saved
        TranscribeQueuedUseCase(ideas, blobs, queue, UnavailableSpeechToText, clock).processPending()
        val storedVoice = ideas.get(voice.idea.id)!!
        assertEquals(TranscriptStatus.QUEUED, storedVoice.transcriptStatus)
        assertNotNull(storedVoice.audioBlob)

        val ink = create.captureInk(
            InkDocument(listOf(InkStroke(listOf(InkPoint(0f, 0f), InkPoint(2f, 2f))))),
            previewPng = byteArrayOf(9, 9),
        ) as SaveResult.Saved
        val afterOcr = ApplyOcrIfAvailableUseCase(ideas, blobs, UnavailableHandwritingOcr, clock).apply(ink.idea.id)
        assertEquals("", afterOcr!!.ocrText)
        assertEquals(ink.idea.inkBlob, afterOcr.inkBlob)

        val embedding = UnavailableEmbedding.embed("anything")
        assertTrue(embedding is ProviderResult.Unavailable)
    }

    @Test
    fun discardAndCancelDoNotSaveCaptures() {
        assertFalse(CaptureClosePolicy.savesOnClose(CaptureMode.STYLUS, explicitDiscard = true))
        assertFalse(CaptureClosePolicy.savesOnClose(CaptureMode.VOICE, explicitDiscard = true))
        assertFalse(CaptureClosePolicy.savesOnClose(CaptureMode.STYLUS, explicitDiscard = false))
        assertTrue(CaptureClosePolicy.savesOnClose(CaptureMode.TEXT, explicitDiscard = false))
    }

    @Test
    fun e05MicDeniedKeepsTypingAndInkAvailable() {
        assertFalse(CaptureModeAvailability.isAvailable(CaptureMode.VOICE, MicAccess.DENIED))
        assertTrue(CaptureModeAvailability.isAvailable(CaptureMode.TEXT, MicAccess.DENIED))
        assertTrue(CaptureModeAvailability.isAvailable(CaptureMode.STYLUS, MicAccess.DENIED))
        assertEquals(
            listOf(CaptureMode.TEXT, CaptureMode.STYLUS),
            CaptureModeAvailability.fallbackModes(MicAccess.DENIED),
        )
    }

    @Test
    fun e06LowStorageWarnsAndNeverAutoDeletes() {
        assertTrue(LowStoragePolicy.shouldWarn(1024))
        assertFalse(LowStoragePolicy.shouldWarn(LowStoragePolicy.WARNING_BYTES + 1))
        assertFalse(LowStoragePolicy.mayDeleteExistingIdeasAutomatically())
    }

    @Test
    fun createEditDeleteListAndSearchIdeas() {
        val ideas = InMemoryIdeaRepository()
        val create = createUseCase(ideas)
        val saved = create.captureText("Call the supplier about hinges") as SaveResult.Saved
        create.captureText("Buy oat milk")
        assertEquals(2, ListIdeasUseCase(ideas).list().size)
        val edited = EditIdeaUseCase(ideas, clock).editText(saved.idea.id, "Call the supplier about hinges tomorrow")
        assertEquals("Call the supplier about hinges tomorrow", edited!!.typedText)
        val hits = SearchIdeasUseCase(ideas).search("supplier")
        assertEquals(1, hits.size)
        DeleteIdeaUseCase(ideas, clock).delete(saved.idea.id)
        assertEquals(1, ListIdeasUseCase(ideas).list().size)
        assertNull(ListIdeasUseCase(ideas).list().firstOrNull { it.id == saved.idea.id })
    }

    @Test
    fun softDeleteKeepsBlobsAndPermanentPurgePrunesOnlyUnreferencedHashes() {
        val ideas = InMemoryIdeaRepository()
        val blobs = InMemoryBlobStore()
        val drafts = InMemoryDraftRepository()
        val queue = InMemoryTranscriptionQueue()
        val create = CreateIdeaUseCase(ideas, blobs, queue, clock, ids, device)
        val first = create.captureVoice(byteArrayOf(4, 5, 6)) as SaveResult.Saved
        val second = create.captureVoice(byteArrayOf(4, 5, 6)) as SaveResult.Saved
        val unique = create.captureVoice(byteArrayOf(7, 8, 9)) as SaveResult.Saved
        val shared = first.idea.audioBlob!!
        val uniqueHash = unique.idea.audioBlob!!
        val useCase = DeleteIdeaUseCase(ideas, clock, blobs, drafts)

        useCase.delete(first.idea.id)
        assertTrue(blobs.contains(shared))
        useCase.delete(unique.idea.id)
        assertTrue(blobs.contains(uniqueHash))

        useCase.purge(unique.idea.id)
        assertFalse(blobs.contains(uniqueHash))

        useCase.purge(first.idea.id)
        assertTrue(blobs.contains(shared))
        assertEquals(shared, ideas.get(second.idea.id)!!.audioBlob)
    }

    @Test
    fun aesGcmWrapUnwrapRoundTripAndRejectsTampering() {
        val wrappingKey = AesGcm.randomKey()
        val wrapper = SoftwareKeyWrapper(wrappingKey)
        val dbKey = AesGcm.randomKey()
        val wrapped = wrapper.wrap(dbKey)
        assertArrayEquals(dbKey, wrapper.unwrap(wrapped))
        val tampered = wrapped.nonceAndCiphertext.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() }
        var failed = false
        try {
            wrapper.unwrap(com.morogoyo.ideavault.core.crypto.WrappedKey(tampered))
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
        assertFalse(KeystoreWrapPolicy.USER_AUTHENTICATION_REQUIRED)
        assertFalse(KeystoreWrapPolicy.USE_ENCRYPTED_SHARED_PREFERENCES)
        assertEquals(256, KeystoreWrapPolicy.KEY_SIZE_BITS)
        assertTrue(KeystoreWrapPolicy.PREFER_STRONGBOX)
    }

    @Test
    fun successfulTranscriptionClearsTheQueue() = runBlocking {
        val ideas = InMemoryIdeaRepository()
        val blobs = InMemoryBlobStore()
        val queue = InMemoryTranscriptionQueue()
        val create = CreateIdeaUseCase(ideas, blobs, queue, clock, ids, device)
        val saved = create.captureVoice(byteArrayOf(7, 7, 7)) as SaveResult.Saved
        val speech = SpeechToTextProvider { ProviderResult.Available("spoken hinges") }
        TranscribeQueuedUseCase(ideas, blobs, queue, speech, clock).processPending()
        val stored = ideas.get(saved.idea.id)!!
        assertEquals("spoken hinges", stored.transcript)
        assertEquals(TranscriptStatus.READY, stored.transcriptStatus)
        assertTrue(queue.pending().isEmpty())
    }

    private fun createUseCase(ideas: InMemoryIdeaRepository): CreateIdeaUseCase =
        CreateIdeaUseCase(
            ideas = ideas,
            blobs = InMemoryBlobStore(),
            queue = InMemoryTranscriptionQueue(),
            clock = clock,
            ids = ids,
            deviceId = device,
        )
}

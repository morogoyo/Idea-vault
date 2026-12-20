package com.morogoyo.ideavault.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdeaModelTest {
    private val device = DeviceId("tablet-a")

    @Test
    fun searchableTextJoinsTypedTranscriptAndOcr() {
        val idea = sampleIdea(
            typedText = "typed",
            transcript = "spoken",
            ocrText = "written",
        )
        assertEquals("typed\nspoken\nwritten", idea.searchableText())
        val titled = sampleIdea(typedText = "typed").copy(title = "Title")
        assertEquals("Title\ntyped", titled.searchableText())
    }

    @Test
    fun emptyCaptureDetectsBlankIdea() {
        assertTrue(sampleIdea().isEmptyCapture())
        assertFalse(sampleIdea(typedText = "hello").isEmptyCapture())
    }

    @Test
    fun defaultProjectsUseGenericSeedNames() {
        assertEquals(listOf("Work", "Personal", "Side Projects"), DefaultProjects.seeds.map { it.name })
    }

    private fun sampleIdea(
        typedText: String = "",
        transcript: String = "",
        ocrText: String = "",
    ): Idea = Idea(
        id = IdeaId("idea-1"),
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
        mode = CaptureMode.TEXT,
        typedText = typedText,
        transcript = transcript,
        ocrText = ocrText,
        deviceId = device,
    )
}

package com.morogoyo.ideavault.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStateMapperTest {
    private val recent = listOf(
        WidgetIdeaPreview("1", "First idea snippet"),
        WidgetIdeaPreview("2", "Second idea snippet"),
        WidgetIdeaPreview("3", "Third idea snippet"),
        WidgetIdeaPreview("4", "Fourth idea snippet"),
    )

    @Test
    fun threeSizeBucketsMapCleanly() {
        assertEquals(WidgetSizeBucket.COMPACT, WidgetStateMapper.bucketFor(180, 110))
        assertEquals(WidgetSizeBucket.COMPACT, WidgetStateMapper.bucketFor(600, 160))
        assertEquals(WidgetSizeBucket.MEDIUM, WidgetStateMapper.bucketFor(320, 200))
        assertEquals(WidgetSizeBucket.LARGE, WidgetStateMapper.bucketFor(560, 380))
    }

    @Test
    fun lockedStateExposesZeroPreviewContentInEveryBucket() {
        val sizes = listOf(180 to 110, 320 to 200, 560 to 380)
        sizes.forEach { (width, height) ->
            val model = WidgetStateMapper.map(width, height, locked = true, recentIdeas = recent)
            assertTrue(model.locked)
            assertTrue(model.showCaptureControls)
            assertFalse(model.showIdeaPreviews)
            assertTrue(model.previews.isEmpty())
            assertEquals("Capture only while locked", model.lockedMessage)
            assertTrue(model.previews.none { preview ->
                recent.any { it.snippet == preview.snippet || it.ideaId == preview.ideaId }
            })
        }
    }

    @Test
    fun unlockedMediumAndLargeMayShowRecentIdeas() {
        val medium = WidgetStateMapper.map(320, 200, locked = false, recentIdeas = recent)
        assertTrue(medium.showIdeaPreviews)
        assertEquals(4, medium.previews.size)

        val compact = WidgetStateMapper.map(180, 110, locked = false, recentIdeas = recent)
        assertFalse(compact.showIdeaPreviews)
        assertTrue(compact.previews.isEmpty())
    }

    @Test
    fun touchTargetsMeetMinimums() {
        val model = WidgetStateMapper.map(180, 110, locked = true, recentIdeas = emptyList())
        assertTrue(model.minTouchTargetDp >= 48)
        assertTrue(model.captureTouchTargetDp >= 48)
    }

    @Test
    fun compactCaptureRowFitsMinimumWidth() {
        assertEquals(48, WidgetStateMapper.COMPACT_BUTTON_DP)
        assertTrue(WidgetStateMapper.compactCaptureRowFits())
        assertTrue(WidgetStateMapper.compactCaptureRowWidthDp() <= 180)
        assertEquals(176, WidgetStateMapper.compactCaptureRowWidthDp())
    }
}

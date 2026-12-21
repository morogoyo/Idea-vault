package com.morogoyo.ideavault.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WidgetStateMapperTest {
    private val recent = listOf(
        WidgetIdeaPreview("1", "First idea snippet"),
        WidgetIdeaPreview("2", "Second idea snippet"),
        WidgetIdeaPreview("3", "Third idea snippet"),
        WidgetIdeaPreview("4", "Fourth idea snippet"),
    )
    private val prompt = WidgetPromptPreview("p1", "1", "Give this idea a short title?")
    private val chips = listOf(WidgetProjectChip("work", "Work", 2))

    @Test
    fun threeSizeBucketsMapCleanly() {
        assertEquals(WidgetSizeBucket.COMPACT, WidgetStateMapper.bucketFor(180, 110))
        assertEquals(WidgetSizeBucket.COMPACT, WidgetStateMapper.bucketFor(600, 160))
        assertEquals(WidgetSizeBucket.MEDIUM, WidgetStateMapper.bucketFor(320, 200))
        assertEquals(WidgetSizeBucket.LARGE, WidgetStateMapper.bucketFor(560, 380))
    }

    @Test
    fun quarterShowsCaptureOnlyHalfShowsRecentFullShowsPrompt() {
        val quarter = WidgetStateMapper.map(180, 110, locked = false, recentIdeas = recent, prompt = prompt, projectChips = chips)
        assertFalse(quarter.showIdeaPreviews)
        assertTrue(quarter.previews.isEmpty())
        assertFalse(quarter.showPrompt)

        val half = WidgetStateMapper.map(320, 200, locked = false, recentIdeas = recent, prompt = prompt, projectChips = chips)
        assertTrue(half.showIdeaPreviews)
        assertEquals(4, half.previews.size)
        assertFalse(half.showPrompt)

        val full = WidgetStateMapper.map(560, 380, locked = false, recentIdeas = recent, prompt = prompt, projectChips = chips)
        assertTrue(full.showIdeaPreviews)
        assertTrue(full.showPrompt)
        assertEquals("Give this idea a short title?", full.prompt!!.question)
        assertTrue(full.projectChips.isEmpty())
    }

    @Test
    fun lockedStateExposesZeroPreviewContentInEveryBucket() {
        val sizes = listOf(180 to 110, 320 to 200, 560 to 380)
        sizes.forEach { (width, height) ->
            val model = WidgetStateMapper.map(
                width,
                height,
                locked = true,
                recentIdeas = recent,
                prompt = prompt,
                projectChips = chips,
            )
            assertTrue(model.locked)
            assertTrue(model.showCaptureControls)
            assertFalse(model.showIdeaPreviews)
            assertTrue(model.previews.isEmpty())
            assertFalse(model.showPrompt)
            assertNull(model.prompt)
            assertTrue(model.projectChips.isEmpty())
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
    fun e14EmptyAndPreOnboardingStayCaptureReady() {
        val empty = WidgetStateMapper.map(
            320,
            200,
            locked = false,
            recentIdeas = emptyList(),
            vaultOpened = false,
        )
        assertTrue(empty.showCaptureControls)
        assertTrue(empty.preOnboarding)
        assertEquals("No ideas yet — tap a button above to capture one.", empty.emptyMessage)
    }

    @Test
    fun lockedPolicyNeverReadsStore() {
        assertFalse(WidgetPrivacyPolicy.mayReadEncryptedStore(locked = true))
        assertTrue(WidgetPrivacyPolicy.mayReadEncryptedStore(locked = false))
    }

    @Test
    fun screenOffForceLockedRendersCaptureOnlyBeforeKeyguardFlips() {
        val locked = WidgetLockPolicy.isLocked(keyguardLocked = false, forceLocked = true)
        assertTrue(locked)
        val model = WidgetStateMapper.map(
            560,
            380,
            locked = locked,
            recentIdeas = recent,
            prompt = prompt,
            projectChips = chips,
        )
        assertTrue(model.locked)
        assertTrue(model.showCaptureControls)
        assertFalse(model.showIdeaPreviews)
        assertTrue(model.previews.isEmpty())
        assertFalse(model.showPrompt)
        assertTrue(model.projectChips.isEmpty())
        assertFalse(WidgetPrivacyPolicy.mayReadEncryptedStore(locked))
    }

    @Test
    fun widgetSourcesNeverKeepAPlaintextRecentIdeasCache() {
        val roots = listOf(
            File("src/main"),
            File("../widget/src/main"),
        )
        val files = roots.filter { it.exists() }.flatMap { root ->
            root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()
        }
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val text = file.readText()
            if (file.name == "WidgetStateMapper.kt") return@forEach
            WidgetPrivacyPolicy.forbiddenPlaintextCacheTokens().forEach { token ->
                assertFalse("${file.path} uses $token", text.contains(token))
            }
            assertFalse(text.contains("getSharedPreferences"))
        }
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

    @Test
    fun widgetProviderDeclaresAndroid12ResizeAttributes() {
        val xml = listOf(
            File("src/main/res/xml/idea_vault_widget_info.xml"),
            File("../widget/src/main/res/xml/idea_vault_widget_info.xml"),
        ).first { it.exists() }.readText()
        listOf(
            "android:minWidth",
            "android:minHeight",
            "android:minResizeWidth",
            "android:minResizeHeight",
            "android:maxResizeWidth",
            "android:maxResizeHeight",
            "android:resizeMode=\"horizontal|vertical\"",
            "android:targetCellWidth",
            "android:targetCellHeight",
        ).forEach { attribute ->
            assertTrue("missing $attribute", xml.contains(attribute))
        }
    }
}

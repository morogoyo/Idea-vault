package com.morogoyo.ideavault.widget

enum class WidgetSizeBucket {
    COMPACT,
    MEDIUM,
    LARGE,
}

data class WidgetIdeaPreview(
    val ideaId: String,
    val snippet: String,
)

data class WidgetRenderModel(
    val bucket: WidgetSizeBucket,
    val locked: Boolean,
    val showCaptureControls: Boolean,
    val showIdeaPreviews: Boolean,
    val previews: List<WidgetIdeaPreview>,
    val lockedMessage: String?,
    val minTouchTargetDp: Int,
    val captureTouchTargetDp: Int,
)

/**
 * Pure mapping from widget size + lock state to render content.
 * Locked devices never receive idea titles, snippets, counts or prompts (D6).
 */
object WidgetStateMapper {
    const val MIN_TOUCH_TARGET_DP: Int = 48
    const val CAPTURE_TOUCH_TARGET_DP: Int = 56

    const val COMPACT_WIDTH_DP: Int = 180
    const val COMPACT_HEIGHT_DP: Int = 110
    const val MEDIUM_WIDTH_DP: Int = 320
    const val MEDIUM_HEIGHT_DP: Int = 200
    const val LARGE_WIDTH_DP: Int = 560
    const val LARGE_HEIGHT_DP: Int = 380

    const val COMPACT_BUTTON_DP: Int = 48
    const val COMPACT_GAP_DP: Int = 8
    const val COMPACT_HORIZONTAL_PADDING_DP: Int = 8

    fun compactCaptureRowWidthDp(): Int =
        (3 * COMPACT_BUTTON_DP) + (2 * COMPACT_GAP_DP) + (2 * COMPACT_HORIZONTAL_PADDING_DP)

    fun compactCaptureRowFits(): Boolean = compactCaptureRowWidthDp() <= COMPACT_WIDTH_DP

    fun bucketFor(widthDp: Int, heightDp: Int): WidgetSizeBucket {
        return when {
            widthDp >= LARGE_WIDTH_DP && heightDp >= LARGE_HEIGHT_DP -> WidgetSizeBucket.LARGE
            widthDp >= MEDIUM_WIDTH_DP && heightDp >= MEDIUM_HEIGHT_DP -> WidgetSizeBucket.MEDIUM
            else -> WidgetSizeBucket.COMPACT
        }
    }

    fun map(
        widthDp: Int,
        heightDp: Int,
        locked: Boolean,
        recentIdeas: List<WidgetIdeaPreview>,
    ): WidgetRenderModel {
        val bucket = bucketFor(widthDp, heightDp)
        if (locked) {
            return WidgetRenderModel(
                bucket = bucket,
                locked = true,
                showCaptureControls = true,
                showIdeaPreviews = false,
                previews = emptyList(),
                lockedMessage = "Capture only while locked",
                minTouchTargetDp = MIN_TOUCH_TARGET_DP,
                captureTouchTargetDp = CAPTURE_TOUCH_TARGET_DP,
            )
        }
        val previewLimit = when (bucket) {
            WidgetSizeBucket.COMPACT -> 0
            WidgetSizeBucket.MEDIUM -> 5
            WidgetSizeBucket.LARGE -> 6
        }
        val previews = recentIdeas.take(previewLimit)
        return WidgetRenderModel(
            bucket = bucket,
            locked = false,
            showCaptureControls = true,
            showIdeaPreviews = previewLimit > 0,
            previews = previews,
            lockedMessage = null,
            minTouchTargetDp = MIN_TOUCH_TARGET_DP,
            captureTouchTargetDp = CAPTURE_TOUCH_TARGET_DP,
        )
    }
}

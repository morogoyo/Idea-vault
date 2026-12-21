package com.morogoyo.ideavault.widget

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

class IdeaVaultWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(WidgetStateMapper.COMPACT_WIDTH_DP.dp, WidgetStateMapper.COMPACT_HEIGHT_DP.dp),
            DpSize(WidgetStateMapper.MEDIUM_WIDTH_DP.dp, WidgetStateMapper.MEDIUM_HEIGHT_DP.dp),
            DpSize(WidgetStateMapper.LARGE_WIDTH_DP.dp, WidgetStateMapper.LARGE_HEIGHT_DP.dp),
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val locked = WidgetLockRefresh.lockedForRender(isDeviceLocked(context))
        // Locked renders skip idea data entirely (D6 / A16 / E-20).
        val snapshot = if (WidgetPrivacyPolicy.mayReadEncryptedStore(locked)) {
            WidgetContentBridge.loadUnlocked(context)
        } else {
            WidgetUnlockedSnapshot()
        }
        provideContent {
            val size = LocalSize.current
            val model = WidgetStateMapper.map(
                widthDp = size.width.value.toInt(),
                heightDp = size.height.value.toInt(),
                locked = locked,
                recentIdeas = if (locked) emptyList() else snapshot.recentIdeas,
                prompt = if (locked) null else snapshot.prompt,
                projectChips = if (locked) emptyList() else snapshot.projectChips,
                storeAvailable = locked || snapshot.storeAvailable,
                vaultOpened = locked || snapshot.vaultOpened,
            )
            IdeaVaultWidgetContent(model)
        }
    }

    private fun isDeviceLocked(context: Context): Boolean {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return keyguard.isDeviceLocked || keyguard.isKeyguardLocked
    }
}

@Composable
private fun IdeaVaultWidgetContent(model: WidgetRenderModel) {
    val compact = model.bucket == WidgetSizeBucket.COMPACT
    val horizontalPadding = if (compact) {
        WidgetStateMapper.COMPACT_HORIZONTAL_PADDING_DP.dp
    } else {
        12.dp
    }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFFEEEFF4)))
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = "Idea Vault",
            style = TextStyle(color = ColorProvider(Color(0xFF1B1C22))),
            modifier = GlanceModifier
                .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp)
                .clickable(openAppAction()),
        )
        if (model.locked) {
            Text(
                text = "Lock · ${model.lockedMessage ?: "Capture only while locked"}",
                style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
            )
            Spacer(modifier = GlanceModifier.height(8.dp))
        }
        CaptureButtons(model)
        if (!model.locked && model.showIdeaPreviews) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            when {
                model.storeErrorMessage != null -> Text(
                    text = model.storeErrorMessage,
                    style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
                )
                model.previews.isEmpty() -> Text(
                    text = model.emptyMessage ?: "No ideas yet — tap a button above to capture one.",
                    style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
                )
                else -> model.previews.forEach { preview ->
                    Text(
                        text = preview.snippet,
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp)
                            .clickable(openIdeaAction(preview.ideaId)),
                        style = TextStyle(color = ColorProvider(Color(0xFF1B1C22))),
                    )
                }
            }
        }
        if (!model.locked && model.showPrompt && model.prompt != null) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            PromptCard(model.prompt)
        } else if (!model.locked && model.projectChips.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                model.projectChips.take(3).forEach { chip ->
                    Text(
                        text = "${chip.name} · ${chip.ideaCount}",
                        modifier = GlanceModifier
                            .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp)
                            .padding(end = 8.dp)
                            .clickable(openAppAction()),
                        style = TextStyle(color = ColorProvider(Color(0xFF1A2659))),
                    )
                }
            }
        }
    }
}

@Composable
private fun PromptCard(prompt: WidgetPromptPreview) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Text(
            text = prompt.question,
            style = TextStyle(color = ColorProvider(Color(0xFF1B1C22))),
        )
        Row {
            Text(
                text = "Enrich",
                modifier = GlanceModifier
                    .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp)
                    .padding(end = 8.dp)
                    .clickable(openIdeaAction(prompt.ideaId)),
                style = TextStyle(color = ColorProvider(Color(0xFF1A2659))),
            )
            Text(
                text = "Skip",
                modifier = GlanceModifier
                    .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp)
                    .padding(end = 8.dp)
                    .clickable(
                        actionRunCallback<PromptSkipAction>(
                            actionParametersOf(PROMPT_ID_KEY to prompt.promptId),
                        ),
                    ),
                style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
            )
            Text(
                text = "Snooze",
                modifier = GlanceModifier
                    .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp)
                    .padding(end = 8.dp)
                    .clickable(
                        actionRunCallback<PromptSnoozeAction>(
                            actionParametersOf(PROMPT_ID_KEY to prompt.promptId),
                        ),
                    ),
                style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
            )
            Text(
                text = "Dismiss",
                modifier = GlanceModifier
                    .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp)
                    .clickable(
                        actionRunCallback<PromptDismissAction>(
                            actionParametersOf(PROMPT_ID_KEY to prompt.promptId),
                        ),
                    ),
                style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
            )
        }
    }
}

@Composable
private fun CaptureButtons(model: WidgetRenderModel) {
    val compact = model.bucket == WidgetSizeBucket.COMPACT
    val target = if (compact) {
        WidgetStateMapper.COMPACT_BUTTON_DP.dp
    } else {
        model.captureTouchTargetDp.dp
    }
    val gap = if (compact) WidgetStateMapper.COMPACT_GAP_DP.dp else 12.dp
    val voiceLabel = if (model.locked) "Voice · unlock" else "Voice"
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CaptureChip(voiceLabel, "voice", target)
        Spacer(modifier = GlanceModifier.width(gap))
        CaptureChip("Stylus", "stylus", target)
        Spacer(modifier = GlanceModifier.width(gap))
        CaptureChip("Text", "text", target)
    }
}

@Composable
private fun CaptureChip(label: String, mode: String, target: androidx.compose.ui.unit.Dp) {
    Text(
        text = label,
        modifier = GlanceModifier
            .height(target)
            .width(target)
            .background(ColorProvider(Color(0xFFDCE1FF)))
            .clickable(captureAction(mode)),
        style = TextStyle(color = ColorProvider(Color(0xFF1A2659))),
    )
}

private fun captureAction(mode: String) = actionStartActivity(
    Intent().apply {
        setClassName(CAPTURE_PACKAGE, CAPTURE_ACTIVITY)
        putExtra(EXTRA_CAPTURE_MODE, mode)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    },
)

private fun openAppAction() = actionStartActivity(
    Intent().apply {
        setClassName(CAPTURE_PACKAGE, MAIN_ACTIVITY)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    },
)

private fun openIdeaAction(ideaId: String) = actionStartActivity(
    Intent().apply {
        setClassName(CAPTURE_PACKAGE, MAIN_ACTIVITY)
        putExtra(EXTRA_IDEA_ID, ideaId)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    },
)

class PromptSkipAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetPromptActions.skip(context, parameters[PROMPT_ID_KEY])
        IdeaVaultWidget().update(context, glanceId)
    }
}

class PromptSnoozeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetPromptActions.snooze(context, parameters[PROMPT_ID_KEY])
        IdeaVaultWidget().update(context, glanceId)
    }
}

class PromptDismissAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetPromptActions.dismiss(context, parameters[PROMPT_ID_KEY])
        IdeaVaultWidget().update(context, glanceId)
    }
}

object WidgetPromptActions {
    @Volatile
    var handler: WidgetPromptHandler? = null

    fun skip(context: Context, promptId: String?) {
        if (promptId.isNullOrBlank()) return
        handler?.skip(context, promptId)
    }

    fun snooze(context: Context, promptId: String?) {
        if (promptId.isNullOrBlank()) return
        handler?.snooze(context, promptId)
    }

    fun dismiss(context: Context, promptId: String?) {
        if (promptId.isNullOrBlank()) return
        handler?.dismiss(context, promptId)
    }
}

interface WidgetPromptHandler {
    fun skip(context: Context, promptId: String)
    fun snooze(context: Context, promptId: String)
    fun dismiss(context: Context, promptId: String)
}

internal const val CAPTURE_PACKAGE = "com.morogoyo.ideavault"
internal const val CAPTURE_ACTIVITY = "com.morogoyo.ideavault.capture.CaptureActivity"
internal const val MAIN_ACTIVITY = "com.morogoyo.ideavault.MainActivity"
internal const val EXTRA_CAPTURE_MODE = "capture_mode"
internal const val EXTRA_IDEA_ID = "idea_id"
internal val PROMPT_ID_KEY = ActionParameters.Key<String>("prompt_id")

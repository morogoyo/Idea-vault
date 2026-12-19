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
import androidx.glance.action.clickable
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
        val locked = isDeviceLocked(context)
        // Locked renders never load idea data (D6 / A16).
        val recent = if (locked) emptyList() else emptyList<WidgetIdeaPreview>()
        provideContent {
            val size = LocalSize.current
            val model = WidgetStateMapper.map(
                widthDp = size.width.value.toInt(),
                heightDp = size.height.value.toInt(),
                locked = locked,
                recentIdeas = recent,
            )
            IdeaVaultWidgetContent(model)
        }
    }

    private fun isDeviceLocked(context: Context): Boolean {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return keyguard.isKeyguardLocked
    }
}

@Composable
private fun IdeaVaultWidgetContent(model: WidgetRenderModel) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFFEEEFF4)))
            .padding(12.dp),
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
                text = model.lockedMessage ?: "Capture only while locked",
                style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
            )
            Spacer(modifier = GlanceModifier.height(8.dp))
        }
        CaptureButtons(model)
        if (!model.locked && model.showIdeaPreviews) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            if (model.previews.isEmpty()) {
                Text(
                    text = "No ideas yet — tap a button above to capture one.",
                    style = TextStyle(color = ColorProvider(Color(0xFF45464F))),
                )
            } else {
                model.previews.forEach { preview ->
                    Text(
                        text = preview.snippet,
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .height(WidgetStateMapper.MIN_TOUCH_TARGET_DP.dp),
                        style = TextStyle(color = ColorProvider(Color(0xFF1B1C22))),
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptureButtons(model: WidgetRenderModel) {
    val target = model.captureTouchTargetDp.dp
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CaptureChip("Voice", "voice", target)
        Spacer(modifier = GlanceModifier.width(12.dp))
        CaptureChip("Stylus", "stylus", target)
        Spacer(modifier = GlanceModifier.width(12.dp))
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
            .padding(4.dp)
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

internal const val CAPTURE_PACKAGE = "com.morogoyo.ideavault"
internal const val CAPTURE_ACTIVITY = "com.morogoyo.ideavault.capture.CaptureActivity"
internal const val MAIN_ACTIVITY = "com.morogoyo.ideavault.MainActivity"
internal const val EXTRA_CAPTURE_MODE = "capture_mode"

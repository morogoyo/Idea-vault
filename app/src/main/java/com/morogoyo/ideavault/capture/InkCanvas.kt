package com.morogoyo.ideavault.capture

import android.graphics.Matrix
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as ComposeStroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.ink.authoring.compose.InProgressStrokes
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke as InkStroke
import com.morogoyo.ideavault.core.capture.PalmRejection
import com.morogoyo.ideavault.core.capture.PointerTool

@Composable
fun InkCanvas(modifier: ComposeModifier = ComposeModifier) {
    Box(modifier = modifier.background(Color(0xFFFFFDF8))) {
        InkAuthoringSurface()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun InkAuthoringSurface() {
    val finished = remember { mutableStateListOf<InkStroke>() }
    val renderer = remember { runCatching { CanvasStrokeRenderer.create() }.getOrNull() }
    val brush = remember {
        runCatching {
            Brush.createWithColorIntArgb(
                family = StockBrushes.pressurePen(),
                colorIntArgb = 0xFF1B1C22.toInt(),
                size = 8f,
                epsilon = 0.1f,
            )
        }.getOrNull()
    }
    if (renderer == null || brush == null) {
        FallbackInkSurface()
        return
    }
    val identity = remember { Matrix() }
    var stylusDown by remember { mutableStateOf(false) }
    var stylusSeen by remember { mutableStateOf(false) }
    Box(
        modifier = ComposeModifier
            .fillMaxSize()
            .pointerInteropFilter { event ->
                val canceled = event.actionMasked == MotionEvent.ACTION_CANCEL ||
                    (event.flags and MotionEvent.FLAG_CANCELED) != 0
                val toolType = event.getToolType(0)
                if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
                    stylusSeen = true
                    stylusDown = event.actionMasked != MotionEvent.ACTION_UP &&
                        event.actionMasked != MotionEvent.ACTION_CANCEL
                }
                val allow = PalmRejection.shouldDrawMotionEvent(
                    toolType = toolType,
                    canceled = canceled,
                    stylusCurrentlyDown = stylusDown,
                    stylusSeenRecently = stylusSeen,
                    fingerDrawingEnabled = false,
                )
                // Consume rejected palm / canceled events so InProgressStrokes never sees them.
                !allow
            },
    ) {
        Canvas(modifier = ComposeModifier.fillMaxSize()) {
            val native = drawContext.canvas.nativeCanvas
            finished.forEach { stroke ->
                renderer.draw(
                    canvas = native,
                    stroke = stroke,
                    strokeToScreenTransform = identity,
                )
            }
        }
        InProgressStrokes(
            defaultBrush = brush,
            onStrokesFinished = { strokes -> finished.addAll(strokes) },
        )
    }
}

@Composable
private fun FallbackInkSurface() {
    val paths = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf(listOf<Offset>()) }
    var stylusSeen by remember { mutableStateOf(false) }
    var stylusDown by remember { mutableStateOf(false) }
    Canvas(
        modifier = ComposeModifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        current = listOf(offset)
                    },
                    onDragEnd = {
                        stylusDown = false
                        if (current.isNotEmpty()) {
                            paths.add(current)
                        }
                        current = emptyList()
                    },
                    onDragCancel = {
                        stylusDown = false
                        current = emptyList()
                    },
                    onDrag = { change, _ ->
                        val tool = when (change.type) {
                            PointerType.Stylus -> PointerTool.STYLUS
                            PointerType.Eraser -> PointerTool.ERASER
                            PointerType.Touch -> PointerTool.FINGER
                            else -> PointerTool.UNKNOWN
                        }
                        if (tool == PointerTool.STYLUS || tool == PointerTool.ERASER) {
                            stylusSeen = true
                            stylusDown = true
                        }
                        val draw = PalmRejection.shouldDraw(
                            tool = tool,
                            stylusCurrentlyDown = stylusDown,
                            stylusSeenRecently = stylusSeen,
                            fingerDrawingEnabled = false,
                        )
                        if (draw) {
                            current = current + change.position
                        }
                        change.consume()
                    },
                )
            },
    ) {
        fun drawPoints(points: List<Offset>) {
            if (points.size < 2) return
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(
                path = path,
                color = Color(0xFF1B1C22),
                style = ComposeStroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        paths.forEach(::drawPoints)
        drawPoints(current)
    }
}

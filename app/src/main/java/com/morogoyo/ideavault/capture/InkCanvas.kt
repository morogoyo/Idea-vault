package com.morogoyo.ideavault.capture

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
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
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as ComposeStroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.ExperimentalComposeUiApi
import com.morogoyo.ideavault.core.InkDocument
import com.morogoyo.ideavault.core.InkPoint
import com.morogoyo.ideavault.core.InkStroke
import com.morogoyo.ideavault.core.capture.PalmRejection
import com.morogoyo.ideavault.core.capture.PointerTool
import com.morogoyo.ideavault.ui.InkCanvasLight
import com.morogoyo.ideavault.ui.InkStrokeLight
import java.io.ByteArrayOutputStream

class InkCanvasController {
    val strokes = mutableStateListOf<InkStroke>()
    var stylusSeen by mutableStateOf(false)
    var stylusDown by mutableStateOf(false)

    fun document(): InkDocument = InkDocument(strokes.toList())

    fun undo() {
        if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex)
    }

    fun clear() {
        strokes.clear()
    }

    fun restore(document: InkDocument) {
        strokes.clear()
        strokes.addAll(document.strokes)
    }

    fun previewPng(width: Int = 720, height: Int = 480): ByteArray {
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        canvas.drawColor(0xFFFFFDF8.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        strokes.forEach { stroke ->
            if (stroke.points.size < 2) return@forEach
            paint.color = stroke.colorArgb
            paint.strokeWidth = stroke.width
            val path = android.graphics.Path()
            path.moveTo(stroke.points.first().x, stroke.points.first().y)
            stroke.points.drop(1).forEach { path.lineTo(it.x, it.y) }
            canvas.drawPath(path, paint)
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun InkCanvas(
    controller: InkCanvasController,
    modifier: ComposeModifier = ComposeModifier,
) {
    var current by remember { mutableStateOf(listOf<InkPoint>()) }
    Box(modifier = modifier.background(InkCanvasLight)) {
        Canvas(
            modifier = ComposeModifier
                .fillMaxSize()
                .pointerInteropFilter { event ->
                    val canceled = event.actionMasked == MotionEvent.ACTION_CANCEL ||
                        (event.flags and MotionEvent.FLAG_CANCELED) != 0
                    val toolType = event.getToolType(0)
                    if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
                        controller.stylusSeen = true
                        controller.stylusDown = event.actionMasked != MotionEvent.ACTION_UP &&
                            event.actionMasked != MotionEvent.ACTION_CANCEL
                    }
                    val allow = PalmRejection.shouldDrawMotionEvent(
                        toolType = toolType,
                        canceled = canceled,
                        stylusCurrentlyDown = controller.stylusDown,
                        stylusSeenRecently = controller.stylusSeen,
                        fingerDrawingEnabled = false,
                    )
                    if (!allow) return@pointerInteropFilter true
                    val pressure = event.pressure.coerceIn(0f, 1f)
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> current = listOf(InkPoint(event.x, event.y, pressure))
                        MotionEvent.ACTION_MOVE -> {
                            val points = current.toMutableList()
                            for (history in 0 until event.historySize) {
                                points += InkPoint(
                                    event.getHistoricalX(history),
                                    event.getHistoricalY(history),
                                    event.getHistoricalPressure(history).coerceIn(0f, 1f),
                                )
                            }
                            points += InkPoint(event.x, event.y, pressure)
                            current = points
                        }
                        MotionEvent.ACTION_UP -> {
                            if (current.size >= 2) {
                                controller.strokes.add(InkStroke(points = current, width = 6f + pressure * 6f))
                            }
                            current = emptyList()
                            controller.stylusDown = false
                        }
                    }
                    true
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            if (!controller.stylusSeen) {
                                current = listOf(InkPoint(offset.x, offset.y))
                            }
                        },
                        onDragEnd = {
                            if (!controller.stylusSeen && current.size >= 2) {
                                controller.strokes.add(InkStroke(points = current))
                            }
                            current = emptyList()
                        },
                        onDragCancel = { current = emptyList() },
                        onDrag = { change, _ ->
                            val tool = when (change.type) {
                                PointerType.Stylus -> PointerTool.STYLUS
                                PointerType.Eraser -> PointerTool.ERASER
                                PointerType.Touch -> PointerTool.FINGER
                                else -> PointerTool.UNKNOWN
                            }
                            if (tool == PointerTool.STYLUS || tool == PointerTool.ERASER) {
                                controller.stylusSeen = true
                                controller.stylusDown = true
                            }
                            val draw = PalmRejection.shouldDraw(
                                tool = tool,
                                stylusCurrentlyDown = controller.stylusDown,
                                stylusSeenRecently = controller.stylusSeen,
                                fingerDrawingEnabled = false,
                            )
                            if (draw && current.isNotEmpty()) {
                                current = current + InkPoint(change.position.x, change.position.y)
                            }
                            change.consume()
                        },
                    )
                },
        ) {
            fun drawStroke(points: List<InkPoint>, color: Color, width: Float) {
                if (points.size < 2) return
                val path = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(
                    path = path,
                    color = color,
                    style = ComposeStroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            controller.strokes.forEach { stroke ->
                drawStroke(stroke.points, Color(stroke.colorArgb), stroke.width)
            }
            drawStroke(current, InkStrokeLight, 8f)
        }
    }
}

@Composable
fun InkPreview(
    document: InkDocument,
    modifier: ComposeModifier = ComposeModifier,
) {
    Canvas(modifier = modifier.background(InkCanvasLight)) {
        document.strokes.forEach { stroke ->
            if (stroke.points.size < 2) return@forEach
            val path = Path().apply {
                moveTo(stroke.points.first().x, stroke.points.first().y)
                stroke.points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(
                path = path,
                color = Color(stroke.colorArgb),
                style = ComposeStroke(width = stroke.width, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

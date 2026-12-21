package com.morogoyo.ideavault.core

data class InkPoint(
    val x: Float,
    val y: Float,
    val pressure: Float = 0.5f,
)

data class InkStroke(
    val points: List<InkPoint>,
    val colorArgb: Int = 0xFF1B1C22.toInt(),
    val width: Float = 8f,
) {
    init {
        require(width > 0f) { "stroke width must be > 0" }
    }
}

data class InkDocument(
    val strokes: List<InkStroke> = emptyList(),
) {
    fun isEmpty(): Boolean = strokes.none { it.points.size >= 2 }

    fun undo(): InkDocument =
        if (strokes.isEmpty()) this else copy(strokes = strokes.dropLast(1))

    fun clear(): InkDocument = InkDocument()
}

/**
 * Compact, dependency-free stroke codec so :core stays pure Kotlin.
 *
 * Format:
 * IVINK1
 * stroke <colorArgb> <width>
 * p <x> <y> <pressure>
 */
object InkCodec {
    private const val HEADER = "IVINK1"

    fun encode(document: InkDocument): String {
        val out = StringBuilder()
        out.append(HEADER).append('\n')
        document.strokes.forEach { stroke ->
            out.append("stroke ")
                .append(stroke.colorArgb)
                .append(' ')
                .append(stroke.width)
                .append('\n')
            stroke.points.forEach { point ->
                out.append("p ")
                    .append(point.x)
                    .append(' ')
                    .append(point.y)
                    .append(' ')
                    .append(point.pressure)
                    .append('\n')
            }
        }
        return out.toString()
    }

    fun decode(payload: String): InkDocument {
        if (payload.isBlank()) return InkDocument()
        val lines = payload.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty() || lines.first() != HEADER) {
            return InkDocument()
        }
        val strokes = mutableListOf<InkStroke>()
        var color = 0xFF1B1C22.toInt()
        var width = 8f
        var points = mutableListOf<InkPoint>()
        var inStroke = false
        fun flush() {
            if (inStroke) {
                strokes += InkStroke(points = points.toList(), colorArgb = color, width = width)
            }
            points = mutableListOf()
        }
        lines.drop(1).forEach { line ->
            val parts = line.split(' ')
            when (parts.firstOrNull()) {
                "stroke" -> {
                    flush()
                    inStroke = true
                    color = parts.getOrNull(1)?.toIntOrNull() ?: color
                    width = parts.getOrNull(2)?.toFloatOrNull() ?: width
                }
                "p" -> {
                    val x = parts.getOrNull(1)?.toFloatOrNull() ?: return@forEach
                    val y = parts.getOrNull(2)?.toFloatOrNull() ?: return@forEach
                    val pressure = parts.getOrNull(3)?.toFloatOrNull() ?: 0.5f
                    points += InkPoint(x, y, pressure)
                }
            }
        }
        flush()
        return InkDocument(strokes)
    }
}

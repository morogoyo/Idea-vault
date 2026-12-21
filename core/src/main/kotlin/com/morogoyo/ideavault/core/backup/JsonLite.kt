package com.morogoyo.ideavault.core.backup

/**
 * Minimal JSON encoder/decoder so :core stays free of Android org.json APIs.
 */
object JsonLite {
    fun stringify(value: Any?): String = buildString { write(value) }

    fun parse(text: String): Any? = Parser(text).parseValue()

    fun parseObject(text: String): Map<String, Any?> {
        val parsed = parse(text)
        require(parsed is Map<*, *>) { "JSON root must be an object" }
        @Suppress("UNCHECKED_CAST")
        return parsed as Map<String, Any?>
    }

    private fun StringBuilder.write(value: Any?) {
        when (value) {
            null -> append("null")
            is Boolean -> append(value.toString())
            is Int, is Long, is Short, is Byte -> append(value.toString())
            is Float, is Double -> append(value.toString())
            is String -> writeString(value)
            is Map<*, *> -> {
                append('{')
                value.entries.forEachIndexed { index, entry ->
                    if (index > 0) append(',')
                    writeString(entry.key.toString())
                    append(':')
                    write(entry.value)
                }
                append('}')
            }
            is Iterable<*> -> {
                append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) append(',')
                    write(item)
                }
                append(']')
            }
            is Array<*> -> write(value.toList())
            else -> writeString(value.toString())
        }
    }

    private fun StringBuilder.writeString(value: String) {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun parseValue(): Any? {
            skipWs()
            require(index < text.length) { "unexpected end of JSON" }
            return when (val ch = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> error("unexpected JSON character '$ch'")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = linkedMapOf<String, Any?>()
            skipWs()
            if (peek('}')) {
                index++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                expect(':')
                map[key] = parseValue()
                skipWs()
                when {
                    peek(',') -> index++
                    peek('}') -> {
                        index++
                        return map
                    }
                    else -> error("expected ',' or '}' in JSON object")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWs()
            if (peek(']')) {
                index++
                return list
            }
            while (true) {
                list += parseValue()
                skipWs()
                when {
                    peek(',') -> index++
                    peek(']') -> {
                        index++
                        return list
                    }
                    else -> error("expected ',' or ']' in JSON array")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (index < text.length) {
                val ch = text[index++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        require(index < text.length) { "unterminated JSON escape" }
                        when (val escaped = text[index++]) {
                            '"', '\\', '/' -> out.append(escaped)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(index + 4 <= text.length) { "invalid JSON unicode escape" }
                                val hex = text.substring(index, index + 4)
                                out.append(hex.toInt(16).toChar())
                                index += 4
                            }
                            else -> error("invalid JSON escape")
                        }
                    }
                    else -> out.append(ch)
                }
            }
            error("unterminated JSON string")
        }

        private fun parseNumber(): Number {
            val start = index
            if (peek('-')) index++
            while (index < text.length && text[index].isDigit()) index++
            var isFloat = false
            if (peek('.')) {
                isFloat = true
                index++
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                isFloat = true
                index++
                if (peek('+') || peek('-')) index++
                while (index < text.length && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        private fun literal(token: String, value: Any?): Any? {
            require(text.startsWith(token, index)) { "invalid JSON literal" }
            index += token.length
            return value
        }

        private fun skipWs() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        private fun expect(ch: Char) {
            skipWs()
            require(index < text.length && text[index] == ch) { "expected '$ch' in JSON" }
            index++
        }

        private fun peek(ch: Char): Boolean = index < text.length && text[index] == ch
    }
}

fun Map<String, Any?>.jsonString(key: String): String = this[key]?.toString().orEmpty()

fun Map<String, Any?>.jsonStringOrNull(key: String): String? =
    this[key]?.toString()?.takeIf { it.isNotEmpty() && it != "null" }

fun Map<String, Any?>.jsonLong(key: String): Long = when (val value = this[key]) {
    is Number -> value.toLong()
    is String -> value.toLong()
    else -> 0L
}

fun Map<String, Any?>.jsonLongOrNull(key: String): Long? = when (val value = this[key]) {
    null -> null
    is Number -> value.toLong()
    is String -> value.toLongOrNull()
    else -> null
}

fun Map<String, Any?>.jsonBoolean(key: String): Boolean = when (val value = this[key]) {
    is Boolean -> value
    is String -> value.equals("true", ignoreCase = true)
    else -> false
}

@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.jsonObject(key: String): Map<String, Any?>? =
    this[key] as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.jsonList(key: String): List<Any?> =
    (this[key] as? List<Any?>) ?: emptyList()

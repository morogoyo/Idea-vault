package com.morogoyo.ideavault.core.backup

import java.security.SecureRandom

/**
 * 128-bit recovery key encoded as Crockford Base32 in 8 groups of 4.
 */
object RecoveryKey {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val GROUP_COUNT: Int = 8
    const val GROUP_SIZE: Int = 4
    const val ENTROPY_BYTES: Int = 20

    fun generate(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(ENTROPY_BYTES).also { random.nextBytes(it) }
        return format(encode(bytes))
    }

    fun normalize(input: String): String {
        val compact = input.uppercase()
            .replace("-", "")
            .replace(" ", "")
            .map { ch ->
                when (ch) {
                    'I', 'L' -> '1'
                    'O' -> '0'
                    else -> ch
                }
            }
            .joinToString(separator = "")
        require(compact.length == GROUP_COUNT * GROUP_SIZE) { "recovery key must be 32 Crockford characters" }
        require(compact.all { it in ALPHABET }) { "recovery key contains invalid characters" }
        return compact
    }

    fun format(compact: String): String =
        normalize(compact).chunked(GROUP_SIZE).joinToString(separator = "-")

    fun groups(formatted: String): List<String> = format(formatted).split("-")

    private fun encode(bytes: ByteArray): String {
        val bits = StringBuilder()
        bytes.forEach { byte ->
            bits.append((byte.toInt() and 0xFF).toString(2).padStart(8, '0'))
        }
        while (bits.length % 5 != 0) bits.append('0')
        return bits.chunked(5).joinToString(separator = "") { chunk ->
            ALPHABET[chunk.padStart(5, '0').toInt(2)].toString()
        }.take(GROUP_COUNT * GROUP_SIZE)
    }
}

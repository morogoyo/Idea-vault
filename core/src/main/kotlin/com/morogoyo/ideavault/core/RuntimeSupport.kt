package com.morogoyo.ideavault.core

import java.security.MessageDigest
import java.util.UUID

fun interface Clock {
    fun nowEpochMs(): Long
}

object SystemClock : Clock {
    override fun nowEpochMs(): Long = System.currentTimeMillis()
}

fun interface IdGenerator {
    fun nextId(): String
}

object UuidIdGenerator : IdGenerator {
    override fun nextId(): String = UUID.randomUUID().toString()
}

object ContentHash {
    fun sha256Hex(bytes: ByteArray): BlobHash {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
        return BlobHash(hex)
    }
}

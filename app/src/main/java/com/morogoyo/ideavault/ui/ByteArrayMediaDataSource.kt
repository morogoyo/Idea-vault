package com.morogoyo.ideavault.ui

import android.media.MediaDataSource

class ByteArrayMediaDataSource(
    private val data: ByteArray,
) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position < 0 || position >= data.size) return -1
        val start = position.toInt()
        val length = minOf(size, data.size - start)
        System.arraycopy(data, start, buffer, offset, length)
        return length
    }

    override fun getSize(): Long = data.size.toLong()

    override fun close() {
        data.fill(0)
    }
}

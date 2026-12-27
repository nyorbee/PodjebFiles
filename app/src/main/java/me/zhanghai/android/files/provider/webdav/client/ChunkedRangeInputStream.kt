/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.webdav.client

import java.io.IOException
import java.io.InputStream

/**
 * Reads a file from its beginning in chunks, so that the server doesn't send (and decrypt) the whole
 * file when we only need the first part of it.
 */
class ChunkedRangeInputStream(
    private val chunkSize: Int,
    private val openRange: (offset: Long, size: Int) -> InputStream
) : InputStream() {
    private var chunk: InputStream? = null
    private var chunkRemaining = 0
    private var position = 0L
    private var isEnd = false

    @Throws(IOException::class)
    override fun read(): Int {
        val buffer = ByteArray(1)
        return if (read(buffer, 0, 1) == -1) -1 else buffer[0].toInt() and 0xFF
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) {
            return 0
        }
        if (isEnd) {
            return -1
        }
        if (chunkRemaining == 0) {
            chunk?.close()
            chunk = null
            chunk = openRange(position, chunkSize)
            chunkRemaining = chunkSize
        }
        val size = chunk!!.read(buffer, offset, length.coerceAtMost(chunkRemaining))
        if (size == -1) {
            // The file ended before the end of the chunk.
            isEnd = true
            return -1
        }
        chunkRemaining -= size
        position += size
        return size
    }

    @Throws(IOException::class)
    override fun close() {
        chunk?.close()
        chunk = null
        isEnd = true
    }
}

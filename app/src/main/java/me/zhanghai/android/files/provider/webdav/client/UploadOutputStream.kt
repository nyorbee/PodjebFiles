/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.webdav.client

import me.zhanghai.android.files.provider.common.AbortableOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Uploads a file so that the server always knows how much data it should get, because some servers
 * store an empty file otherwise.
 *
 * A small file is sent at once. A larger file is sent in chunks if the server supports it, which also
 * works when something in front of the server limits the size of a request. The stored size is checked
 * in the end, so that a file is never moved to the server without having arrived there.
 */
class UploadOutputStream(
    private val uploader: Uploader,
    private val chunkSize: Int
) : AbortableOutputStream() {
    private var buffer = ByteArray(INITIAL_BUFFER_SIZE.coerceAtMost(chunkSize))
    private var bufferSize = 0
    private var totalSize = 0L

    private var chunkedUpload: ChunkedUpload? = null
    private var streamingOutputStream: OutputStream? = null

    private var hasFailed = false
    private var isClosed = false

    @Throws(IOException::class)
    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    @Throws(IOException::class)
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (isClosed) {
            throw IOException("Stream closed")
        }
        // Don't let close() store an incomplete file.
        val hadFailed = hasFailed
        hasFailed = true
        if (hadFailed) {
            throw IOException("An earlier write has failed")
        }
        var offset = off
        var remaining = len
        while (remaining > 0) {
            val streamingOutputStream = streamingOutputStream
            if (streamingOutputStream != null) {
                streamingOutputStream.write(b, offset, remaining)
                totalSize += remaining
                break
            }
            if (bufferSize == chunkSize) {
                sendFullBuffer()
                continue
            }
            val size = remaining.coerceAtMost(chunkSize - bufferSize)
            ensureBufferCapacity(bufferSize + size)
            System.arraycopy(b, offset, buffer, bufferSize, size)
            bufferSize += size
            totalSize += size
            offset += size
            remaining -= size
        }
        hasFailed = false
    }

    private fun ensureBufferCapacity(capacity: Int) {
        if (buffer.size < capacity) {
            val newSize = (buffer.size.toLong() * 2).coerceIn(capacity.toLong(), chunkSize.toLong())
            buffer = buffer.copyOf(newSize.toInt())
        }
    }

    private fun sendFullBuffer() {
        val chunkedUpload = chunkedUpload ?: uploader.startChunks()?.also { chunkedUpload = it }
        if (chunkedUpload != null) {
            chunkedUpload.putChunk(buffer, bufferSize)
        } else {
            uploader.openStreaming().also { streamingOutputStream = it }
                .write(buffer, 0, bufferSize)
            buffer = ByteArray(0)
        }
        bufferSize = 0
    }

    @Throws(IOException::class)
    override fun close() {
        if (isClosed) {
            return
        }
        if (hasFailed) {
            abort()
            return
        }
        isClosed = true
        val chunkedUpload = chunkedUpload
        val streamingOutputStream = streamingOutputStream
        when {
            chunkedUpload != null -> {
                var successful = false
                try {
                    if (bufferSize > 0) {
                        chunkedUpload.putChunk(buffer, bufferSize)
                    }
                    chunkedUpload.finish(totalSize)
                    successful = true
                } finally {
                    if (!successful) {
                        chunkedUpload.abort()
                    }
                }
            }
            streamingOutputStream != null -> streamingOutputStream.close()
            else -> uploader.putWhole(buffer, bufferSize)
        }
        buffer = ByteArray(0)
        val storedSize = uploader.getStoredSize()
        if (storedSize != null && storedSize != totalSize) {
            throw IOException(
                "The server only stored $storedSize of $totalSize bytes, the upload has failed"
            )
        }
        uploader.onUploaded()
    }

    override fun abort() {
        if (isClosed) {
            return
        }
        isClosed = true
        buffer = ByteArray(0)
        chunkedUpload?.abort()
        try {
            streamingOutputStream?.close()
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    /** All methods throw [IOException] upon failure. */
    interface Uploader {
        fun putWhole(data: ByteArray, size: Int)

        /** @return `null` if the server doesn't support chunks */
        fun startChunks(): ChunkedUpload?

        /** For sending a large file to a server that doesn't support chunks. */
        fun openStreaming(): OutputStream

        /** @return `null` if the server doesn't tell */
        fun getStoredSize(): Long?

        fun onUploaded()
    }

    interface ChunkedUpload {
        fun putChunk(data: ByteArray, size: Int)

        fun finish(totalSize: Long)

        /** Must not throw. */
        fun abort()
    }

    companion object {
        private const val INITIAL_BUFFER_SIZE = 64 * 1024
    }
}

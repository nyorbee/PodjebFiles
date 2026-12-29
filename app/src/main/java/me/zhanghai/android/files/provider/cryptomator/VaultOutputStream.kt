/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import me.zhanghai.android.files.provider.common.AbortableOutputStream
import me.zhanghai.android.files.provider.common.abortIfSupported
import org.cryptomator.cryptolib.api.FileHeader
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer

/**
 * Encrypts a file.
 *
 * @param onFinished called with the size after everything was written, and before [close] returns
 * @param onAborted called when the file is incomplete
 */
class VaultOutputStream(
    private val outputStream: OutputStream,
    private val cryptor: VaultCryptor,
    private val onFinished: (Long) -> Unit,
    private val onAborted: () -> Unit
) : AbortableOutputStream() {
    private var header: FileHeader? = null
    private val chunk = ByteBuffer.allocate(cryptor.cleartextChunkSize)
    private var chunkIndex = 0L

    var size = 0L
        private set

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
        if (hasFailed) {
            throw IOException("An earlier write has failed")
        }
        hasFailed = true
        var offset = off
        var remaining = len
        while (remaining > 0) {
            if (!chunk.hasRemaining()) {
                writeChunk()
            }
            val chunkSize = remaining.coerceAtMost(chunk.remaining())
            chunk.put(b, offset, chunkSize)
            offset += chunkSize
            remaining -= chunkSize
            size += chunkSize
        }
        hasFailed = false
    }

    private fun writeChunk() {
        val header = writeHeader()
        chunk.flip()
        outputStream.write(cryptor.encryptChunk(header, chunkIndex, chunk))
        ++chunkIndex
        chunk.clear()
    }

    private fun writeHeader(): FileHeader =
        header ?: cryptor.createHeader().also {
            outputStream.write(cryptor.encryptHeader(it))
            header = it
        }

    private fun OutputStream.write(buffer: ByteBuffer) {
        write(buffer.array(), buffer.arrayOffset() + buffer.position(), buffer.remaining())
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
        var successful = false
        try {
            // An empty file only has a header.
            writeHeader()
            if (chunk.position() > 0) {
                writeChunk()
            }
            outputStream.close()
            successful = true
        } finally {
            if (!successful) {
                abort()
            }
        }
        isClosed = true
        onFinished(size)
    }

    override fun abort() {
        if (isClosed) {
            return
        }
        isClosed = true
        outputStream.abortIfSupported()
        try {
            outputStream.close()
        } catch (e: IOException) {
            e.printStackTrace()
        }
        onAborted()
    }
}

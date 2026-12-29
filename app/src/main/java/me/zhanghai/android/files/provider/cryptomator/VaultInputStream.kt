/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import org.cryptomator.cryptolib.api.FileHeader
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/** Decrypts a file from its beginning, and checks every part of it. */
class VaultInputStream(
    private val inputStream: InputStream,
    private val cryptor: VaultCryptor
) : InputStream() {
    private var header: FileHeader? = null
    private var chunk: ByteBuffer = ByteBuffer.allocate(0)
    private var nextChunkIndex = 0L
    private var isEndOfFile = false

    @Throws(IOException::class)
    override fun read(): Int = if (ensureChunk()) chunk.get().toInt() and 0xFF else -1

    @Throws(IOException::class)
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) {
            return 0
        }
        if (!ensureChunk()) {
            return -1
        }
        val size = len.coerceAtMost(chunk.remaining())
        chunk.get(b, off, size)
        return size
    }

    override fun available(): Int = chunk.remaining()

    private fun ensureChunk(): Boolean {
        while (!chunk.hasRemaining()) {
            if (isEndOfFile) {
                return false
            }
            val header = header ?: cryptor.readHeader(::readFully).also { header = it }
            val newChunk = cryptor.readChunk(header, nextChunkIndex, ::readFully)
            if (newChunk != null) {
                chunk = newChunk
                ++nextChunkIndex
            } else {
                isEndOfFile = true
            }
        }
        return true
    }

    private fun readFully(buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            val size = inputStream.read(
                buffer.array(), buffer.arrayOffset() + buffer.position(), buffer.remaining()
            )
            if (size == -1) {
                break
            }
            buffer.position(buffer.position() + size)
        }
    }

    @Throws(IOException::class)
    override fun close() {
        inputStream.close()
    }
}

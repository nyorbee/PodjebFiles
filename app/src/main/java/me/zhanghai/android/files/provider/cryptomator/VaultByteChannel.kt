/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import java8.nio.channels.SeekableByteChannel
import org.cryptomator.cryptolib.api.FileHeader
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.NonWritableChannelException

/** Decrypts any part of a file, so that films can be played without downloading them. */
class VaultByteChannel(
    private val channel: SeekableByteChannel,
    private val cryptor: VaultCryptor
) : SeekableByteChannel {
    private val lock = Any()

    private var position = 0L
    private var header: FileHeader? = null
    private var chunk: ByteBuffer? = null
    private var chunkIndex = -1L

    @Throws(IOException::class)
    override fun read(destination: ByteBuffer): Int =
        synchronized(lock) {
            var totalSize = 0
            while (destination.hasRemaining()) {
                val chunk = getChunk(position / cryptor.cleartextChunkSize) ?: break
                val offset = (position % cryptor.cleartextChunkSize).toInt()
                if (offset >= chunk.limit()) {
                    break
                }
                val source = chunk.duplicate()
                source.position(offset)
                source.limit(offset + destination.remaining().coerceAtMost(source.remaining()))
                val size = source.remaining()
                destination.put(source)
                position += size
                totalSize += size
            }
            if (totalSize > 0 || !destination.hasRemaining()) totalSize else -1
        }

    private fun getChunk(index: Long): ByteBuffer? {
        if (index == chunkIndex) {
            return chunk
        }
        val header = header ?: run {
            channel.position(0)
            cryptor.readHeader(::readFully).also { header = it }
        }
        channel.position(cryptor.getChunkPosition(index))
        return cryptor.readChunk(header, index, ::readFully).also {
            chunk = it
            chunkIndex = index
        }
    }

    private fun readFully(buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) == -1) {
                break
            }
        }
    }

    override fun position(): Long = synchronized(lock) { position }

    override fun position(newPosition: Long): SeekableByteChannel {
        require(newPosition >= 0) { "Negative position $newPosition" }
        synchronized(lock) { position = newPosition }
        return this
    }

    @Throws(IOException::class)
    override fun size(): Long = cryptor.getCleartextSize(channel.size())

    override fun write(source: ByteBuffer): Int {
        throw NonWritableChannelException()
    }

    override fun truncate(size: Long): SeekableByteChannel {
        throw NonWritableChannelException()
    }

    override fun isOpen(): Boolean = channel.isOpen

    @Throws(IOException::class)
    override fun close() {
        channel.close()
    }
}

/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import java8.nio.channels.SeekableByteChannel
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.NonReadableChannelException

/** Can only write a file from its beginning to its end. */
class VaultWriteByteChannel(
    private val outputStream: VaultOutputStream
) : SeekableByteChannel {
    private val lock = Any()

    private var position = 0L
    private var isOpen = true

    override fun read(destination: ByteBuffer): Int {
        throw NonReadableChannelException()
    }

    @Throws(IOException::class)
    override fun write(source: ByteBuffer): Int =
        synchronized(lock) {
            if (position != outputStream.size) {
                throw IOException("Files in a vault can only be written from beginning to end")
            }
            val bytes = ByteArray(source.remaining())
            source.get(bytes)
            outputStream.write(bytes)
            position += bytes.size
            bytes.size
        }

    override fun position(): Long = synchronized(lock) { position }

    override fun position(newPosition: Long): SeekableByteChannel {
        synchronized(lock) { position = newPosition }
        return this
    }

    override fun size(): Long = synchronized(lock) { outputStream.size }

    @Throws(IOException::class)
    override fun truncate(size: Long): SeekableByteChannel {
        synchronized(lock) {
            if (size < outputStream.size) {
                throw IOException("Files in a vault can only be written from beginning to end")
            }
        }
        return this
    }

    override fun isOpen(): Boolean = synchronized(lock) { isOpen }

    @Throws(IOException::class)
    override fun close() {
        synchronized(lock) {
            isOpen = false
            outputStream.close()
        }
    }
}

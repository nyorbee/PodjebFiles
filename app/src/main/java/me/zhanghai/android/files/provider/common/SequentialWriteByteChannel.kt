/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.common

import java8.nio.channels.SeekableByteChannel
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonReadableChannelException

/**
 * A channel for files that can only be written as a whole, from the beginning to the end.
 *
 * After anything else was attempted, the file is incomplete. Then [close] aborts the output stream,
 * so that the old file isn't replaced, and throws.
 */
class SequentialWriteByteChannel(private val outputStream: OutputStream) : SeekableByteChannel {
    private val lock = Any()

    private var position = 0L
    private var size = 0L
    private var hasFailed = false
    private var isOpen = true

    override fun read(destination: ByteBuffer): Int {
        throw NonReadableChannelException()
    }

    @Throws(IOException::class)
    override fun write(source: ByteBuffer): Int =
        synchronized(lock) {
            ensureOpen()
            if (hasFailed || position != size) {
                hasFailed = true
                throw IOException(MESSAGE)
            }
            val bytes = ByteArray(source.remaining())
            source.get(bytes)
            hasFailed = true
            outputStream.write(bytes)
            hasFailed = false
            position += bytes.size
            size = position
            bytes.size
        }

    override fun position(): Long = synchronized(lock) { position }

    override fun position(newPosition: Long): SeekableByteChannel {
        synchronized(lock) { position = newPosition }
        return this
    }

    override fun size(): Long = synchronized(lock) { size }

    @Throws(IOException::class)
    override fun truncate(size: Long): SeekableByteChannel {
        synchronized(lock) {
            ensureOpen()
            if (size < this.size) {
                hasFailed = true
                throw IOException(MESSAGE)
            }
        }
        return this
    }

    override fun isOpen(): Boolean = synchronized(lock) { isOpen }

    @Throws(IOException::class)
    override fun close() {
        synchronized(lock) {
            if (!isOpen) {
                return
            }
            isOpen = false
            if (hasFailed) {
                outputStream.abortIfSupported()
                outputStream.close()
                throw IOException("The file wasn't written completely")
            }
            outputStream.close()
        }
    }

    /** Leaves the old file as it was, if that is supported. */
    fun abort() {
        synchronized(lock) { hasFailed = true }
        try {
            close()
        } catch (e: IOException) {
            // Always thrown.
        }
    }

    @Throws(ClosedChannelException::class)
    private fun ensureOpen() {
        if (!isOpen) {
            throw ClosedChannelException()
        }
    }

    companion object {
        private const val MESSAGE = "This file can only be written from beginning to end"
    }
}

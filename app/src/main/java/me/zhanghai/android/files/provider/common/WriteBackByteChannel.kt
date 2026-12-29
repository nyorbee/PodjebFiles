/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.common

import java8.nio.channels.SeekableByteChannel
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.StandardOpenOption
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Allows reading and changing any part of a file that can only be written as a whole, by working on
 * a temporary copy that is written back in [close].
 *
 * The temporary file is deleted as soon as it was opened, so that nobody can find it and nothing is
 * left even if the app is killed.
 *
 * @param isAppend whether everything is written to the end of the file, regardless of the position
 */
class WriteBackByteChannel(
    private val path: Path,
    isTruncated: Boolean,
    private val isAppend: Boolean,
    temporaryDirectory: File
) : SeekableByteChannel {
    private val lock = Any()

    private val randomAccessFile: RandomAccessFile
    private var isChanged = isTruncated
    private var isOpen = true

    init {
        val temporaryFile = File.createTempFile("write_back", null, temporaryDirectory)
        randomAccessFile = try {
            RandomAccessFile(temporaryFile, "rw")
        } finally {
            temporaryFile.delete()
        }
        if (!isTruncated) {
            var successful = false
            try {
                Files.newInputStream(path).use { inputStream ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val size = inputStream.read(buffer)
                        if (size == -1) {
                            break
                        }
                        randomAccessFile.write(buffer, 0, size)
                    }
                }
                randomAccessFile.seek(0)
                successful = true
            } finally {
                if (!successful) {
                    randomAccessFile.close()
                }
            }
        }
    }

    @Throws(IOException::class)
    override fun read(destination: ByteBuffer): Int =
        synchronized(lock) { randomAccessFile.channel.read(destination) }

    @Throws(IOException::class)
    override fun write(source: ByteBuffer): Int =
        synchronized(lock) {
            isChanged = true
            val channel = randomAccessFile.channel
            if (isAppend) {
                channel.position(channel.size())
            }
            channel.write(source)
        }

    @Throws(IOException::class)
    override fun position(): Long = synchronized(lock) { randomAccessFile.channel.position() }

    @Throws(IOException::class)
    override fun position(newPosition: Long): SeekableByteChannel {
        synchronized(lock) { randomAccessFile.channel.position(newPosition) }
        return this
    }

    @Throws(IOException::class)
    override fun size(): Long = synchronized(lock) { randomAccessFile.channel.size() }

    @Throws(IOException::class)
    override fun truncate(size: Long): SeekableByteChannel {
        synchronized(lock) {
            isChanged = true
            randomAccessFile.channel.truncate(size)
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
            randomAccessFile.use {
                if (isChanged) {
                    writeBackWithRetry()
                }
            }
        }
    }

    /** Leaves the file as it was. */
    fun abort() {
        synchronized(lock) { isChanged = false }
        close()
    }

    /** The other app can't be told about an error anymore, so don't give up too early. */
    private fun writeBackWithRetry() {
        var retryCount = 0
        while (true) {
            try {
                writeBack()
                return
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                if (retryCount == MAX_RETRY_COUNT) {
                    throw e
                }
                e.printStackTrace()
                ++retryCount
                Thread.sleep(retryDelayMillis)
            }
        }
    }

    private fun writeBack() {
        randomAccessFile.seek(0)
        val outputStream = Files.newOutputStream(
            path, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE
        )
        var successful = false
        try {
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val size = randomAccessFile.read(buffer)
                if (size == -1) {
                    break
                }
                outputStream.write(buffer, 0, size)
            }
            successful = true
        } finally {
            if (!successful) {
                outputStream.abortIfSupported()
            }
            outputStream.close()
        }
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val MAX_RETRY_COUNT = 2

        internal var retryDelayMillis = 2000L
    }
}

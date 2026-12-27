/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.coil

import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.app.application
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Keeps thumbnails of remote files on the device, so that they are only read once. */
object RemoteThumbnailCache {
    private const val MAX_SIZE = 64L * 1024 * 1024
    private const val TRIMMED_SIZE = MAX_SIZE * 3 / 4
    private const val PUT_COUNT_PER_TRIM = 50

    private val directory: File
        get() = File(application.cacheDir, "remote_thumbnails")

    private var putCount = 0

    /** A new version of the file has a different time or size, and thus a different cache file. */
    private fun getFile(path: Path, attributes: BasicFileAttributes): File {
        val key = "${path.toUri()}\n${attributes.lastModifiedTime().toMillis()}\n${attributes.size()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(directory, digest.joinToString("") { "%02x".format(it) })
    }

    /** @return an empty file when we already know that there is no thumbnail. */
    fun get(path: Path, attributes: BasicFileAttributes): File? =
        getFile(path, attributes).takeIf { it.isFile }?.also {
            it.setLastModified(System.currentTimeMillis())
        }

    /** @param data `null` for remembering that there is no thumbnail */
    @Throws(IOException::class)
    fun put(path: Path, attributes: BasicFileAttributes, data: ByteArray?): File {
        val file = getFile(path, attributes)
        synchronized(this) {
            directory.mkdirs()
            val temporaryFile = File.createTempFile("tmp", null, directory)
            temporaryFile.writeBytes(data ?: ByteArray(0))
            if (!temporaryFile.renameTo(file)) {
                temporaryFile.delete()
                throw IOException("Cannot rename to $file")
            }
            if (putCount % PUT_COUNT_PER_TRIM == 0) {
                trim()
            }
            ++putCount
        }
        return file
    }

    private fun trim() {
        val files = directory.listFiles() ?: return
        var size = files.sumOf { it.length() }
        if (size <= MAX_SIZE) {
            return
        }
        for (file in files.sortedBy { it.lastModified() }) {
            if (size <= TRIMMED_SIZE) {
                break
            }
            size -= file.length()
            file.delete()
        }
    }
}

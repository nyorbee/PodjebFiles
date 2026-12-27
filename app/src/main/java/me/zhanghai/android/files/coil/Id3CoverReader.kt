/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.coil

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Reads the cover from the ID3v2 tag at the beginning of an MP3 file.
 *
 * MediaMetadataRetriever also looks at other places in the file, which takes many requests when the
 * file is on a server. This only reads the tag, from the beginning to the end.
 */
object Id3CoverReader {
    private const val HEADER_SIZE = 10
    private const val MAX_TAG_SIZE = 16 * 1024 * 1024
    private const val PICTURE_TYPE_FRONT_COVER = 3

    /** @return the image file, or `null` if there is no cover. */
    @Throws(IOException::class)
    fun read(inputStream: InputStream): ByteArray? {
        val header = ByteArray(HEADER_SIZE)
        if (!inputStream.readFullyOrFalse(header)) {
            return null
        }
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte()
            || header[2] != '3'.code.toByte()) {
            return null
        }
        val version = header.uByteAt(3)
        if (version !in 2..4) {
            return null
        }
        val flags = header.uByteAt(5)
        val tagSize = header.syncSafeIntAt(6)
        if (tagSize <= 0 || tagSize > MAX_TAG_SIZE) {
            return null
        }
        var tag = ByteArray(tagSize)
        if (!inputStream.readFullyOrFalse(tag)) {
            return null
        }
        // In version 4 this is done for each frame instead.
        if (flags and 0x80 != 0 && version < 4) {
            tag = tag.removeUnsynchronization()
        }
        var position = 0
        if (flags and 0x40 != 0 && version >= 3) {
            if (tag.size < 4) {
                return null
            }
            position = if (version == 3) 4 + tag.intAt(0) else tag.syncSafeIntAt(0)
        }
        return findCover(tag, position, version)
    }

    private fun findCover(tag: ByteArray, startPosition: Int, version: Int): ByteArray? {
        val idSize = if (version == 2) 3 else 4
        val frameHeaderSize = if (version == 2) 6 else 10
        val pictureId = if (version == 2) "PIC" else "APIC"
        var firstPicture: ByteArray? = null
        var position = startPosition
        while (position >= 0 && position + frameHeaderSize <= tag.size) {
            if (tag[position] == 0.toByte()) {
                // Padding.
                break
            }
            val id = String(tag, position, idSize, Charsets.ISO_8859_1)
            val size = when (version) {
                2 -> (tag.uByteAt(position + 3) shl 16) or (tag.uByteAt(position + 4) shl 8) or
                    tag.uByteAt(position + 5)
                3 -> tag.intAt(position + 4)
                else -> tag.syncSafeIntAt(position + 4)
            }
            val dataPosition = position + frameHeaderSize
            if (size < 0 || size > tag.size - dataPosition) {
                break
            }
            if (id == pictureId) {
                val formatFlags = if (version == 2) 0 else tag.uByteAt(position + 9)
                val frame = getFrameData(tag, dataPosition, size, formatFlags, version)
                val picture = frame?.let { parsePicture(it, version) }
                if (picture != null) {
                    val (type, data) = picture
                    if (type == PICTURE_TYPE_FRONT_COVER) {
                        return data
                    }
                    if (firstPicture == null) {
                        firstPicture = data
                    }
                }
            }
            position = dataPosition + size
        }
        return firstPicture
    }

    private fun getFrameData(
        tag: ByteArray,
        position: Int,
        size: Int,
        formatFlags: Int,
        version: Int
    ): ByteArray? {
        var data = tag.copyOfRange(position, position + size)
        when (version) {
            3 -> {
                // Compressed or encrypted.
                if (formatFlags and 0xC0 != 0) {
                    return null
                }
                if (formatFlags and 0x20 != 0) {
                    data = data.dropFirst(1)
                }
            }
            4 -> {
                if (formatFlags and 0x0C != 0) {
                    return null
                }
                if (formatFlags and 0x40 != 0) {
                    data = data.dropFirst(1)
                }
                if (formatFlags and 0x01 != 0) {
                    data = data.dropFirst(4)
                }
                if (formatFlags and 0x02 != 0) {
                    data = data.removeUnsynchronization()
                }
            }
        }
        return data
    }

    private fun parsePicture(frame: ByteArray, version: Int): Pair<Int, ByteArray>? {
        if (frame.isEmpty()) {
            return null
        }
        val encoding = frame.uByteAt(0)
        var position = 1
        if (version == 2) {
            // The image format is always 3 characters.
            position += 3
        } else {
            while (position < frame.size && frame[position] != 0.toByte()) {
                ++position
            }
            ++position
        }
        if (position >= frame.size) {
            return null
        }
        val type = frame.uByteAt(position)
        ++position
        // Skip the description.
        if (encoding == 1 || encoding == 2) {
            while (position + 1 < frame.size
                && !(frame[position] == 0.toByte() && frame[position + 1] == 0.toByte())) {
                position += 2
            }
            position += 2
        } else {
            while (position < frame.size && frame[position] != 0.toByte()) {
                ++position
            }
            ++position
        }
        if (position >= frame.size) {
            return null
        }
        return type to frame.copyOfRange(position, frame.size)
    }

    private fun InputStream.readFullyOrFalse(buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val size = read(buffer, offset, buffer.size - offset)
            if (size == -1) {
                return false
            }
            offset += size
        }
        return true
    }

    private fun ByteArray.removeUnsynchronization(): ByteArray {
        val outputStream = ByteArrayOutputStream(size)
        var index = 0
        while (index < size) {
            val byte = this[index]
            outputStream.write(byte.toInt())
            if (byte == 0xFF.toByte() && index + 1 < size && this[index + 1] == 0.toByte()) {
                ++index
            }
            ++index
        }
        return outputStream.toByteArray()
    }

    private fun ByteArray.dropFirst(count: Int): ByteArray =
        copyOfRange(count.coerceAtMost(size), size)

    private fun ByteArray.uByteAt(index: Int): Int = this[index].toInt() and 0xFF

    private fun ByteArray.intAt(index: Int): Int =
        (uByteAt(index) shl 24) or (uByteAt(index + 1) shl 16) or (uByteAt(index + 2) shl 8) or
            uByteAt(index + 3)

    private fun ByteArray.syncSafeIntAt(index: Int): Int =
        ((uByteAt(index) and 0x7F) shl 21) or ((uByteAt(index + 1) and 0x7F) shl 14) or
            ((uByteAt(index + 2) and 0x7F) shl 7) or (uByteAt(index + 3) and 0x7F)
}

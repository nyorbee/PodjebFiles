/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import android.os.Parcelable
import java8.nio.file.Path
import java8.nio.file.attribute.FileTime
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.provider.common.AbstractBasicFileAttributes
import me.zhanghai.android.files.provider.common.BasicFileType
import me.zhanghai.android.files.provider.common.EPOCH
import me.zhanghai.android.files.provider.common.FileTimeParceler

@Parcelize
internal data class CryptomatorFileAttributes(
    override val lastModifiedTime: @WriteWith<FileTimeParceler> FileTime,
    override val lastAccessTime: @WriteWith<FileTimeParceler> FileTime,
    override val creationTime: @WriteWith<FileTimeParceler> FileTime,
    override val type: BasicFileType,
    override val size: Long,
    override val fileKey: Parcelable
) : AbstractBasicFileAttributes() {
    companion object {
        fun from(entry: VaultReader.Entry, path: Path): CryptomatorFileAttributes {
            val lastModifiedTime = entry.lastModifiedTime ?: FileTime::class.EPOCH
            return CryptomatorFileAttributes(
                lastModifiedTime, lastModifiedTime, entry.creationTime ?: lastModifiedTime,
                if (entry.isDirectory) BasicFileType.DIRECTORY else BasicFileType.REGULAR_FILE,
                entry.size, path as Parcelable
            )
        }
    }
}

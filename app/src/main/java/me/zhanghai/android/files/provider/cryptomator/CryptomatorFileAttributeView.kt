/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import java.io.IOException
import java8.nio.file.attribute.BasicFileAttributeView
import java8.nio.file.attribute.FileTime

internal class CryptomatorFileAttributeView(
    private val path: CryptomatorPath
) : BasicFileAttributeView {
    override fun name(): String = NAME

    @Throws(IOException::class)
    override fun readAttributes(): CryptomatorFileAttributes =
        CryptomatorFileAttributes.from(
            path.fileSystem.reader.getEntry(path.vaultNames), path.toAbsolutePath().normalize()
        )

    override fun setTimes(
        lastModifiedTime: FileTime?,
        lastAccessTime: FileTime?,
        createTime: FileTime?
    ) {
        path.fileSystem.editor.setTimes(
            path.vaultNames, lastModifiedTime, lastAccessTime, createTime
        )
    }

    companion object {
        private val NAME = CryptomatorFileSystemProvider.scheme

        val SUPPORTED_NAMES = setOf("basic", NAME)
    }
}

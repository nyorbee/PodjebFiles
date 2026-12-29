/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.cryptomator

import android.os.Parcel
import android.os.Parcelable
import java.io.IOException
import java8.nio.file.FileStore
import java8.nio.file.FileSystem
import java8.nio.file.Path
import java8.nio.file.PathMatcher
import java8.nio.file.WatchService
import java8.nio.file.attribute.UserPrincipalLookupService
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.ByteStringBuilder
import me.zhanghai.android.files.provider.common.ByteStringListPathCreator
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.toByteString

internal class CryptomatorFileSystem(
    private val provider: CryptomatorFileSystemProvider,
    val vaultDirectory: Path
) : FileSystem(), ByteStringListPathCreator, Parcelable {
    val rootDirectory = CryptomatorPath(this, SEPARATOR_BYTE_STRING)

    init {
        if (!rootDirectory.isAbsolute) {
            throw AssertionError("Root directory $rootDirectory must be absolute")
        }
        if (rootDirectory.nameCount != 0) {
            throw AssertionError("Root directory $rootDirectory must contain no names")
        }
    }

    val defaultDirectory: CryptomatorPath
        get() = rootDirectory

    val reader: VaultReader
        get() = CryptomatorVaults.getReader(vaultDirectory)

    val editor: VaultEditor
        get() = VaultEditor(reader)

    override fun provider(): FileSystemProvider = provider

    // The key is kept by CryptomatorVaults.
    override fun close() {}

    override fun isOpen(): Boolean = true

    override fun isReadOnly(): Boolean = vaultDirectory.fileSystem.isReadOnly

    override fun getSeparator(): String = SEPARATOR_STRING

    override fun getRootDirectories(): Iterable<Path> = listOf(rootDirectory)

    override fun getFileStores(): Iterable<FileStore> {
        // TODO
        throw UnsupportedOperationException()
    }

    override fun supportedFileAttributeViews(): Set<String> =
        CryptomatorFileAttributeView.SUPPORTED_NAMES

    override fun getPath(first: String, vararg more: String): CryptomatorPath {
        val path = ByteStringBuilder(first.toByteString())
            .apply { more.forEach { append(SEPARATOR).append(it.toByteString()) } }
            .toByteString()
        return CryptomatorPath(this, path)
    }

    override fun getPath(first: ByteString, vararg more: ByteString): CryptomatorPath {
        val path = ByteStringBuilder(first)
            .apply { more.forEach { append(SEPARATOR).append(it) } }
            .toByteString()
        return CryptomatorPath(this, path)
    }

    override fun getPathMatcher(syntaxAndPattern: String): PathMatcher {
        throw UnsupportedOperationException()
    }

    override fun getUserPrincipalLookupService(): UserPrincipalLookupService {
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun newWatchService(): WatchService = LocalWatchService()

    override fun equals(other: Any?): Boolean {
        if (this === other) {
            return true
        }
        if (javaClass != other?.javaClass) {
            return false
        }
        other as CryptomatorFileSystem
        return vaultDirectory == other.vaultDirectory
    }

    override fun hashCode(): Int = vaultDirectory.hashCode()

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeParcelable(vaultDirectory as Parcelable, flags)
    }

    companion object {
        const val SEPARATOR = '/'.code.toByte()
        private val SEPARATOR_BYTE_STRING = SEPARATOR.toByteString()
        private const val SEPARATOR_STRING = SEPARATOR.toInt().toChar().toString()

        @JvmField
        val CREATOR = object : Parcelable.Creator<CryptomatorFileSystem> {
            override fun createFromParcel(source: Parcel): CryptomatorFileSystem {
                val vaultDirectory = source.readParcelable<Parcelable>(Path::class.java.classLoader)
                    as Path
                return CryptomatorFileSystemProvider.getOrNewFileSystem(vaultDirectory)
            }

            override fun newArray(size: Int): Array<CryptomatorFileSystem?> = arrayOfNulls(size)
        }
    }
}

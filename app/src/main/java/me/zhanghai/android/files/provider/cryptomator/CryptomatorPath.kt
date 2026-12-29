/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.cryptomator

import android.os.Parcel
import android.os.Parcelable
import java.io.File
import java.io.IOException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.ProviderMismatchException
import java8.nio.file.WatchEvent
import java8.nio.file.WatchKey
import java8.nio.file.WatchService
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.ByteStringListPath
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.util.readParcelable

internal class CryptomatorPath : ByteStringListPath<CryptomatorPath> {
    private val fileSystem: CryptomatorFileSystem

    constructor(fileSystem: CryptomatorFileSystem, path: ByteString) : super(
        CryptomatorFileSystem.SEPARATOR, path
    ) {
        this.fileSystem = fileSystem
    }

    private constructor(
        fileSystem: CryptomatorFileSystem,
        absolute: Boolean,
        segments: List<ByteString>
    ) : super(CryptomatorFileSystem.SEPARATOR, absolute, segments) {
        this.fileSystem = fileSystem
    }

    override fun isPathAbsolute(path: ByteString): Boolean =
        !path.isEmpty() && path[0] == CryptomatorFileSystem.SEPARATOR

    override fun createPath(path: ByteString): CryptomatorPath = CryptomatorPath(fileSystem, path)

    override fun createPath(absolute: Boolean, segments: List<ByteString>): CryptomatorPath =
        CryptomatorPath(fileSystem, absolute, segments)

    override val uriPath: ByteString
        // Prepend a slash character to make it a valid URI path, since we always have an (empty)
        // authority.
        get() = ("/" + fileSystem.vaultDirectory.toUri().toString()).toByteString()

    override val uriQuery: ByteString?
        get() = super.uriPath

    override val defaultDirectory: CryptomatorPath
        get() = fileSystem.defaultDirectory

    override fun getFileSystem(): CryptomatorFileSystem = fileSystem

    override fun getRoot(): CryptomatorPath? = if (isAbsolute) fileSystem.rootDirectory else null

    @Throws(IOException::class)
    override fun toRealPath(vararg options: LinkOption): CryptomatorPath {
        throw UnsupportedOperationException()
    }

    override fun toFile(): File {
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun register(
        watcher: WatchService,
        events: Array<WatchEvent.Kind<*>>,
        vararg modifiers: WatchEvent.Modifier
    ): WatchKey {
        if (watcher !is LocalWatchService) {
            throw ProviderMismatchException(watcher.toString())
        }
        return watcher.register(this, events, *modifiers)
    }

    private constructor(source: Parcel) : super(source) {
        fileSystem = source.readParcelable()!!
    }

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)

        dest.writeParcelable(fileSystem, flags)
    }

    companion object {
        @JvmField
        val CREATOR = object : Parcelable.Creator<CryptomatorPath> {
            override fun createFromParcel(source: Parcel): CryptomatorPath = CryptomatorPath(source)

            override fun newArray(size: Int): Array<CryptomatorPath?> = arrayOfNulls(size)
        }
    }
}

val Path.isCryptomatorPath: Boolean
    get() = this is CryptomatorPath

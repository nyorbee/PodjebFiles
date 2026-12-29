/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.cryptomator

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java8.nio.channels.FileChannel
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.AccessDeniedException
import java8.nio.file.AccessMode
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryStream
import java8.nio.file.FileStore
import java8.nio.file.FileSystem
import java8.nio.file.FileSystemException
import java8.nio.file.LinkOption
import java8.nio.file.NotLinkException
import java8.nio.file.OpenOption
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.ProviderMismatchException
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileAttribute
import java8.nio.file.attribute.FileAttributeView
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.common.ByteStringPath
import me.zhanghai.android.files.provider.common.FileSystemCache
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.IsDirectoryException
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.OpenOptions
import me.zhanghai.android.files.provider.common.PathListDirectoryStream
import me.zhanghai.android.files.provider.common.PathObservable
import me.zhanghai.android.files.provider.common.PathObservableProvider
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.common.Searchable
import me.zhanghai.android.files.provider.common.WalkFileTreeSearchable
import me.zhanghai.android.files.provider.common.WatchServicePathObservable
import me.zhanghai.android.files.provider.common.decodedPathByteString
import me.zhanghai.android.files.provider.common.decodedQueryByteString
import me.zhanghai.android.files.provider.common.isSameFile
import me.zhanghai.android.files.provider.common.SequentialWriteByteChannel
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.toAccessModes
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toCopyOptions
import me.zhanghai.android.files.provider.common.toOpenOptions

object CryptomatorFileSystemProvider : FileSystemProvider(), PathObservableProvider, Searchable {
    private const val SCHEME = "cryptomator"

    private val fileSystems = FileSystemCache<Path, CryptomatorFileSystem>()

    override fun getScheme(): String = SCHEME

    override fun newFileSystem(uri: URI, env: Map<String, *>): FileSystem {
        uri.requireSameScheme()
        val vaultDirectory = uri.vaultDirectory
        return fileSystems.create(vaultDirectory) { newFileSystem(vaultDirectory) }
    }

    override fun newFileSystem(file: Path, env: Map<String, *>): FileSystem = newFileSystem(file)

    internal fun getOrNewFileSystem(vaultDirectory: Path): CryptomatorFileSystem =
        fileSystems.getOrCreate(vaultDirectory) { newFileSystem(vaultDirectory) }

    private fun newFileSystem(vaultDirectory: Path): CryptomatorFileSystem =
        CryptomatorFileSystem(this, vaultDirectory)

    override fun getFileSystem(uri: URI): FileSystem {
        uri.requireSameScheme()
        val vaultDirectory = uri.vaultDirectory
        return fileSystems[vaultDirectory]
    }

    override fun getPath(uri: URI): Path {
        uri.requireSameScheme()
        val vaultDirectory = uri.vaultDirectory
        val path = uri.decodedQueryByteString
            ?: throw IllegalArgumentException("URI must have a query")
        return getOrNewFileSystem(vaultDirectory).getPath(path)
    }

    private fun URI.requireSameScheme() {
        val scheme = scheme
        require(scheme == SCHEME) { "URI scheme $scheme must be $SCHEME" }
    }

    private val URI.vaultDirectory: Path
        get() {
            val path = decodedPathByteString
                ?: throw IllegalArgumentException("URI must have a path")
            // Drop the first character which is always a slash.
            val vaultUri = URI.create(path.toString().drop(1))
            return Paths.get(vaultUri)
        }

    @Throws(IOException::class)
    override fun newInputStream(file: Path, vararg options: OpenOption): InputStream {
        file as? CryptomatorPath ?: throw ProviderMismatchException(file.toString())
        options.toOpenOptions().checkForVault(file)
        val reader = file.fileSystem.reader
        return VaultInputStream(reader.getContentPath(file).newInputStream(), reader.cryptor)
    }

    @Throws(IOException::class)
    override fun newOutputStream(file: Path, vararg options: OpenOption): OutputStream {
        file as? CryptomatorPath ?: throw ProviderMismatchException(file.toString())
        val optionsSet = mutableSetOf(*options)
        if (optionsSet.isEmpty()) {
            optionsSet += StandardOpenOption.CREATE
            optionsSet += StandardOpenOption.TRUNCATE_EXISTING
        }
        optionsSet += StandardOpenOption.WRITE
        return newOutputStream(file, optionsSet.toOpenOptions())
    }

    private fun newOutputStream(file: CryptomatorPath, options: OpenOptions): VaultOutputStream {
        file.fileSystem.requireWritable(file)
        if (options.append || options.deleteOnClose) {
            throw FileSystemException(
                file.toString(), null, "Files in a vault can only be written as a whole"
            )
        }
        return file.fileSystem.editor.newOutputStream(
            file.vaultNames, options.create || options.createNew,
            options.truncateExisting && !options.createNew
        ) { isNew ->
            if (isNew) {
                LocalWatchService.onEntryCreated(file)
            } else {
                LocalWatchService.onEntryModified(file)
            }
        }
    }

    override fun newFileChannel(
        file: Path,
        options: Set<OpenOption>,
        vararg attributes: FileAttribute<*>
    ): FileChannel {
        file as? CryptomatorPath ?: throw ProviderMismatchException(file.toString())
        options.toOpenOptions().checkForVault(file)
        if (attributes.isNotEmpty()) {
            throw UnsupportedOperationException(attributes.contentToString())
        }
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun newByteChannel(
        file: Path,
        options: Set<OpenOption>,
        vararg attributes: FileAttribute<*>
    ): SeekableByteChannel {
        file as? CryptomatorPath ?: throw ProviderMismatchException(file.toString())
        val openOptions = options.toOpenOptions()
        if (attributes.isNotEmpty()) {
            throw UnsupportedOperationException(attributes.contentToString())
        }
        if (openOptions.write) {
            if (openOptions.read) {
                throw FileSystemException(
                    file.toString(), null, "Files in a vault can only be written as a whole"
                )
            }
            return SequentialWriteByteChannel(newOutputStream(file, openOptions))
        }
        val reader = file.fileSystem.reader
        return VaultByteChannel(reader.getContentPath(file).newByteChannel(), reader.cryptor)
    }

    @Throws(IOException::class)
    override fun newDirectoryStream(
        directory: Path,
        filter: DirectoryStream.Filter<in Path>
    ): DirectoryStream<Path> {
        directory as? CryptomatorPath ?: throw ProviderMismatchException(directory.toString())
        val children = directory.fileSystem.reader.listEntries(directory.vaultNames)
            .map { directory.resolve(it.name.toByteString()) }
        return PathListDirectoryStream(children, filter)
    }

    @Throws(IOException::class)
    override fun createDirectory(directory: Path, vararg attributes: FileAttribute<*>) {
        directory as? CryptomatorPath ?: throw ProviderMismatchException(directory.toString())
        if (attributes.isNotEmpty()) {
            throw UnsupportedOperationException(attributes.contentToString())
        }
        directory.fileSystem.requireWritable(directory)
        directory.fileSystem.editor.createDirectory(directory.vaultNames)
        LocalWatchService.onEntryCreated(directory)
    }

    @Throws(IOException::class)
    override fun createSymbolicLink(link: Path, target: Path, vararg attributes: FileAttribute<*>) {
        link as? CryptomatorPath ?: throw ProviderMismatchException(link.toString())
        when (target) {
            is CryptomatorPath, is ByteStringPath -> {}
            else -> throw ProviderMismatchException(target.toString())
        }
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun createLink(link: Path, existing: Path) {
        link as? CryptomatorPath ?: throw ProviderMismatchException(link.toString())
        existing as? CryptomatorPath ?: throw ProviderMismatchException(existing.toString())
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun delete(path: Path) {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        path.fileSystem.requireWritable(path)
        path.fileSystem.editor.delete(path.vaultNames)
        LocalWatchService.onEntryDeleted(path)
    }

    @Throws(IOException::class)
    override fun readSymbolicLink(link: Path): Path {
        link as? CryptomatorPath ?: throw ProviderMismatchException(link.toString())
        throw NotLinkException(link.toString())
    }

    @Throws(IOException::class)
    override fun copy(source: Path, target: Path, vararg options: CopyOption) {
        source as? CryptomatorPath ?: throw ProviderMismatchException(source.toString())
        target as? CryptomatorPath ?: throw ProviderMismatchException(target.toString())
        val fileSystem = target.fileSystem
        if (source.fileSystem != fileSystem) {
            ForeignCopyMove.copy(source, target, *options)
            return
        }
        fileSystem.requireWritable(target)
        fileSystem.editor.copy(source.vaultNames, target.vaultNames, options)
        if (fileSystem.reader.getEntry(source.vaultNames).isDirectory) {
            // Otherwise this is done while copying the data.
            options.toCopyOptions().progressListener?.invoke(0)
        }
        LocalWatchService.onEntryCreated(target)
    }

    @Throws(IOException::class)
    override fun move(source: Path, target: Path, vararg options: CopyOption) {
        source as? CryptomatorPath ?: throw ProviderMismatchException(source.toString())
        target as? CryptomatorPath ?: throw ProviderMismatchException(target.toString())
        val fileSystem = target.fileSystem
        if (source.fileSystem != fileSystem) {
            ForeignCopyMove.move(source, target, *options)
            return
        }
        fileSystem.requireWritable(target)
        fileSystem.editor.move(source.vaultNames, target.vaultNames, options)
        LocalWatchService.onEntryDeleted(source)
        LocalWatchService.onEntryCreated(target)
    }

    @Throws(IOException::class)
    override fun isSameFile(path: Path, path2: Path): Boolean {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        if (path == path2) {
            return true
        }
        if (path2 !is CryptomatorPath) {
            return false
        }
        val fileSystem = path.fileSystem
        if (!fileSystem.vaultDirectory.isSameFile(path2.fileSystem.vaultDirectory)) {
            return false
        }
        return path == fileSystem.getPath(path2.toString())
    }

    override fun isHidden(path: Path): Boolean {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        return false
    }

    override fun getFileStore(path: Path): FileStore {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun checkAccess(path: Path, vararg modes: AccessMode) {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        val accessModes = modes.toAccessModes()
        path.fileSystem.reader.getEntry(path.vaultNames)
        if (accessModes.write) {
            path.fileSystem.requireWritable(path)
        }
        if (accessModes.execute) {
            throw AccessDeniedException(path.toString())
        }
    }

    override fun <V : FileAttributeView> getFileAttributeView(
        path: Path,
        type: Class<V>,
        vararg options: LinkOption
    ): V? {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        if (!supportsFileAttributeView(type)) {
            return null
        }
        @Suppress("UNCHECKED_CAST")
        return getFileAttributeView(path) as V
    }

    internal fun supportsFileAttributeView(type: Class<out FileAttributeView>): Boolean =
        type.isAssignableFrom(CryptomatorFileAttributeView::class.java)

    @Throws(IOException::class)
    override fun <A : BasicFileAttributes> readAttributes(
        path: Path,
        type: Class<A>,
        vararg options: LinkOption
    ): A {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        if (!type.isAssignableFrom(CryptomatorFileAttributes::class.java)) {
            throw UnsupportedOperationException(type.toString())
        }
        @Suppress("UNCHECKED_CAST")
        return getFileAttributeView(path).readAttributes() as A
    }

    private fun getFileAttributeView(path: CryptomatorPath): CryptomatorFileAttributeView =
        CryptomatorFileAttributeView(path)

    override fun readAttributes(
        path: Path,
        attributes: String,
        vararg options: LinkOption
    ): Map<String, Any> {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        throw UnsupportedOperationException()
    }

    override fun setAttribute(
        path: Path,
        attribute: String,
        value: Any,
        vararg options: LinkOption
    ) {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun observe(path: Path, intervalMillis: Long): PathObservable {
        path as? CryptomatorPath ?: throw ProviderMismatchException(path.toString())
        return WatchServicePathObservable(path, intervalMillis)
    }

    @Throws(IOException::class)
    override fun search(
        directory: Path,
        query: String,
        intervalMillis: Long,
        listener: (List<Path>) -> Unit
    ) {
        directory as? CryptomatorPath ?: throw ProviderMismatchException(directory.toString())
        WalkFileTreeSearchable.search(directory, query, intervalMillis, listener)
    }

    private fun VaultReader.getContentPath(file: CryptomatorPath): Path =
        getEntry(file.vaultNames).contentPath ?: throw IsDirectoryException(file.toString())

    private fun CryptomatorFileSystem.requireWritable(path: CryptomatorPath) {
        if (isReadOnly) {
            throw ReadOnlyFileSystemException(path.toString())
        }
    }

    private fun OpenOptions.checkForVault(file: Path) {
        if (write || append || truncateExisting || create || createNew || deleteOnClose) {
            throw ReadOnlyFileSystemException(file.toString())
        }
    }
}

/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import java8.nio.file.AtomicMoveNotSupportedException
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.Files
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributeView
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.provider.cryptomator.VaultReader.Companion.toDisplayString
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.UUID

/**
 * Changes the files of an unlocked vault.
 *
 * Everything is done in an order that never leaves a file or folder unreachable when it is
 * interrupted. On WebDAV, deleting a directory also deletes everything in it, so directories are only
 * deleted after making sure that they are empty.
 */
class VaultEditor(private val reader: VaultReader) {
    private val cryptor = reader.cryptor

    /**
     * @param canReplace whether the file may already exist, in which case it is only replaced after
     *        the new one was written successfully
     */
    @Throws(IOException::class)
    fun newOutputStream(
        file: List<String>,
        canCreate: Boolean,
        canReplace: Boolean,
        onFinished: (Boolean) -> Unit
    ): VaultOutputStream {
        val existingEntry = getEntryOrNull(file)
        if (existingEntry != null) {
            val contentPath = existingEntry.contentPath
            if (!canReplace || contentPath == null) {
                throw FileAlreadyExistsException(file.toDisplayString())
            }
            return newReplacingOutputStream(file, existingEntry, contentPath, onFinished)
        }
        if (!canCreate) {
            throw NoSuchFileException(file.toDisplayString())
        }
        val location = prepareLocation(file)
        val outputStream = try {
            Files.newOutputStream(
                location.contentPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
            )
        } catch (e: IOException) {
            if (e !is FileAlreadyExistsException) {
                location.contentPath.deleteIfEmpty()
                location.cleanUp()
            }
            throw e.withName(file)
        }
        return VaultOutputStream(
            outputStream, cryptor, { size ->
                reader.onEntryChanged(file, location.createFileEntry(file.last(), size, now()))
                onFinished(true)
            }, {
                location.contentPath.deleteQuietly()
                location.cleanUp()
            }
        )
    }

    private fun newReplacingOutputStream(
        file: List<String>,
        entry: VaultReader.Entry,
        contentPath: Path,
        onFinished: (Boolean) -> Unit
    ): VaultOutputStream {
        val temporaryPath = entry.ciphertextPath.resolveSibling(
            TEMPORARY_FILE_PREFIX + UUID.randomUUID() + TEMPORARY_FILE_SUFFIX
        )
        return VaultOutputStream(
            Files.newOutputStream(
                temporaryPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
            ), cryptor, { size ->
                try {
                    moveFile(
                        temporaryPath, contentPath, arrayOf(StandardCopyOption.REPLACE_EXISTING)
                    )
                } catch (e: IOException) {
                    e.printStackTrace()
                    finishReplacing(temporaryPath, contentPath, e)
                }
                reader.onEntryChanged(file, entry.copy(size = size, lastModifiedTime = now()))
                onFinished(false)
            }, { temporaryPath.deleteQuietly() }
        )
    }

    /** The old file might already be gone, so make sure that at least one of them stays. */
    private fun finishReplacing(temporaryPath: Path, contentPath: Path, exception: IOException) {
        when (contentPath.isPresent()) {
            true ->
                // Either nothing has happened, or everything.
                if (temporaryPath.isPresent() != false) {
                    temporaryPath.deleteQuietly()
                    throw exception
                }
            false -> retry { moveFile(temporaryPath, contentPath, emptyArray()) }
            null -> throw exception
        }
    }

    @Throws(IOException::class)
    fun createDirectory(directory: List<String>) {
        if (getEntryOrNull(directory) != null) {
            throw FileAlreadyExistsException(directory.toDisplayString())
        }
        val id = UUID.randomUUID().toString()
        val contentDirectory = reader.getContentDirectory(id)
        // The first two levels are shared with other directories.
        val parent = contentDirectory.parent
        createDirectoryIfMissing(parent.parent)
        createDirectoryIfMissing(parent)
        Files.createDirectory(contentDirectory)
        val backupFile = contentDirectory.resolve(VaultReader.DIRECTORY_ID_BACKUP_FILE_NAME)
        try {
            VaultOutputStream(
                Files.newOutputStream(
                    backupFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
                ), cryptor, {}, {}
            ).use { it.write(id.toByteArray(Charsets.UTF_8)) }
        } catch (e: IOException) {
            backupFile.deleteQuietly()
            contentDirectory.deleteQuietly()
            throw e
        }
        // Only now the directory becomes visible.
        val location = try {
            createDirectoryEntry(directory) {
                try {
                    writeSmallFile(it, id)
                    if (reader.readSmallFile(it).toString(Charsets.UTF_8) != id) {
                        throw IOException("The folder wasn't written correctly")
                    }
                } catch (e: IOException) {
                    // The directory around it has just been created, so this is certainly ours.
                    it.deleteQuietly()
                    throw e
                }
            }
        } catch (e: IOException) {
            if (!isDirectoryFilePresent(directory, id)) {
                backupFile.deleteQuietly()
                contentDirectory.deleteQuietly()
            }
            throw e
        }
        reader.onEntryChanged(directory, location.createDirectoryEntry(directory.last()))
    }

    private fun createDirectoryIfMissing(directory: Path) {
        if (Files.exists(directory)) {
            return
        }
        try {
            Files.createDirectory(directory)
        } catch (e: IOException) {
            // Someone else might have been faster.
            if (!Files.exists(directory)) {
                throw e
            }
        }
    }

    /** Upon failure, this only deletes what it has certainly created itself. */
    private fun createDirectoryEntry(
        directory: List<String>,
        createDirectoryFile: (Path) -> Unit
    ): Location {
        val location = prepareLocation(directory)
        if (!location.isLongName) {
            createEntryDirectory(location, directory)
        }
        try {
            createDirectoryFile(location.directoryFile)
        } catch (e: IOException) {
            // This keeps the file with the ID if there is one, because it might be the only one.
            location.cleanUp()
            throw e
        }
        return location
    }

    /** An existing one is only taken over if there is nothing useful in it. */
    private fun createEntryDirectory(location: Location, file: List<String>) {
        try {
            Files.createDirectory(location.ciphertextPath)
        } catch (e: IOException) {
            val children = try {
                retry { listChildren(location.ciphertextPath) }
            } catch (e2: IOException) {
                e.addSuppressed(e2)
                throw e.withName(file)
            }
            if (children.any { it.fileName.toString() != VaultReader.LONG_NAME_FILE_NAME }) {
                throw e.withName(file)
            }
            children.forEach { it.deleteReliably() }
        }
    }

    /** When in doubt, assume that it is there. */
    private fun isDirectoryFilePresent(directory: List<String>, id: String): Boolean =
        try {
            val directoryId = reader.getCachedDirectoryId(directory.dropLast(1))
            val ciphertextName = cryptor.encryptName(directory.last(), directoryId)
            val directoryFile = reader.getContentDirectory(directoryId)
                .resolve(cryptor.getShortenedName(ciphertextName) ?: ciphertextName)
                .resolve(VaultReader.DIRECTORY_FILE_NAME)
            reader.readSmallFile(directoryFile).toString(Charsets.UTF_8) == id
        } catch (e: NoSuchFileException) {
            false
        } catch (e: IOException) {
            e.printStackTrace()
            true
        }

    @Throws(IOException::class)
    fun delete(file: List<String>) {
        if (file.isEmpty()) {
            throw FileSystemException("/", null, "The root of a vault can't be deleted")
        }
        val entry = reader.getEntry(file)
        if (entry.isDirectory) {
            deleteDirectory(file, entry)
        } else {
            val contentPath = entry.contentPath!!
            // Someone else might have replaced it with a directory since we have read it, and that
            // must not be deleted like this.
            if (!Files.readAttributes(contentPath, BasicFileAttributes::class.java).isRegularFile) {
                reader.refresh()
                throw FileSystemException(
                    file.toDisplayString(), null, "The file has been changed by someone else"
                )
            }
            contentPath.deleteReliably()
            deleteLongNameDirectory(entry)
        }
        reader.onEntryChanged(file, null)
    }

    private fun deleteDirectory(directory: List<String>, entry: VaultReader.Entry) {
        val id = try {
            reader.getDirectoryId(directory)
        } catch (e: NoSuchFileException) {
            // This is a symbolic link, or was left behind by an interrupted operation.
            entry.ciphertextPath.resolve(VaultReader.SYMBOLIC_LINK_FILE_NAME).deleteReliably()
            deleteDirectoryEntry(entry)
            return
        } catch (e: VaultReader.EmptyDirectoryIdException) {
            // Without an ID, there is nothing that we could know about its files, so they are kept
            // if there are any.
            entry.ciphertextPath.resolve(VaultReader.DIRECTORY_FILE_NAME).deleteReliably()
            deleteDirectoryEntry(entry)
            return
        }
        val contentDirectory = reader.getContentDirectory(id)
        val children = try {
            listChildren(contentDirectory)
        } catch (e: NoSuchFileException) {
            null
        }
        if (children != null) {
            val ownFiles = children.filter {
                val name = it.fileName.toString()
                name == VaultReader.DIRECTORY_ID_BACKUP_FILE_NAME || name.isTemporaryFileName
                    || deleteLeftover(it)
            }
            if (ownFiles.size != children.size) {
                throw DirectoryNotEmptyException(directory.toDisplayString())
            }
            ownFiles.forEach { it.deleteReliably() }
            contentDirectory.deleteReliably()
        }
        entry.ciphertextPath.resolve(VaultReader.DIRECTORY_FILE_NAME).deleteReliably()
        deleteDirectoryEntry(entry)
        reader.onDirectoryRemoved(directory)
    }

    /** @return whether this was something without any content from an interrupted operation */
    private fun deleteLeftover(file: Path): Boolean {
        if (!file.fileName.toString().endsWith(VaultReader.LONG_NAME_EXTENSION)) {
            return false
        }
        val children = listChildren(file)
        if (children.any { it.fileName.toString() != VaultReader.LONG_NAME_FILE_NAME }) {
            return false
        }
        children.forEach { it.deleteReliably() }
        file.deleteReliably()
        return true
    }

    /** Deletes what is left of a directory without its [VaultReader.DIRECTORY_FILE_NAME]. */
    private fun deleteDirectoryEntry(entry: VaultReader.Entry) {
        val children = retry { listChildren(entry.ciphertextPath) }
        if (children.any { it.fileName.toString() != VaultReader.LONG_NAME_FILE_NAME }) {
            throw DirectoryNotEmptyException(
                "${entry.name}: ${children.joinToString { it.fileName.toString() }}"
            )
        }
        children.forEach { it.deleteReliably() }
        entry.ciphertextPath.deleteReliably()
    }

    /** Nothing to do for files with a short name. */
    private fun deleteLongNameDirectory(entry: VaultReader.Entry) {
        if (entry.contentPath != entry.ciphertextPath) {
            deleteDirectoryEntry(entry)
        }
    }

    /** Works on whole directories. */
    @Throws(IOException::class)
    fun move(source: List<String>, target: List<String>, options: Array<out CopyOption>) {
        if (source == target) {
            return
        }
        if (source.isEmpty() || target.isEmpty() || target.isIn(source)) {
            throw FileSystemException(
                source.toDisplayString(), target.toDisplayString(),
                "A folder can't be moved into itself"
            )
        }
        val entry = reader.getEntry(source)
        val sourceContentPath = entry.contentPath
        if (sourceContentPath == null) {
            // Check this before touching the target.
            try {
                reader.getDirectoryId(source)
            } catch (e: NoSuchFileException) {
                throw FileSystemException(
                    source.toDisplayString(), null, "Symbolic links aren't supported"
                )
            }
        }
        makeRoomForTarget(source, target, options)
        if (sourceContentPath != null) {
            val location = prepareLocation(target)
            try {
                moveFile(sourceContentPath, location.contentPath, options.withoutReplace())
            } catch (e: IOException) {
                location.cleanUp()
                throw e.withName(target)
            }
            reader.onEntryChanged(source, null)
            reader.onEntryChanged(
                target,
                location.createFileEntry(target.last(), entry.size, entry.lastModifiedTime)
            )
            try {
                deleteLongNameDirectory(entry)
            } catch (e: IOException) {
                // The file has been moved, so this is only something to clean up.
                e.printStackTrace()
            }
        } else {
            // The files in a directory only depend on its ID, so only the file with the ID needs to
            // be moved. This happens at once: with the same ID at two places, deleting one of them
            // would delete the files of both.
            val location = createDirectoryEntry(target) {
                moveFile(
                    entry.ciphertextPath.resolve(VaultReader.DIRECTORY_FILE_NAME), it, emptyArray()
                )
            }
            try {
                deleteDirectoryEntry(entry)
            } catch (e: IOException) {
                // The directory has been moved, so this is only something to clean up.
                e.printStackTrace()
            }
            reader.onEntryChanged(source, null)
            reader.onDirectoryRemoved(source)
            reader.onDirectoryRemoved(target)
            reader.onEntryChanged(target, location.createDirectoryEntry(target.last()))
        }
    }

    /** Doesn't copy the files in a directory. */
    @Throws(IOException::class)
    fun copy(source: List<String>, target: List<String>, options: Array<out CopyOption>) {
        if (source == target) {
            return
        }
        val entry = reader.getEntry(source)
        val sourceContentPath = entry.contentPath
        makeRoomForTarget(source, target, options)
        if (sourceContentPath == null) {
            createDirectory(target)
            return
        }
        // The key of a file is stored in itself, so it can be copied without decrypting it.
        val location = prepareLocation(target)
        try {
            Files.copy(sourceContentPath, location.contentPath, *options.withoutReplace())
        } catch (e: IOException) {
            location.cleanUp()
            throw e.withName(target)
        }
        reader.onEntryChanged(
            target, location.createFileEntry(target.last(), entry.size, now())
        )
    }

    @Throws(IOException::class)
    fun setTimes(
        file: List<String>,
        lastModifiedTime: FileTime?,
        lastAccessTime: FileTime?,
        creationTime: FileTime?
    ) {
        val entry = reader.getEntry(file)
        val contentPath = entry.contentPath ?: throw UnsupportedOperationException()
        Files.getFileAttributeView(contentPath, BasicFileAttributeView::class.java)!!
            .setTimes(lastModifiedTime, lastAccessTime, creationTime)
        if (lastModifiedTime != null) {
            reader.onEntryChanged(file, entry.copy(entry.size, lastModifiedTime))
        }
    }

    private fun makeRoomForTarget(
        source: List<String>,
        target: List<String>,
        options: Array<out CopyOption>
    ) {
        if (getEntryOrNull(target) == null) {
            return
        }
        if (StandardCopyOption.REPLACE_EXISTING !in options) {
            throw FileAlreadyExistsException(
                source.toDisplayString(), target.toDisplayString(), null
            )
        }
        if (source.isIn(target)) {
            throw DirectoryNotEmptyException(target.toDisplayString())
        }
        delete(target)
    }

    private fun getEntryOrNull(file: List<String>): VaultReader.Entry? =
        try {
            reader.getEntry(file)
        } catch (e: NoSuchFileException) {
            null
        }

    private fun prepareLocation(file: List<String>): Location {
        val directoryId = reader.getCachedDirectoryId(file.dropLast(1))
        val contentDirectory = reader.getContentDirectory(directoryId)
        val ciphertextName = cryptor.encryptName(file.last(), directoryId)
        val shortenedName = cryptor.getShortenedName(ciphertextName)
            ?: return Location(contentDirectory.resolve(ciphertextName), false)
        val location = Location(contentDirectory.resolve(shortenedName), true)
        createEntryDirectory(location, file)
        try {
            writeSmallFile(location.longNameFile, ciphertextName)
        } catch (e: IOException) {
            location.cleanUp()
            throw e
        }
        return location
    }

    private fun writeSmallFile(file: Path, content: String) {
        Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            .use { it.write(content.toByteArray(Charsets.UTF_8)) }
    }

    private fun listChildren(directory: Path): List<Path> {
        val directoryStream = Files.newDirectoryStream(directory)
        try {
            return directoryStream.toList()
        } catch (e: DirectoryIteratorException) {
            throw e.cause!!
        } finally {
            directoryStream.close()
        }
    }

    private fun Path.deleteQuietly() {
        try {
            deleteReliably()
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    /** Even an empty file has a header, so there is nothing in this one. */
    private fun Path.deleteIfEmpty() {
        try {
            val attributes =
                retry { Files.readAttributes(this, BasicFileAttributes::class.java) }
            if (attributes.isRegularFile && attributes.size() == 0L) {
                deleteReliably()
            }
        } catch (e: NoSuchFileException) {
            // Nothing was created.
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    /**
     * Try again a few times, because a file that is only half gone looks like a damaged one. Only
     * for something that may also have been done already.
     */
    private fun Path.deleteReliably() {
        retry {
            try {
                Files.delete(this)
            } catch (e: NoSuchFileException) {
                // An earlier try has worked, or there is nothing to do.
            }
        }
    }

    private fun <T> retry(block: () -> T): T {
        var tryCount = 0
        while (true) {
            try {
                return block()
            } catch (e: IOException) {
                ++tryCount
                val isCancelled = e is InterruptedIOException && e !is SocketTimeoutException
                if (tryCount >= MAX_TRY_COUNT || isCancelled || e is DirectoryNotEmptyException) {
                    throw e
                }
                e.printStackTrace()
                try {
                    Thread.sleep(retryDelayMillis)
                } catch (e2: InterruptedException) {
                    throw InterruptedIOException().apply { initCause(e2) }
                }
            }
        }
    }

    /** `null` if we can't tell. */
    private fun Path.isPresent(): Boolean? =
        try {
            retry {
                try {
                    Files.readAttributes(this, BasicFileAttributes::class.java)
                    true
                } catch (e: NoSuchFileException) {
                    false
                }
            }
        } catch (e: IOException) {
            e.printStackTrace()
            null
        }

    /**
     * The server might have done it even though we got an error, such as a timeout. Without asking for
     * an atomic move, the file would be copied and deleted then, and could get lost.
     */
    private fun moveFile(source: Path, target: Path, options: Array<out CopyOption>) {
        try {
            if (StandardCopyOption.ATOMIC_MOVE in options) {
                Files.move(source, target, *options)
            } else {
                try {
                    Files.move(source, target, *options, StandardCopyOption.ATOMIC_MOVE)
                } catch (e: AtomicMoveNotSupportedException) {
                    // Such as files on different disks.
                    Files.move(source, target, *options)
                }
            }
        } catch (e: FileAlreadyExistsException) {
            throw e
        } catch (e: IOException) {
            if (source.isPresent() == false && target.isPresent() == true) {
                e.printStackTrace()
                return
            }
            throw e
        }
    }

    /** Don't show encrypted names to the user. */
    private fun IOException.withName(file: List<String>): IOException =
        if (this is FileAlreadyExistsException) {
            FileAlreadyExistsException(file.toDisplayString()).also { it.initCause(this) }
        } else {
            this
        }

    private fun Array<out CopyOption>.withoutReplace(): Array<CopyOption> =
        filter { it != StandardCopyOption.REPLACE_EXISTING }.toTypedArray()

    private fun List<String>.isIn(directory: List<String>): Boolean =
        size > directory.size && subList(0, directory.size) == directory

    private fun now(): FileTime = FileTime.fromMillis(System.currentTimeMillis())

    private val String.isTemporaryFileName: Boolean
        get() = startsWith(TEMPORARY_FILE_PREFIX) && endsWith(TEMPORARY_FILE_SUFFIX)

    /** Where a file or directory is stored. */
    private inner class Location(val ciphertextPath: Path, val isLongName: Boolean) {
        val contentPath: Path
            get() =
                if (isLongName) {
                    ciphertextPath.resolve(VaultReader.LONG_NAME_CONTENT_FILE_NAME)
                } else {
                    ciphertextPath
                }

        val longNameFile: Path
            get() = ciphertextPath.resolve(VaultReader.LONG_NAME_FILE_NAME)

        val directoryFile: Path
            get() = ciphertextPath.resolve(VaultReader.DIRECTORY_FILE_NAME)

        /**
         * Undo what we have created around the actual file. That one might have arrived even though
         * we got an error, in which case everything has to stay.
         */
        fun cleanUp() {
            try {
                if (!isLongName && !isDirectory()) {
                    return
                }
                val children = retry { listChildren(ciphertextPath) }
                if (children.all { it.fileName.toString() == VaultReader.LONG_NAME_FILE_NAME }) {
                    children.forEach { it.deleteQuietly() }
                    ciphertextPath.deleteQuietly()
                }
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }

        private fun isDirectory(): Boolean =
            Files.readAttributes(ciphertextPath, BasicFileAttributes::class.java).isDirectory

        fun createFileEntry(
            name: String,
            size: Long,
            lastModifiedTime: FileTime?
        ): VaultReader.Entry =
            VaultReader.Entry(
                name, ciphertextPath, contentPath, false, size, lastModifiedTime, null
            )

        fun createDirectoryEntry(name: String): VaultReader.Entry =
            VaultReader.Entry(name, ciphertextPath, null, true, 0, now(), null)
    }

    private fun VaultReader.Entry.copy(size: Long, lastModifiedTime: FileTime): VaultReader.Entry =
        VaultReader.Entry(
            name, ciphertextPath, contentPath, isDirectory, size, lastModifiedTime, creationTime
        )

    companion object {
        private const val MAX_TRY_COUNT = 3
        internal var retryDelayMillis = 500L

        private const val TEMPORARY_FILE_PREFIX = "podjebfiles-"
        private const val TEMPORARY_FILE_SUFFIX = ".tmp"
    }
}

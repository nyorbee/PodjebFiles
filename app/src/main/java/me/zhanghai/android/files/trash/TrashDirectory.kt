/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.trash

import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.FileVisitResult
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.SimpleFileVisitor
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributes
import java.io.IOException
import java.net.URI
import java.util.UUID

/** @property originalPath null when it isn't known anymore */
class TrashItem(
    val trashDirectory: TrashDirectory,
    val id: String,
    val path: Path,
    val originalPath: Path?,
    val deletionTimeMillis: Long?,
    val isDirectory: Boolean,
    val size: Long
) {
    val name: String
        get() = path.fileName.toString()
}

/**
 * The trash of one storage volume.
 *
 * Files are only ever renamed within the volume, so moving them here and back neither copies data
 * nor can leave a half of a file. The layout is:
 * - `info/<id>`: the time of deletion and the original path, written before the file is moved
 * - `files/<id>/<original name>`
 * - `deleting/<id>`: being deleted permanently, the rest is deleted the next time if that was
 *   interrupted
 */
class TrashDirectory(private val volumeDirectory: Path) {
    val directory: Path = volumeDirectory.resolve(DIRECTORY_NAME)
    private val filesDirectory = directory.resolve("files")
    private val infoDirectory = directory.resolve("info")
    private val deletingDirectory = directory.resolve("deleting")

    private val lock = Any()

    /** Whether [path] can be moved to this trash. */
    fun accepts(path: Path): Boolean {
        val normalizedPath = path.normalize()
        return path.isAbsolute && normalizedPath != volumeDirectory
            && normalizedPath.startsWith(volumeDirectory)
            && !normalizedPath.startsWith(directory)
    }

    @Throws(IOException::class)
    fun add(path: Path, timeMillis: Long = System.currentTimeMillis()): TrashItem {
        require(accepts(path)) { path.toString() }
        val attributes = Files.readAttributes(
            path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
        )
        synchronized(lock) {
            createDirectories(filesDirectory)
            createDirectories(infoDirectory)
            val noMediaFile = directory.resolve(".nomedia")
            if (!Files.exists(noMediaFile)) {
                Files.write(noMediaFile, ByteArray(0))
            }
            val id = "$timeMillis-${UUID.randomUUID()}"
            val infoFile = infoDirectory.resolve(id)
            val itemDirectory = filesDirectory.resolve(id)
            val pathInTrash = itemDirectory.resolve(path.fileName)
            Files.write(
                infoFile, "$INFO_VERSION\n$timeMillis\n${path.toUri()}\n".toByteArray(),
                StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW
            )
            var successful = false
            try {
                Files.createDirectory(itemDirectory)
                Files.move(path, pathInTrash, StandardCopyOption.ATOMIC_MOVE)
                successful = true
            } finally {
                if (!successful) {
                    removeEmptyItem(id)
                }
            }
            return TrashItem(
                this, id, pathInTrash, path, timeMillis, attributes.isDirectory, attributes.size()
            )
        }
    }

    @Throws(IOException::class)
    fun list(): List<TrashItem> {
        val items = mutableListOf<TrashItem>()
        for (itemDirectory in listDirectory(filesDirectory)) {
            val path = try {
                listDirectory(itemDirectory).singleOrNull()
            } catch (e: IOException) {
                e.printStackTrace()
                null
            } ?: continue
            val attributes = try {
                Files.readAttributes(
                    path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
                )
            } catch (e: IOException) {
                e.printStackTrace()
                continue
            }
            val id = itemDirectory.fileName.toString()
            val info = readInfo(id)
            items.add(
                TrashItem(
                    this, id, path, info?.second, info?.first, attributes.isDirectory,
                    attributes.size()
                )
            )
        }
        return items
    }

    private fun readInfo(id: String): Pair<Long, Path>? =
        try {
            val lines = String(Files.readAllBytes(infoDirectory.resolve(id))).split('\n')
            if (lines.size >= 3 && lines[0] == INFO_VERSION) {
                val path = Paths.get(URI(lines[2]))
                // The volume may be mounted at another place now.
                if (accepts(path)) lines[1].toLong() to path else null
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

    /** @return where the file is now, never replaces another file */
    @Throws(IOException::class)
    fun restore(item: TrashItem): Path {
        synchronized(lock) {
            val fallbackPath = volumeDirectory.resolve(item.path.fileName)
            var originalPath = item.originalPath ?: fallbackPath
            try {
                createDirectories(originalPath.parent)
            } catch (e: FileSystemException) {
                // For example, there is a file with the name of the directory now.
                e.printStackTrace()
                originalPath = fallbackPath
            }
            var target = originalPath
            var count = 1
            while (true) {
                if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        Files.move(item.path, target, StandardCopyOption.ATOMIC_MOVE)
                        break
                    } catch (e: FileAlreadyExistsException) {
                        // Try another name.
                    }
                }
                ++count
                target = originalPath.resolveSibling(
                    getNumberedName(item.name, item.isDirectory, count)
                )
            }
            removeEmptyItem(item.id)
            return target
        }
    }

    private fun getNumberedName(name: String, isDirectory: Boolean, count: Int): String {
        val dotIndex = if (isDirectory) -1 else name.lastIndexOf('.')
        return if (dotIndex > 0) {
            "${name.substring(0, dotIndex)} ($count)${name.substring(dotIndex)}"
        } else {
            "$name ($count)"
        }
    }

    @Throws(IOException::class)
    fun delete(item: TrashItem) {
        val deletingPath = deletingDirectory.resolve(item.id)
        synchronized(lock) {
            createDirectories(deletingDirectory)
            // From now on the item isn't on the list, so that nobody can restore a half of it.
            Files.move(
                filesDirectory.resolve(item.id), deletingPath, StandardCopyOption.ATOMIC_MOVE
            )
            Files.deleteIfExists(infoDirectory.resolve(item.id))
        }
        deleteRecursively(deletingPath)
    }

    /** Also finishes what was interrupted. Items with an unknown time are kept. */
    @Throws(IOException::class)
    fun deleteOlderThan(timeMillis: Long): Int {
        for (path in listDirectory(deletingDirectory)) {
            deleteRecursively(path)
        }
        var count = 0
        for (item in list()) {
            if (item.deletionTimeMillis != null && item.deletionTimeMillis < timeMillis) {
                delete(item)
                ++count
            }
        }
        return count
    }

    // Files.createDirectories() doesn't work, because paths in this app aren't iterable.
    @Throws(IOException::class)
    private fun createDirectories(directory: Path) {
        if (Files.isDirectory(directory)) {
            return
        }
        directory.parent?.let { createDirectories(it) }
        try {
            Files.createDirectory(directory)
        } catch (e: FileAlreadyExistsException) {
            if (!Files.isDirectory(directory)) {
                throw e
            }
        }
    }

    /** The directory is only deleted when there is nothing in it. */
    private fun removeEmptyItem(id: String) {
        try {
            Files.deleteIfExists(filesDirectory.resolve(id).also {
                if (listDirectory(it).isNotEmpty()) {
                    return
                }
            })
            Files.deleteIfExists(infoDirectory.resolve(id))
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    @Throws(IOException::class)
    private fun listDirectory(directory: Path): List<Path> =
        try {
            Files.newDirectoryStream(directory).use { it.toList() }
        } catch (e: NoSuchFileException) {
            emptyList()
        }

    /** Doesn't follow symbolic links. */
    @Throws(IOException::class)
    private fun deleteRecursively(path: Path) {
        check(path.startsWith(deletingDirectory) && path != deletingDirectory) { path.toString() }
        try {
            Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
                override fun visitFile(
                    file: Path,
                    attributes: BasicFileAttributes
                ): FileVisitResult {
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(
                    directory: Path,
                    exception: IOException?
                ): FileVisitResult {
                    if (exception != null) {
                        throw exception
                    }
                    Files.deleteIfExists(directory)
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (e: NoSuchFileException) {
            // Another thread has deleted it.
        }
    }

    companion object {
        const val DIRECTORY_NAME = ".PodjebfilesTrash"

        private const val INFO_VERSION = "1"
    }
}

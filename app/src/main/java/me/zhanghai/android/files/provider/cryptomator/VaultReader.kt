/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import java8.nio.file.DirectoryIteratorException
import java8.nio.file.Files
import java8.nio.file.NoSuchFileException
import java8.nio.file.NotDirectoryException
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds the files of an unlocked vault. Files are given as lists of names, starting at the root of
 * the vault.
 */
class VaultReader(private val vaultDirectory: Path, val cryptor: VaultCryptor) : Closeable {
    // The encrypted name of a file can only be found by listing its directory, so remember that.
    private val directories = ConcurrentHashMap<List<String>, Directory>()

    /** Forget what was read before, because the files might have been changed by someone else. */
    fun refresh() {
        directories.clear()
    }

    /** Always reads the directory again. */
    @Throws(IOException::class)
    fun listEntries(directory: List<String>): Collection<Entry> = loadDirectory(directory).entries.values

    @Throws(IOException::class)
    fun getEntry(file: List<String>): Entry {
        if (file.isEmpty()) {
            return rootEntry
        }
        val parent = file.dropLast(1)
        val directory = directories[parent] ?: loadDirectory(parent)
        return directory.entries[file.last()] ?: throw NoSuchFileException(file.toDisplayString())
    }

    private val rootEntry = Entry("", vaultDirectory, null, true, 0, null, null)

    private fun loadDirectory(path: List<String>): Directory {
        val id = getDirectoryId(path)
        val entries = ConcurrentHashMap<String, Entry>()
        val directoryStream = Files.newDirectoryStream(getContentDirectory(id))
        try {
            for (file in directoryStream) {
                val entry = try {
                    readEntry(file, id)
                } catch (e: NoSuchFileException) {
                    // Deleted in the meantime.
                    e.printStackTrace()
                    null
                } ?: continue
                entries.putIfAbsent(entry.name, entry)
            }
        } catch (e: DirectoryIteratorException) {
            throw e.cause!!
        } finally {
            directoryStream.close()
        }
        if (directories.size >= MAX_DIRECTORY_COUNT) {
            directories.clear()
        }
        return Directory(id, entries).also { directories[path] = it }
    }

    /** The directory with the encrypted files of a directory. */
    internal fun getContentDirectory(directoryId: String): Path =
        cryptor.getDirectoryPath(directoryId)
            .fold(vaultDirectory) { parent, name -> parent.resolve(name) }

    /** Like [getDirectoryId], but without reading it again if possible. */
    internal fun getCachedDirectoryId(path: List<String>): String =
        directories[path]?.id ?: getDirectoryId(path)

    /** Tell about a change that we made, so that directories don't have to be listed again. */
    internal fun onEntryChanged(file: List<String>, entry: Entry?) {
        val entries = directories[file.dropLast(1)]?.entries ?: return
        if (entry != null) {
            entries[file.last()] = entry
        } else {
            entries.remove(file.last())
        }
    }

    internal fun onDirectoryRemoved(directory: List<String>) {
        directories.keys.removeAll {
            it.size >= directory.size && it.subList(0, directory.size) == directory
        }
    }

    internal fun getDirectoryId(path: List<String>): String {
        if (path.isEmpty()) {
            return ROOT_DIRECTORY_ID
        }
        val entry = getEntry(path)
        if (!entry.isDirectory) {
            throw NotDirectoryException(path.toDisplayString())
        }
        val id = readSmallFile(entry.ciphertextPath.resolve(DIRECTORY_FILE_NAME))
            .toString(Charsets.UTF_8)
        if (id.isEmpty()) {
            // This would be the root directory again.
            throw EmptyDirectoryIdException(path)
        }
        return id
    }

    private fun readEntry(file: Path, directoryId: String): Entry? {
        val ciphertextName = file.fileName.toString()
        return when {
            ciphertextName == DIRECTORY_ID_BACKUP_FILE_NAME -> null
            ciphertextName.endsWith(EXTENSION) -> {
                val name = cryptor.decryptName(ciphertextName, directoryId) ?: return null
                val attributes = Files.readAttributes(file, BasicFileAttributes::class.java)
                createEntry(name, file, file, attributes)
            }
            ciphertextName.endsWith(LONG_NAME_EXTENSION) -> {
                val longName = readSmallFile(file.resolve(LONG_NAME_FILE_NAME))
                    .toString(Charsets.UTF_8)
                val name = cryptor.decryptName(longName, directoryId) ?: return null
                val children = listChildNames(file)
                if (children.none { it in LONG_NAME_REQUIRED_FILE_NAMES }) {
                    // Left behind by an interrupted operation.
                    return null
                }
                val contentFile = file.resolve(LONG_NAME_CONTENT_FILE_NAME)
                    .takeIf { LONG_NAME_CONTENT_FILE_NAME in children }
                val attributes = Files.readAttributes(
                    contentFile ?: file, BasicFileAttributes::class.java
                )
                createEntry(name, file, contentFile ?: file, attributes)
            }
            else -> null
        }
    }

    private fun listChildNames(directory: Path): List<String> {
        val directoryStream = Files.newDirectoryStream(directory)
        try {
            return directoryStream.map { it.fileName.toString() }
        } catch (e: DirectoryIteratorException) {
            throw e.cause!!
        } finally {
            directoryStream.close()
        }
    }

    private fun createEntry(
        name: String,
        file: Path,
        contentFile: Path,
        attributes: BasicFileAttributes
    ): Entry {
        // Symbolic links are listed as directories, because telling them apart needs one more
        // request for each directory.
        val isDirectory = attributes.isDirectory
        return Entry(
            name, file, contentFile.takeIf { !isDirectory }, isDirectory,
            if (isDirectory) 0 else cryptor.getCleartextSize(attributes.size()),
            attributes.lastModifiedTime(), attributes.creationTime()
        )
    }

    internal fun readSmallFile(file: Path): ByteArray = readSmallFile(file, MAX_SMALL_FILE_SIZE)

    override fun close() {
        cryptor.close()
        directories.clear()
    }

    internal class EmptyDirectoryIdException(
        path: List<String>
    ) : IOException("The encrypted folder is damaged: ${path.toDisplayString()}")

    private class Directory(val id: String, val entries: MutableMap<String, Entry>)

    class Entry(
        val name: String,
        /** What is directly in the encrypted directory. */
        val ciphertextPath: Path,
        /** `null` for directories. */
        val contentPath: Path?,
        val isDirectory: Boolean,
        val size: Long,
        val lastModifiedTime: FileTime?,
        val creationTime: FileTime?
    )

    companion object {
        internal fun List<String>.toDisplayString(): String = joinToString("/", "/")

        private const val ROOT_DIRECTORY_ID = ""
        internal const val EXTENSION = ".c9r"
        internal const val LONG_NAME_EXTENSION = ".c9s"
        internal const val DIRECTORY_FILE_NAME = "dir.c9r"
        internal const val DIRECTORY_ID_BACKUP_FILE_NAME = "dirid.c9r"
        internal const val LONG_NAME_FILE_NAME = "name.c9s"
        internal const val LONG_NAME_CONTENT_FILE_NAME = "contents.c9r"
        internal const val SYMBOLIC_LINK_FILE_NAME = "symlink.c9r"

        private val LONG_NAME_REQUIRED_FILE_NAMES = setOf(
            LONG_NAME_CONTENT_FILE_NAME, DIRECTORY_FILE_NAME, SYMBOLIC_LINK_FILE_NAME
        )

        private const val MAX_DIRECTORY_COUNT = 200
        private const val MAX_SMALL_FILE_SIZE = 64 * 1024

        @Throws(IOException::class)
        fun unlock(vaultDirectory: Path, password: String): VaultReader {
            val cryptor = VaultCryptor.open(password) { name ->
                val file = vaultDirectory.resolve(name)
                try {
                    readSmallFile(file, MAX_SMALL_FILE_SIZE)
                } catch (e: NoSuchFileException) {
                    throw UnsupportedVaultException(getMissingFileReason(vaultDirectory, name), e)
                }
            }
            return VaultReader(vaultDirectory, cryptor)
        }

        private fun getMissingFileReason(
            vaultDirectory: Path,
            name: String
        ): UnsupportedVaultException.Reason =
            when {
                name != VaultCryptor.CONFIG_FILE_NAME -> UnsupportedVaultException.Reason.DAMAGED
                // Vaults didn't have a configuration file until 2021.
                Files.exists(vaultDirectory.resolve(VaultCryptor.MASTERKEY_FILE_NAME)) ->
                    UnsupportedVaultException.Reason.OLD_FORMAT
                else -> UnsupportedVaultException.Reason.NOT_VAULT
            }

        private fun readSmallFile(file: Path, maxSize: Int): ByteArray {
            val inputStream = Files.newInputStream(file)
            try {
                val outputStream = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val size = inputStream.read(buffer)
                    if (size == -1) {
                        break
                    }
                    outputStream.write(buffer, 0, size)
                    if (outputStream.size() > maxSize) {
                        throw IOException("$file is too large")
                    }
                }
                return outputStream.toByteArray()
            } finally {
                inputStream.close()
            }
        }
    }
}

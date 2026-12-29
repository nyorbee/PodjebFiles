/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java8.nio.file.Path

/** Keeps the keys of unlocked vaults in memory, until they are locked or the app is closed. */
object CryptomatorVaults {
    private val readers = ConcurrentHashMap<Path, VaultReader>()

    private val lock = Any()

    @Throws(IOException::class)
    internal fun getReader(vaultDirectory: Path): VaultReader {
        readers[vaultDirectory]?.let { return it }
        synchronized(lock) {
            readers[vaultDirectory]?.let { return it }
            val password = VaultPasswords.get(vaultDirectory)
                ?: throw VaultPasswordRequiredException(vaultDirectory)
            return try {
                unlock(vaultDirectory, password)
            } catch (e: WrongPasswordException) {
                // The password of the vault was changed.
                VaultPasswords.remove(vaultDirectory)
                throw VaultPasswordRequiredException(vaultDirectory)
            }
        }
    }

    /** This takes a moment, because the key is derived from the password. */
    @Throws(IOException::class)
    fun unlock(vaultDirectory: Path, password: String): VaultReader =
        synchronized(lock) {
            VaultReader.unlock(vaultDirectory, password)
                .also { readers.put(vaultDirectory, it)?.close() }
        }

    fun isUnlocked(vaultDirectory: Path): Boolean = readers.containsKey(vaultDirectory)

    fun lock(vaultDirectory: Path) {
        readers.remove(vaultDirectory)?.close()
    }

    internal fun refresh(vaultDirectory: Path) {
        readers[vaultDirectory]?.refresh()
    }
}

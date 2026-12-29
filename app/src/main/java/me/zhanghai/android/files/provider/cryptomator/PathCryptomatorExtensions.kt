/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import java8.nio.file.Path
import java8.nio.file.ProviderMismatchException

/** The names of the file in the vault, starting from its root. */
internal val CryptomatorPath.vaultNames: List<String>
    get() = toAbsolutePath().normalize().nameByteStrings
        .map { it.toString().toVaultName() }

val Path.cryptomatorVaultDirectory: Path
    get() {
        this as? CryptomatorPath ?: throw ProviderMismatchException(toString())
        return fileSystem.vaultDirectory
    }

fun Path.cryptomatorRefresh() {
    CryptomatorVaults.refresh(cryptomatorVaultDirectory)
}

/** For the directory of a vault. */
fun Path.createCryptomatorRootPath(): Path =
    CryptomatorFileSystemProvider.getOrNewFileSystem(this).rootDirectory

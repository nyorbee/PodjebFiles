/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.Path
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.isSupportedArchive
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.cryptomator.cryptomatorVaultDirectory
import me.zhanghai.android.files.provider.cryptomator.isCryptomatorPath
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.provider.linux.isLinuxPath

val Path.name: String
    get() = fileName?.toString() ?: when {
        isArchivePath -> archiveFile.fileName.toString()
        isCryptomatorPath -> cryptomatorVaultDirectory.name
        else -> "/"
    }

fun Path.toUserFriendlyString(): String = if (isLinuxPath) toFile().path else toUri().toString()

fun Path.isArchiveFile(mimeType: MimeType): Boolean = !isArchivePath && mimeType.isSupportedArchive

val Path.isLocalPath: Boolean
    get() =
        isLinuxPath || (isDocumentPath && DocumentResolver.isLocal(this as DocumentResolver.Path))
            || (isCryptomatorPath && cryptomatorVaultDirectory.isLocalPath)

val Path.isRemotePath: Boolean
    get() = !isLocalPath

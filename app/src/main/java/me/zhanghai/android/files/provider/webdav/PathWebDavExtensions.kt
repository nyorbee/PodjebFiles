/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.webdav

import at.bitfire.dav4jvm.exception.DavException
import java8.nio.file.Path
import java8.nio.file.ProviderMismatchException
import me.zhanghai.android.files.provider.webdav.client.Authority
import me.zhanghai.android.files.provider.webdav.client.Client
import java.io.IOException

fun Authority.createWebDavRootPath(): Path =
    WebDavFileSystemProvider.getOrNewFileSystem(this).rootDirectory

/** Used and available bytes, null when unknown or without a limit. */
@Throws(IOException::class)
fun Path.findWebDavQuota(): Pair<Long?, Long?> {
    this as? WebDavPath ?: throw ProviderMismatchException(toString())
    return try {
        Client.findQuota(this)
    } catch (e: DavException) {
        throw e.toFileSystemException(toString())
    }
}

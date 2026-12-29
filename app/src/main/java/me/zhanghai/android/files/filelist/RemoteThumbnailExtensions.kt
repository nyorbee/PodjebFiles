/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.Path
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.isAudio
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.provider.cryptomator.cryptomatorVaultDirectory
import me.zhanghai.android.files.provider.cryptomator.isCryptomatorPath
import me.zhanghai.android.files.provider.ftp.isFtpPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

fun Path.shouldReadRemoteFileForThumbnail(mimeType: MimeType): Boolean =
    // FTP doesn't support random access and requires one connection per parallel read.
    !storagePath.isFtpPath && Settings.READ_REMOTE_FILES_FOR_THUMBNAIL.valueCompat && when {
        mimeType.isAudio -> Settings.READ_REMOTE_MEDIA_FOR_THUMBNAIL.valueCompat
        mimeType.isVideo -> Settings.READ_REMOTE_VIDEO_FOR_THUMBNAIL.valueCompat
        else -> true
    }

private val Path.storagePath: Path
    get() = if (isCryptomatorPath) cryptomatorVaultDirectory.storagePath else this

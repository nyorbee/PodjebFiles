/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import at.bitfire.dav4jvm.exception.HttpException
import me.zhanghai.android.files.R
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private const val MAX_CAUSE_COUNT = 10

/** A short message for common server errors, or `null` when we have nothing better to say. */
fun Throwable.getServerErrorMessage(context: Context): String? {
    val causes = generateSequence(this) { it.cause }.take(MAX_CAUSE_COUNT).toList()
    if (causes.any { it is SocketTimeoutException }) {
        return context.getString(R.string.error_server_timeout)
    }
    if (causes.any { it is UnknownHostException }) {
        return context.getString(R.string.error_server_not_found)
    }
    if (causes.any { it is ConnectException }) {
        return context.getString(R.string.error_server_connection)
    }
    val httpException = causes.firstOrNull { it is HttpException } ?: return null
    return context.getString(R.string.error_server_http_format, httpException.message)
}

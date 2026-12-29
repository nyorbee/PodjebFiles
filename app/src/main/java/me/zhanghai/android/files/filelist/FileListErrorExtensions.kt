/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import at.bitfire.dav4jvm.exception.HttpException
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.cryptomator.UnsupportedVaultException
import me.zhanghai.android.files.provider.cryptomator.VaultPasswordRequiredException
import me.zhanghai.android.files.provider.cryptomator.WrongPasswordException
import net.schmizz.sshj.common.DisconnectReason
import net.schmizz.sshj.transport.TransportException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private const val MAX_CAUSE_COUNT = 10

/** A short message for common server errors, or `null` when we have nothing better to say. */
fun Throwable.getServerErrorMessage(context: Context): String? {
    val causes = generateSequence(this) { it.cause }.take(MAX_CAUSE_COUNT).toList()
    if (causes.any { it is VaultPasswordRequiredException }) {
        return context.getString(R.string.vault_error_locked)
    }
    if (causes.any { it is WrongPasswordException }) {
        return context.getString(R.string.vault_error_password)
    }
    causes.firstNotNullOfOrNull { it as? UnsupportedVaultException }?.let {
        return context.getString(
            when (it.reason) {
                UnsupportedVaultException.Reason.NOT_VAULT -> R.string.vault_error_not_vault
                UnsupportedVaultException.Reason.OLD_FORMAT -> R.string.vault_error_old_format
                UnsupportedVaultException.Reason.HUB -> R.string.vault_error_hub
                UnsupportedVaultException.Reason.DAMAGED -> R.string.vault_error_damaged
                UnsupportedVaultException.Reason.UNKNOWN -> R.string.vault_error_unknown
            }
        )
    }
    if (causes.any {
            it is TransportException
                && it.disconnectReason == DisconnectReason.HOST_KEY_NOT_VERIFIABLE
        }) {
        return context.getString(R.string.error_server_host_key)
    }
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

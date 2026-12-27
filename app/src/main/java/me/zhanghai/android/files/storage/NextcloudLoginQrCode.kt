/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.storage

import java.net.URI
import java.net.URISyntaxException

/**
 * The QR code that Nextcloud shows for a new app password:
 * `nc://login/user:USER&password:PASSWORD&server:https://example.com/nextcloud`
 *
 * The values aren't URL encoded, see AuthTokenSetupDialog.vue in nextcloud/server.
 */
class NextcloudLoginQrCode(
    val isHttps: Boolean,
    val host: String,
    val port: Int?,
    val path: String,
    val username: String,
    val password: String
) {
    // Doesn't include the password on purpose.
    override fun toString(): String = "NextcloudLoginQrCode(host=$host)"

    companion object {
        private const val PREFIX = "nc://login/"
        private const val ONE_TIME_PREFIX = "nc://onetime-login/"
        private const val KEY_USER = "user:"
        private const val KEY_PASSWORD = "password:"
        private const val KEY_SERVER = "server:"

        /** One-time codes only work once and only for getting another password. */
        fun isOneTime(text: String): Boolean = text.trim().startsWith(ONE_TIME_PREFIX, true)

        fun parse(text: String): NextcloudLoginQrCode? {
            val trimmedText = text.trim()
            if (!trimmedText.startsWith(PREFIX, true)) {
                return null
            }
            var username = ""
            var password = ""
            var server = ""
            for (part in trimmedText.substring(PREFIX.length).split('&')) {
                when {
                    part.startsWith(KEY_USER) -> username = part.substring(KEY_USER.length)
                    part.startsWith(KEY_PASSWORD) ->
                        password = part.substring(KEY_PASSWORD.length)
                    part.startsWith(KEY_SERVER) -> server = part.substring(KEY_SERVER.length)
                }
            }
            if (username.isEmpty() || password.isEmpty() || server.isEmpty()) {
                return null
            }
            val uri = try {
                URI(server)
            } catch (e: URISyntaxException) {
                return null
            }
            val isHttps = when (uri.scheme?.lowercase()) {
                "https" -> true
                "http" -> false
                else -> return null
            }
            val host = uri.host ?: return null
            val basePath = uri.path.orEmpty().trim('/')
            val davPath = "remote.php/dav/files/$username"
            return NextcloudLoginQrCode(
                isHttps, host, uri.port.takeIf { it != -1 },
                if (basePath.isNotEmpty()) "$basePath/$davPath" else davPath, username, password
            )
        }
    }
}

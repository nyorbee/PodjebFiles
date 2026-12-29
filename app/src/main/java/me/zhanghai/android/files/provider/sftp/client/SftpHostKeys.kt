/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.sftp.client

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.PublicKey
import me.zhanghai.android.files.app.application
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier

/**
 * Remembers the key of each server upon the first connection, and refuses to connect when it is a
 * different one later, because it might be someone pretending to be that server.
 */
object SftpHostKeys : HostKeyVerifier {
    private const val PREFERENCES_NAME = "sftp_host_keys"
    private const val SEPARATOR = " "

    private val preferences: SharedPreferences
        get() = application.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val preferenceKey = getPreferenceKey(hostname, port)
        val type = KeyType.fromKey(key).toString()
        val data = Buffer.PlainBuffer().putPublicKey(key).compactData
        val fingerprint = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(data), Base64.NO_WRAP
        )
        val value = "$type$SEPARATOR$fingerprint"
        val knownValue = preferences.getString(preferenceKey, null)
        if (knownValue == null) {
            preferences.edit { putString(preferenceKey, value) }
            return true
        }
        return knownValue == value
    }

    /** Servers have multiple keys, so ask for the one that we know. */
    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> =
        listOfNotNull(
            preferences.getString(getPreferenceKey(hostname, port), null)
                ?.substringBefore(SEPARATOR)
        )

    /** Accept a new key upon the next connection. */
    fun forget(hostname: String, port: Int) {
        preferences.edit { remove(getPreferenceKey(hostname, port)) }
    }

    private fun getPreferenceKey(hostname: String, port: Int): String =
        "${hostname.lowercase()}:$port"
}

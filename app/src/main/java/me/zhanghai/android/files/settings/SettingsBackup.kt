/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import me.zhanghai.android.files.app.KEY_VERSION_CODE
import me.zhanghai.android.files.app.VERSION_CODE_LATEST
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.compat.PreferenceManagerCompat
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Exports and imports all settings, including servers and their passwords. */
object SettingsBackup {
    private val sharedPreferencesList: List<SharedPreferences>
        get() = listOf(
            defaultSharedPreferences,
            // View type and sorting of single folders, see PathSettings.
            application.getSharedPreferences(
                "${PreferenceManagerCompat.getDefaultSharedPreferencesName(application)}_path",
                Context.MODE_PRIVATE
            )
        )

    @Throws(IOException::class)
    fun export(uri: Uri, password: String) {
        val data = SettingsBackupFile.encrypt(sharedPreferencesList.map { it.all }, password)
        val outputStream = contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Can't open $uri")
        outputStream.use { it.write(data) }
    }

    /** The app needs to be restarted after this. */
    @Throws(IOException::class)
    fun import(uri: Uri, password: String) {
        val content = SettingsBackupFile.decrypt(read(uri), password)
        val sharedPreferencesList = sharedPreferencesList
        val versionCode = content.firstOrNull()?.get(KEY_VERSION_CODE) as? Int
        if (content.size != sharedPreferencesList.size || versionCode == null) {
            throw SettingsBackupFile.NotBackupException()
        }
        if (versionCode > VERSION_CODE_LATEST) {
            throw NewerVersionException()
        }
        val oldContent = sharedPreferencesList.map { it.all.toMap() }
        var successful = false
        try {
            sharedPreferencesList.forEachIndexed { index, it -> it.replaceAll(content[index]) }
            successful = true
        } finally {
            if (!successful) {
                sharedPreferencesList.forEachIndexed { index, it ->
                    try {
                        it.replaceAll(oldContent[index])
                    } catch (e: IOException) {
                        e.printStackTrace()
                    }
                }
            }
        }
    }

    private fun read(uri: Uri): ByteArray {
        val inputStream = contentResolver.openInputStream(uri)
            ?: throw IOException("Can't open $uri")
        return inputStream.use {
            val outputStream = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val size = it.read(buffer)
                if (size == -1) {
                    break
                }
                outputStream.write(buffer, 0, size)
                if (outputStream.size() > SettingsBackupFile.MAX_SIZE) {
                    throw SettingsBackupFile.NotBackupException()
                }
            }
            outputStream.toByteArray()
        }
    }

    private fun SharedPreferences.replaceAll(content: Map<String, *>) {
        val editor = edit().clear()
        for ((key, value) in content) {
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.map { it as String }.toSet())
            }
        }
        if (!editor.commit()) {
            throw IOException("Can't save the settings")
        }
    }

    class NewerVersionException : IOException()
}

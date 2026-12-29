/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java8.nio.file.Path
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import me.zhanghai.android.files.app.application

/**
 * The passwords of vaults that the user has asked to remember. They are encrypted with a key that
 * can't leave this device, and are not a part of exported settings.
 */
object VaultPasswords {
    private const val PREFERENCES_NAME = "vault_passwords"
    private const val KEY_STORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "vault_passwords"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_SIZE_BITS = 128
    private const val IV_SIZE = 12

    private val preferences: SharedPreferences
        get() = application.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val Path.preferenceKey: String
        get() = toUri().toString()

    fun contains(vaultDirectory: Path): Boolean =
        preferences.contains(vaultDirectory.preferenceKey)

    fun get(vaultDirectory: Path): String? {
        val key = vaultDirectory.preferenceKey
        val value = preferences.getString(key, null) ?: return null
        return try {
            val data = Base64.decode(value, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(TAG_SIZE_BITS, data, 0, IV_SIZE)
            )
            cipher.updateAAD(key.toByteArray())
            cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE).toString(Charsets.UTF_8)
        } catch (e: Exception) {
            // The key is gone, for example because the app was moved to another phone.
            e.printStackTrace()
            remove(vaultDirectory)
            null
        }
    }

    @Throws(GeneralSecurityException::class, IOException::class)
    fun put(vaultDirectory: Path, password: String) {
        val key = vaultDirectory.preferenceKey
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getKey())
        cipher.updateAAD(key.toByteArray())
        val data = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        check(cipher.iv.size == IV_SIZE)
        preferences.edit {
            putString(key, Base64.encodeToString(cipher.iv + data, Base64.NO_WRAP))
        }
    }

    fun remove(vaultDirectory: Path) {
        preferences.edit { remove(vaultDirectory.preferenceKey) }
    }

    private fun getKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEY_STORE)
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGenerator.generateKey()
    }
}

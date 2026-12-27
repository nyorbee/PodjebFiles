/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.settings

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor

/**
 * The content of an exported file with settings: maps of preferences, encrypted with AES-256-GCM and
 * a key derived from the password with PBKDF2-HMAC-SHA256.
 */
object SettingsBackupFile {
    private val MAGIC = "PDJBCFG1".toByteArray(Charsets.US_ASCII)

    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val TAG_SIZE_BITS = 128
    private const val ITERATION_COUNT = 210_000
    private const val MAX_ITERATION_COUNT = 5_000_000

    const val MAX_SIZE = 16 * 1024 * 1024

    private const val TYPE_BOOLEAN = 0
    private const val TYPE_INT = 1
    private const val TYPE_LONG = 2
    private const val TYPE_FLOAT = 3
    private const val TYPE_STRING = 4
    private const val TYPE_STRING_SET = 5

    fun encrypt(content: List<Map<String, *>>, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also { random.nextBytes(it) }
        val iv = ByteArray(IV_SIZE).also { random.nextBytes(it) }
        val header = ByteArrayOutputStream().also {
            DataOutputStream(it).apply {
                write(MAGIC)
                writeInt(ITERATION_COUNT)
                write(salt)
                write(iv)
            }
        }.toByteArray()
        val cipher = createCipher(Cipher.ENCRYPT_MODE, password, salt, ITERATION_COUNT, iv, header)
        return header + cipher.doFinal(serialize(content))
    }

    @Throws(NotBackupException::class, WrongPasswordException::class)
    fun decrypt(data: ByteArray, password: String): List<Map<String, Any>> {
        val headerSize = MAGIC.size + 4 + SALT_SIZE + IV_SIZE
        if (data.size < headerSize + TAG_SIZE_BITS / 8
            || !data.copyOf(MAGIC.size).contentEquals(MAGIC)) {
            throw NotBackupException()
        }
        val salt = ByteArray(SALT_SIZE)
        val iv = ByteArray(IV_SIZE)
        val iterationCount = DataInputStream(ByteArrayInputStream(data)).run {
            readFully(ByteArray(MAGIC.size))
            readInt().also {
                readFully(salt)
                readFully(iv)
            }
        }
        if (iterationCount !in 1..MAX_ITERATION_COUNT) {
            throw NotBackupException()
        }
        val header = data.copyOf(headerSize)
        val serialized = try {
            createCipher(Cipher.DECRYPT_MODE, password, salt, iterationCount, iv, header)
                .doFinal(data, headerSize, data.size - headerSize)
        } catch (e: GeneralSecurityException) {
            // A damaged file can't be told apart from a wrong password.
            throw WrongPasswordException(e)
        }
        return try {
            deserialize(serialized)
        } catch (e: IOException) {
            throw NotBackupException(e)
        }
    }

    private fun createCipher(
        mode: Int,
        password: String,
        salt: ByteArray,
        iterationCount: Int,
        iv: ByteArray,
        header: ByteArray
    ): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            val key = SecretKeySpec(deriveKey(password, salt, iterationCount), "AES")
            init(mode, key, GCMParameterSpec(TAG_SIZE_BITS, iv))
            updateAAD(header)
        }

    /**
     * PBKDF2-HMAC-SHA256 for a key of 32 bytes, which is exactly one block. The one in Android needs
     * Android 8.0.
     */
    internal fun deriveKey(password: String, salt: ByteArray, iterationCount: Int): ByteArray {
        // The same letter can be typed as one or two characters, depending on the keyboard.
        val passwordBytes =
            Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(passwordBytes, name)) }
        var block = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
        val key = block.copyOf()
        repeat(iterationCount - 1) {
            block = mac.doFinal(block)
            for (index in key.indices) {
                key[index] = key[index] xor block[index]
            }
        }
        return key
    }

    private val Mac.name: String
        get() = algorithm

    private fun serialize(content: List<Map<String, *>>): ByteArray {
        val outputStream = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(outputStream)).use { output ->
            output.writeInt(content.size)
            for (map in content) {
                val entries = map.entries.filter { it.value != null }
                output.writeInt(entries.size)
                for ((key, value) in entries) {
                    output.writeText(key)
                    when (value) {
                        is Boolean -> {
                            output.writeByte(TYPE_BOOLEAN)
                            output.writeBoolean(value)
                        }
                        is Int -> {
                            output.writeByte(TYPE_INT)
                            output.writeInt(value)
                        }
                        is Long -> {
                            output.writeByte(TYPE_LONG)
                            output.writeLong(value)
                        }
                        is Float -> {
                            output.writeByte(TYPE_FLOAT)
                            output.writeFloat(value)
                        }
                        is String -> {
                            output.writeByte(TYPE_STRING)
                            output.writeText(value)
                        }
                        is Set<*> -> {
                            output.writeByte(TYPE_STRING_SET)
                            output.writeInt(value.size)
                            value.forEach { output.writeText(it as String) }
                        }
                        else -> throw IllegalArgumentException("Unknown type of $key")
                    }
                }
            }
        }
        return outputStream.toByteArray()
    }

    private fun deserialize(data: ByteArray): List<Map<String, Any>> =
        DataInputStream(GZIPInputStream(ByteArrayInputStream(data))).use { input ->
            List(input.readSize()) {
                val map = mutableMapOf<String, Any>()
                repeat(input.readSize()) {
                    val key = input.readText()
                    map[key] = when (val type = input.readByte().toInt()) {
                        TYPE_BOOLEAN -> input.readBoolean()
                        TYPE_INT -> input.readInt()
                        TYPE_LONG -> input.readLong()
                        TYPE_FLOAT -> input.readFloat()
                        TYPE_STRING -> input.readText()
                        TYPE_STRING_SET -> List(input.readSize()) { input.readText() }.toSet()
                        else -> throw IOException("Unknown type $type")
                    }
                }
                map
            }
        }

    private fun DataOutputStream.writeText(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.readText(): String =
        ByteArray(readSize()).also { readFully(it) }.toString(Charsets.UTF_8)

    private fun DataInputStream.readSize(): Int =
        readInt().also {
            if (it !in 0..MAX_SIZE) {
                throw EOFException("Bad size $it")
            }
        }

    class NotBackupException(cause: Throwable? = null) : IOException(cause)

    class WrongPasswordException(cause: Throwable? = null) : IOException(cause)
}

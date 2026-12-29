/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import com.google.common.io.BaseEncoding
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.cryptomator.cryptolib.api.CryptoException
import org.cryptomator.cryptolib.api.Cryptor
import org.cryptomator.cryptolib.api.CryptorProvider
import org.cryptomator.cryptolib.api.FileHeader
import org.cryptomator.cryptolib.api.InvalidPassphraseException
import org.cryptomator.cryptolib.api.Masterkey
import org.cryptomator.cryptolib.common.MasterkeyFileAccess
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.cryptomator.cryptolib.v1.CryptorProviderImpl as CtrMacCryptorProvider
import org.cryptomator.cryptolib.v2.CryptorProviderImpl as GcmCryptorProvider

/**
 * The key of an unlocked vault, and what can be done with it. The encryption itself is done by the
 * library from the authors of Cryptomator.
 *
 * @see "https://docs.cryptomator.org/security/vault/"
 */
class VaultCryptor private constructor(
    private val cryptor: Cryptor,
    /** Longer encrypted names are stored in another way. */
    private val maxCiphertextNameLength: Int
) : Closeable {
    /** Called each time the key is used. */
    @Volatile
    var onUsed: (() -> Unit)? = null

    private val headerSize = cryptor.fileHeaderCryptor().headerSize()
    val cleartextChunkSize = cryptor.fileContentCryptor().cleartextChunkSize()
    val ciphertextChunkSize = cryptor.fileContentCryptor().ciphertextChunkSize()

    fun getChunkPosition(chunkIndex: Long): Long = headerSize + chunkIndex * ciphertextChunkSize

    /** The directory with the encrypted files of a directory, relative to the vault. */
    fun getDirectoryPath(directoryId: String): List<String> {
        val hash = checked { cryptor.fileNameCryptor().hashDirectoryId(directoryId) }
        return listOf("d", hash.substring(0, 2), hash.substring(2))
    }

    /**
     * @param ciphertextName the name including the extension
     * @return `null` if this isn't the name of a file in this directory
     */
    fun decryptName(ciphertextName: String, directoryId: String): String? {
        val match = NAME_REGEX.matchEntire(ciphertextName) ?: return null
        val (encryptedName, conflictSuffix) = match.destructured
        val name = try {
            checked {
                cryptor.fileNameCryptor().decryptFilename(
                    BaseEncoding.base64Url(), encryptedName, directoryId.toByteArray(Charsets.UTF_8)
                )
            }
        } catch (e: IOException) {
            return null
        }
        if (name.isEmpty() || name == "." || name == ".." || '/' in name || '\u0000' in name) {
            // This would lead somewhere else when copying the file.
            return null
        }
        val normalizedName = name.toVaultName()
        if (conflictSuffix.isEmpty()) {
            return normalizedName
        }
        // Clients of cloud storage rename files like "ENCRYPTED (conflict).c9r".
        val dotIndex = normalizedName.lastIndexOf('.').takeIf { it > 0 } ?: normalizedName.length
        val suffix = conflictSuffix.replace('/', '_')
        return normalizedName.substring(0, dotIndex) + suffix + normalizedName.substring(dotIndex)
    }

    /** @return the name including the extension */
    @Throws(IOException::class)
    fun encryptName(name: String, directoryId: String): String =
        checked {
            cryptor.fileNameCryptor().encryptFilename(
                BaseEncoding.base64Url(), name, directoryId.toByteArray(Charsets.UTF_8)
            )
        } + ".c9r"

    /** @return what to use instead if the encrypted name is too long, otherwise `null` */
    fun getShortenedName(ciphertextName: String): String? {
        if (ciphertextName.length <= maxCiphertextNameLength) {
            return null
        }
        val hash = MessageDigest.getInstance("SHA-1")
            .digest(ciphertextName.toByteArray(Charsets.UTF_8))
        return BaseEncoding.base64Url().encode(hash) + ".c9s"
    }

    /** Each file has its own random key, which is stored in the header. */
    @Throws(IOException::class)
    fun createHeader(): FileHeader = checked { cryptor.fileHeaderCryptor().create() }

    @Throws(IOException::class)
    fun encryptHeader(header: FileHeader): ByteBuffer =
        checked { cryptor.fileHeaderCryptor().encryptHeader(header) }

    @Throws(IOException::class)
    fun encryptChunk(header: FileHeader, chunkIndex: Long, chunk: ByteBuffer): ByteBuffer =
        checked { cryptor.fileContentCryptor().encryptChunk(chunk, chunkIndex, header) }

    fun getCleartextSize(ciphertextSize: Long): Long =
        try {
            cryptor.fileContentCryptor().cleartextSize((ciphertextSize - headerSize).coerceAtLeast(0))
        } catch (e: IllegalArgumentException) {
            // The file is damaged, which is reported when reading it.
            0
        }

    /** @param readFully fills the buffer unless the end of file is reached */
    @Throws(IOException::class)
    fun readHeader(readFully: (ByteBuffer) -> Unit): FileHeader {
        val buffer = ByteBuffer.allocate(headerSize)
        readFully(buffer)
        if (buffer.hasRemaining()) {
            throw IOException("The encrypted file is damaged: incomplete header")
        }
        buffer.flip()
        return checked { cryptor.fileHeaderCryptor().decryptHeader(buffer) }
    }

    /** @return `null` for the end of file */
    @Throws(IOException::class)
    fun readChunk(
        header: FileHeader,
        chunkIndex: Long,
        readFully: (ByteBuffer) -> Unit
    ): ByteBuffer? {
        val buffer = ByteBuffer.allocate(ciphertextChunkSize)
        readFully(buffer)
        buffer.flip()
        if (!buffer.hasRemaining()) {
            return null
        }
        return checked { cryptor.fileContentCryptor().decryptChunk(buffer, chunkIndex, header, true) }
    }

    private fun <T> checked(block: () -> T): T =
        try {
            onUsed?.invoke()
            block()
        } catch (e: CryptoException) {
            throw IOException("The encrypted data is damaged or was changed", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("The encrypted data is damaged or was changed", e)
        } catch (e: IllegalStateException) {
            if (cryptor.isDestroyed) {
                throw IOException("The vault has been locked", e)
            }
            throw IOException("The encrypted data can't be read", e)
        }

    override fun close() {
        cryptor.destroy()
    }

    companion object {
        const val CONFIG_FILE_NAME = "vault.cryptomator"
        const val MASTERKEY_FILE_NAME = "masterkey.cryptomator"

        private const val KEY_ID_SCHEME = "masterkeyfile:"
        private const val HUB_KEY_ID_SCHEME = "hub+"
        private const val VAULT_FORMAT = 8
        private const val DEFAULT_MAX_CIPHERTEXT_NAME_LENGTH = 220

        private val NAME_REGEX = Regex("([A-Za-z0-9_-]{20,}={0,2})(.*)\\.c9r")

        /** @param readFile reads a file in the directory of the vault */
        @Throws(IOException::class, WrongPasswordException::class, UnsupportedVaultException::class)
        fun open(password: String, readFile: (String) -> ByteArray): VaultCryptor {
            val token = readFile(CONFIG_FILE_NAME).toString(Charsets.US_ASCII).trim()
            val parts = token.split('.')
            if (parts.size != 3) {
                throw UnsupportedVaultException(UnsupportedVaultException.Reason.DAMAGED)
            }
            val header = parts[0].decodeJson()
            val keyId = header.getString("kid")
            if (keyId.startsWith(HUB_KEY_ID_SCHEME)) {
                throw UnsupportedVaultException(UnsupportedVaultException.Reason.HUB)
            }
            val masterkeyFileName = keyId.removePrefix(KEY_ID_SCHEME)
            if (!keyId.startsWith(KEY_ID_SCHEME) || '/' in masterkeyFileName
                || masterkeyFileName.isEmpty() || masterkeyFileName == "..") {
                throw UnsupportedVaultException(UnsupportedVaultException.Reason.UNKNOWN)
            }
            val macAlgorithm = when (header.getString("alg")) {
                "HS256" -> "HmacSHA256"
                "HS384" -> "HmacSHA384"
                "HS512" -> "HmacSHA512"
                else -> throw UnsupportedVaultException(UnsupportedVaultException.Reason.UNKNOWN)
            }
            val masterkeyFile = readFile(masterkeyFileName)
            val masterkey = try {
                // The format has always used NFC for passwords.
                val normalizedPassword = Normalizer.normalize(password, Normalizer.Form.NFC)
                MasterkeyFileAccess(ByteArray(0), SecureRandom())
                    .load(masterkeyFile.inputStream(), normalizedPassword)
            } catch (e: InvalidPassphraseException) {
                throw WrongPasswordException(e)
            }
            try {
                verify(parts, masterkey, macAlgorithm)
                // Only trusted from here on.
                val payload = parts[1].decodeJson()
                if (payload.get("format")?.asInt != VAULT_FORMAT) {
                    throw UnsupportedVaultException(UnsupportedVaultException.Reason.UNKNOWN)
                }
                val provider: CryptorProvider = when (payload.getString("cipherCombo")) {
                    "SIV_GCM" -> GcmCryptorProvider()
                    "SIV_CTRMAC" -> CtrMacCryptorProvider()
                    else ->
                        throw UnsupportedVaultException(UnsupportedVaultException.Reason.UNKNOWN)
                }
                val maxNameLength = payload.get("shorteningThreshold")?.asInt
                    ?: DEFAULT_MAX_CIPHERTEXT_NAME_LENGTH
                return VaultCryptor(
                    provider.provide(masterkey.copy(), SecureRandom()), maxNameLength
                )
            } finally {
                masterkey.destroy()
            }
        }

        private fun verify(parts: List<String>, masterkey: Masterkey, macAlgorithm: String) {
            // This isn't a copy, so it must not be cleared here.
            val key = masterkey.encoded
            val signature = Mac.getInstance(macAlgorithm)
                .apply { init(SecretKeySpec(key, macAlgorithm)) }
                .doFinal("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
            if (!MessageDigest.isEqual(signature, parts[2].decodeBase64())) {
                throw UnsupportedVaultException(UnsupportedVaultException.Reason.DAMAGED)
            }
        }

        private fun String.decodeBase64(): ByteArray =
            try {
                BaseEncoding.base64Url().decode(trimEnd('='))
            } catch (e: IllegalArgumentException) {
                throw UnsupportedVaultException(UnsupportedVaultException.Reason.DAMAGED, e)
            }

        private fun String.decodeJson(): JsonObject =
            try {
                JsonParser.parseString(decodeBase64().toString(Charsets.UTF_8)).asJsonObject
            } catch (e: RuntimeException) {
                throw UnsupportedVaultException(UnsupportedVaultException.Reason.DAMAGED, e)
            }

        private fun JsonObject.getString(name: String): String =
            get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    }
}

/** Names are always stored in this form, but other apps may use the other one. */
internal fun String.toVaultName(): String = Normalizer.normalize(this, Normalizer.Form.NFC)

class WrongPasswordException(cause: Throwable? = null) : IOException("Wrong password", cause)

class UnsupportedVaultException(
    val reason: Reason,
    cause: Throwable? = null
) : IOException("The vault can't be opened: $reason", cause) {
    enum class Reason {
        NOT_VAULT,
        OLD_FORMAT,
        HUB,
        DAMAGED,
        UNKNOWN
    }
}

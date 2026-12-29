/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import coil.imageLoader
import java8.nio.file.Path
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the keys of unlocked vaults in memory, until they are locked, haven't been used for as long as
 * the user has set, or the app is closed.
 */
object CryptomatorVaults {
    private val vaults = ConcurrentHashMap<Path, UnlockedVault>()

    private val lock = Any()

    private val handler = Handler(Looper.getMainLooper())
    private val checkRunnable = Runnable { lockUnused() }

    private val lockCount = AtomicInteger()
    private val _lockCountLiveData = MutableLiveData(0)
    /** Changes each time after a vault was locked. */
    val lockCountLiveData: LiveData<Int>
        get() = _lockCountLiveData

    @Throws(IOException::class)
    internal fun getReader(vaultDirectory: Path): VaultReader {
        lockUnused()
        vaults[vaultDirectory]?.let { return it.use() }
        synchronized(lock) {
            vaults[vaultDirectory]?.let { return it.use() }
            val password = VaultPasswords.get(vaultDirectory)
                ?: throw VaultPasswordRequiredException(vaultDirectory)
            return try {
                unlock(vaultDirectory, password)
            } catch (e: WrongPasswordException) {
                // The password of the vault was changed.
                VaultPasswords.remove(vaultDirectory)
                throw VaultPasswordRequiredException(vaultDirectory)
            }
        }
    }

    /** This takes a moment, because the key is derived from the password. */
    @Throws(IOException::class)
    fun unlock(vaultDirectory: Path, password: String): VaultReader =
        synchronized(lock) {
            val reader = VaultReader.unlock(vaultDirectory, password)
            val vault = UnlockedVault(reader)
            // Playing a film or copying a large file counts as well.
            reader.cryptor.onUsed = { vault.lastUsedTime = SystemClock.elapsedRealtime() }
            vaults.put(vaultDirectory, vault)?.reader?.close()
            scheduleCheck()
            reader
        }

    fun isUnlocked(vaultDirectory: Path): Boolean = vaults.containsKey(vaultDirectory)

    fun lock(vaultDirectory: Path) {
        val vault = vaults.remove(vaultDirectory) ?: return
        vault.reader.close()
        // Don't keep decrypted thumbnails.
        application.imageLoader.memoryCache?.clear()
        _lockCountLiveData.postValue(lockCount.incrementAndGet())
    }

    /** The timer doesn't run while the phone is asleep, so this is also called upon each access. */
    fun lockUnused() {
        val timeoutMillis = timeoutMillis
        if (timeoutMillis != null) {
            val time = SystemClock.elapsedRealtime()
            for ((vaultDirectory, vault) in vaults) {
                if (isEditing(vaultDirectory)) {
                    vault.lastUsedTime = time
                    continue
                }
                if (time - vault.lastUsedTime >= timeoutMillis) {
                    lock(vaultDirectory)
                }
            }
        }
        scheduleCheck()
    }

    private val editingCounts = mutableMapOf<Path, Int>()

    /** Another app has opened a file for writing. The vault isn't locked automatically meanwhile. */
    fun startEditing(vaultDirectory: Path) {
        synchronized(editingCounts) {
            editingCounts[vaultDirectory] = (editingCounts[vaultDirectory] ?: 0) + 1
        }
    }

    fun finishEditing(vaultDirectory: Path) {
        synchronized(editingCounts) {
            val count = (editingCounts[vaultDirectory] ?: 0) - 1
            if (count > 0) {
                editingCounts[vaultDirectory] = count
            } else {
                editingCounts.remove(vaultDirectory)
            }
        }
    }

    private fun isEditing(vaultDirectory: Path): Boolean =
        synchronized(editingCounts) { vaultDirectory in editingCounts }

    private fun scheduleCheck() {
        handler.removeCallbacks(checkRunnable)
        val timeoutMillis = timeoutMillis ?: return
        val lastUsedTime = vaults.values.minOfOrNull { it.lastUsedTime } ?: return
        val delayMillis = lastUsedTime + timeoutMillis - SystemClock.elapsedRealtime()
        handler.postDelayed(checkRunnable, delayMillis.coerceAtLeast(MIN_CHECK_DELAY_MILLIS))
    }

    private val timeoutMillis: Long?
        get() = Settings.VAULT_LOCK_MINUTES.valueCompat.takeIf { it > 0 }
            ?.let { TimeUnit.MINUTES.toMillis(it.toLong()) }

    internal fun refresh(vaultDirectory: Path) {
        vaults[vaultDirectory]?.reader?.refresh()
    }

    private class UnlockedVault(val reader: VaultReader) {
        @Volatile
        var lastUsedTime = SystemClock.elapsedRealtime()

        fun use(): VaultReader {
            lastUsedTime = SystemClock.elapsedRealtime()
            return reader
        }
    }

    private const val MIN_CHECK_DELAY_MILLIS = 1000L
}

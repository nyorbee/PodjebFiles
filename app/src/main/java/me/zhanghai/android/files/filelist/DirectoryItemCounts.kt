/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.annotation.MainThread
import java8.nio.file.Path
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.File
import java.util.concurrent.Executors

/**
 * Number of items in directories shown on the file list, counted in the background.
 *
 * Only for storage in the phone: on a server it would need a separate request for each directory.
 */
object DirectoryItemCounts {
    const val UNKNOWN = -1

    private data class Key(val path: String, val lastModified: Long, val showHidden: Boolean)

    private val cache = LruCache<Key, Int>(2000)

    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "DirectoryItemCounts").apply { isDaemon = true }
    }

    private val handler = Handler(Looper.getMainLooper())

    /**
     * @param isNeeded called in the background, returns false when the row already shows another
     *        file
     */
    @MainThread
    fun load(
        path: Path,
        lastModified: Long,
        showHidden: Boolean,
        isNeeded: () -> Boolean,
        callback: (Int) -> Unit
    ) {
        if (!path.isLinuxPath) {
            callback(UNKNOWN)
            return
        }
        val key = Key(path.toString(), lastModified, showHidden)
        val cachedCount = cache.get(key)
        if (cachedCount != null) {
            callback(cachedCount)
            return
        }
        callback(UNKNOWN)
        executor.execute {
            if (!isNeeded()) {
                return@execute
            }
            val names = try {
                File(key.path).list()
            } catch (e: SecurityException) {
                null
            }
            val count = names?.count { showHidden || !it.startsWith(".") } ?: UNKNOWN
            if (count != UNKNOWN) {
                cache.put(key, count)
            }
            handler.post {
                if (isNeeded()) {
                    callback(count)
                }
            }
        }
    }
}

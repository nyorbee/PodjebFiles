/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.trash

import android.content.Context
import android.os.AsyncTask
import android.os.Environment
import android.os.SystemClock
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.isPrimaryCompat
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.isMounted
import me.zhanghai.android.files.util.valueCompat
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** @property total 0 when it isn't known */
class TrashProgress(val isRestore: Boolean, val done: Int, val total: Int)

/** Files that were just moved to the trash, for offering to undo it. */
class MovedToTrash(val items: List<TrashItem>) {
    private val timeMillis = SystemClock.elapsedRealtime()

    val isRecent: Boolean
        get() = SystemClock.elapsedRealtime() - timeMillis < 10_000
}

/** Deleted files on the storage of the phone and on SD cards. */
object Trash {
    // Always the same instance for a volume, because it has a lock.
    private val directories = mutableMapOf<String, TrashDirectory>()

    private val _changedLiveData = MutableLiveData(Unit)

    /** Null after it was shown. */
    val movedLiveData = MutableLiveData<MovedToTrash?>()

    /** Changes when the content of the trash has changed. */
    val changedLiveData: LiveData<Unit>
        get() = _changedLiveData

    private val _progressLiveData = MutableLiveData<TrashProgress?>()
    val progressLiveData: LiveData<TrashProgress?>
        get() = _progressLiveData

    @Suppress("DEPRECATION")
    fun getDirectories(): List<TrashDirectory> {
        val volumePaths = mutableListOf(Environment.getExternalStorageDirectory().path)
        StorageVolumeListLiveData.valueCompat
            .filter { it.isMounted && !it.isPrimaryCompat }
            .mapTo(volumePaths) { it.pathCompat }
        return volumePaths.distinct().filter { File(it).canWrite() }.map {
            synchronized(directories) {
                directories.getOrPut(it) { TrashDirectory(Paths.get(it)) }
            }
        }
    }

    /** @return null if the file can only be deleted permanently */
    fun getDirectoryFor(path: Path): TrashDirectory? =
        if (path.isLinuxPath) getDirectories().firstOrNull { it.accepts(path) } else null

    fun acceptsAll(paths: Collection<Path>): Boolean {
        val directories = getDirectories()
        return paths.all { path -> path.isLinuxPath && directories.any { it.accepts(path) } }
    }

    fun notifyChanged() {
        _changedLiveData.postValue(Unit)
    }

    fun postProgress(progress: TrashProgress?) {
        _progressLiveData.postValue(progress)
    }

    /** Deletes what has been in the trash for longer than the user wants. */
    fun deleteExpired() {
        val days = Settings.TRASH_DAYS.valueCompat
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            var count = 0
            for (directory in getDirectories()) {
                try {
                    // With 0 only what was interrupted is finished.
                    count += directory.deleteOlderThan(
                        if (days > 0) {
                            System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong())
                        } else {
                            Long.MIN_VALUE
                        }
                    )
                } catch (e: IOException) {
                    e.printStackTrace()
                } catch (e: RuntimeException) {
                    e.printStackTrace()
                }
            }
            if (count > 0) {
                notifyChanged()
            }
        }
    }
}

fun getTrashDaysHint(context: Context): String {
    val days = Settings.TRASH_DAYS.valueCompat
    return if (days > 0) {
        context.getQuantityString(R.plurals.trash_days_hint_format, days, days)
    } else {
        context.getString(R.string.trash_never_hint)
    }
}

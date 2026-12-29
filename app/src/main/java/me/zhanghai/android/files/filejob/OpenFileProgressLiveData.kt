/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filejob

import androidx.lifecycle.LiveData

/** Progress of preparing a file, usually from a server, that is going to be opened. */
class OpenFileProgress(
    val jobId: Int,
    val fileName: String,
    val transferredSize: Long,
    val size: Long,
    val startTimeMillis: Long
)

/** The file being prepared that was opened last, or null. Can be changed from any thread. */
object OpenFileProgressLiveData : LiveData<OpenFileProgress?>() {
    private val progresses = linkedMapOf<Int, OpenFileProgress>()

    fun start(jobId: Int, fileName: String) {
        synchronized(progresses) {
            progresses[jobId] =
                OpenFileProgress(jobId, fileName, 0, 0, System.currentTimeMillis())
            postValue(progresses.values.last())
        }
    }

    /** Does nothing when the progress has already been hidden. */
    fun update(jobId: Int, transferredSize: Long, size: Long) {
        synchronized(progresses) {
            val progress = progresses[jobId] ?: return
            progresses[jobId] = OpenFileProgress(
                jobId, progress.fileName, transferredSize, size, progress.startTimeMillis
            )
            postValue(progresses.values.last())
        }
    }

    /** The job itself isn't affected. */
    fun hide(jobId: Int) {
        synchronized(progresses) {
            if (progresses.remove(jobId) != null) {
                postValue(progresses.values.lastOrNull())
            }
        }
    }
}

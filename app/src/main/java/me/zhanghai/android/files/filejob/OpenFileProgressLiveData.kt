/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filejob

import androidx.lifecycle.LiveData

/**
 * Progress of preparing a file, usually from a server, that is going to be opened, or of files being
 * copied, moved, extracted or archived.
 */
class OpenFileProgress(
    val jobId: Int,
    /** Null when files are transferred. */
    val fileName: String?,
    /** What is being done, or null when a file is going to be opened. */
    val title: String?,
    /** The current one of many files, or null. */
    val detail: String?,
    val transferredSize: Long,
    val size: Long,
    val startTimeMillis: Long
)

/**
 * The last started of the running jobs that show their progress, or null. Can be changed from any
 * thread.
 */
object OpenFileProgressLiveData : LiveData<OpenFileProgress?>() {
    private val progresses = linkedMapOf<Int, OpenFileProgress>()

    fun start(jobId: Int, fileName: String) {
        synchronized(progresses) {
            progresses[jobId] =
                OpenFileProgress(jobId, fileName, null, null, 0, 0, System.currentTimeMillis())
            postValue(progresses.values.last())
        }
    }

    fun startTransfer(jobId: Int, title: String) {
        synchronized(progresses) {
            progresses[jobId] =
                OpenFileProgress(jobId, null, title, null, 0, 0, System.currentTimeMillis())
            postValue(progresses.values.last())
        }
    }

    /** Does nothing for a file that is going to be opened, or when the progress has been hidden. */
    fun updateTransfer(
        jobId: Int,
        title: String,
        detail: String?,
        transferredSize: Long,
        size: Long
    ) {
        synchronized(progresses) {
            val progress = progresses[jobId] ?: return
            if (progress.title == null) {
                return
            }
            progresses[jobId] = OpenFileProgress(
                jobId, null, title, detail, transferredSize, size, progress.startTimeMillis
            )
            postValue(progresses.values.last())
        }
    }

    /** Does nothing when the progress has already been hidden. */
    fun update(jobId: Int, transferredSize: Long, size: Long) {
        synchronized(progresses) {
            val progress = progresses[jobId] ?: return
            progresses[jobId] = OpenFileProgress(
                jobId, progress.fileName, progress.title, progress.detail, transferredSize, size,
                progress.startTimeMillis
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

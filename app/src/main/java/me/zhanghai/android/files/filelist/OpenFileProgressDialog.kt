/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.OpenFileProgressDialogBinding
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.OpenFileProgress
import me.zhanghai.android.files.filejob.OpenFileProgressLiveData
import me.zhanghai.android.files.util.layoutInflater

/** Shows that a file is being downloaded before it can be opened, or that files are transferred. */
class OpenFileProgressDialog(private val context: Context) : DefaultLifecycleObserver {
    private val handler = Handler(Looper.getMainLooper())

    private var progress: OpenFileProgress? = null

    private var dialog: AlertDialog? = null
    private var binding: OpenFileProgressDialogBinding? = null

    private val showRunnable = Runnable { showOrUpdate() }

    fun observe(owner: LifecycleOwner) {
        owner.lifecycle.addObserver(this)
        OpenFileProgressLiveData.observe(owner) { onProgressChanged(it) }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        onProgressChanged(null)
    }

    private fun onProgressChanged(progress: OpenFileProgress?) {
        this.progress = progress
        handler.removeCallbacks(showRunnable)
        if (progress == null) {
            dialog?.dismiss()
            dialog = null
            binding = null
            return
        }
        // Don't flash the dialog for files that are ready at once.
        val showDelayMillis =
            if (progress.title != null) TRANSFER_SHOW_DELAY_MILLIS else SHOW_DELAY_MILLIS
        val delayMillis =
            progress.startTimeMillis + showDelayMillis - System.currentTimeMillis()
        if (dialog == null && delayMillis > 0) {
            handler.postDelayed(showRunnable, delayMillis.coerceAtMost(showDelayMillis))
        } else {
            showOrUpdate()
        }
    }

    private fun showOrUpdate() {
        val progress = progress ?: return
        val binding = binding ?: OpenFileProgressDialogBinding.inflate(context.layoutInflater)
            .also { this.binding = it }
        val title = progress.title
            ?: context.getString(R.string.file_open_progress_title_format, progress.fileName)
        if (progress.size > 0 && progress.transferredSize > 0) {
            val transferredSize = progress.transferredSize.coerceAtMost(progress.size)
            val percentage = (transferredSize * 100.0 / progress.size).toInt()
            binding.progressIndicator.setProgressCompat(percentage, true)
            val message = context.getString(
                R.string.file_open_progress_message_format, percentage,
                transferredSize.asFileSize().formatHumanReadable(context),
                progress.size.asFileSize().formatHumanReadable(context)
            )
            binding.messageText.text = listOfNotNull(message, progress.detail).joinToString("\n")
        } else {
            // The window may have been used for another job before.
            if (!binding.progressIndicator.isIndeterminate) {
                binding.progressIndicator.setProgressCompat(0, false)
            }
            binding.messageText.setText(R.string.file_open_progress_preparing)
        }
        val dialog = dialog
        if (dialog != null) {
            dialog.setTitle(title)
            return
        }
        this.dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(binding.root)
            .setPositiveButton(R.string.file_open_progress_hide) { _, _ -> hide() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> cancel() }
            .setOnCancelListener { hide() }
            .create()
            .apply {
                setCanceledOnTouchOutside(false)
                show()
            }
    }

    private fun hide() {
        val progress = progress ?: return
        OpenFileProgressLiveData.hide(progress.jobId)
    }

    private fun cancel() {
        val progress = progress ?: return
        FileJobService.cancelJob(progress.jobId)
        OpenFileProgressLiveData.hide(progress.jobId)
    }

    companion object {
        private const val SHOW_DELAY_MILLIS = 300L

        // Most local files are copied or moved sooner.
        private const val TRANSFER_SHOW_DELAY_MILLIS = 600L
    }
}

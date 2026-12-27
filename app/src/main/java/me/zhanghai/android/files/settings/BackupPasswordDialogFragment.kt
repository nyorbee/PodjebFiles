/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.settings

import android.app.Dialog
import android.content.DialogInterface
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.BackupPasswordDialogBinding
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.hideTextInputLayoutErrorOnTextChange
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.setOnEditorConfirmActionListener
import me.zhanghai.android.files.util.show

class BackupPasswordDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    private lateinit var binding: BackupPasswordDialogBinding

    private val listener: Listener
        get() = requireParentFragment() as Listener

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        binding = BackupPasswordDialogBinding.inflate(context.layoutInflater)
        binding.passwordEdit.hideTextInputLayoutErrorOnTextChange(binding.passwordLayout)
        binding.repeatEdit.hideTextInputLayoutErrorOnTextChange(binding.repeatLayout)
        binding.repeatLayout.isVisible = args.isExport
        val lastEdit = if (args.isExport) binding.repeatEdit else binding.passwordEdit
        lastEdit.setOnEditorConfirmActionListener { onOk() }
        return MaterialAlertDialogBuilder(context, theme)
            .setTitle(
                if (args.isExport) {
                    R.string.settings_backup_export_title
                } else {
                    R.string.settings_backup_import_title
                }
            )
            .setMessage(
                if (args.isExport) {
                    R.string.settings_backup_export_message
                } else {
                    R.string.settings_backup_import_message
                }
            )
            .setView(binding.root)
            .setPositiveButton(
                if (args.isExport) {
                    R.string.settings_backup_export_action
                } else {
                    R.string.settings_backup_import_action
                }, null
            )
            .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.cancel() }
            .create()
            .apply {
                setCanceledOnTouchOutside(false)
                // Override the listener here so that we have control over when to close the dialog.
                setOnShowListener {
                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { onOk() }
                }
                window!!.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
    }

    private fun onOk() {
        val password = binding.passwordEdit.text!!.toString()
        if (args.isExport) {
            if (password.length < MIN_PASSWORD_LENGTH) {
                binding.passwordLayout.error =
                    getString(R.string.settings_backup_password_error_short, MIN_PASSWORD_LENGTH)
                return
            }
            if (password != binding.repeatEdit.text!!.toString()) {
                binding.repeatLayout.error =
                    getString(R.string.settings_backup_password_error_different)
                return
            }
        } else if (password.isEmpty()) {
            binding.passwordLayout.error =
                getString(R.string.file_action_archive_password_error_empty)
            return
        }
        listener.onBackupPasswordEntered(args.uri, args.isExport, password)
        dismiss()
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)

        listener.onBackupPasswordCancelled(args.uri, args.isExport)
    }

    companion object {
        private const val MIN_PASSWORD_LENGTH = 8

        fun show(uri: Uri, isExport: Boolean, fragment: Fragment) {
            BackupPasswordDialogFragment().putArgs(Args(uri, isExport)).show(fragment)
        }
    }

    @Parcelize
    class Args(
        val uri: Uri,
        val isExport: Boolean
    ) : ParcelableArgs

    interface Listener {
        fun onBackupPasswordEntered(uri: Uri, isExport: Boolean, password: String)

        fun onBackupPasswordCancelled(uri: Uri, isExport: Boolean)
    }
}

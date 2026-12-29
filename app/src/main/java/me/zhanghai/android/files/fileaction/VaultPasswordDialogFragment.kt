/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.fileaction

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import android.os.Parcel
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.databinding.VaultPasswordDialogBinding
import me.zhanghai.android.files.filelist.getServerErrorMessage
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.provider.cryptomator.CryptomatorVaults
import me.zhanghai.android.files.provider.cryptomator.VaultPasswords
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.RemoteCallback
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.getArgs
import me.zhanghai.android.files.util.hideTextInputLayoutErrorOnTextChange
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.readParcelable
import me.zhanghai.android.files.util.setOnEditorConfirmActionListener
import me.zhanghai.android.files.util.showToast

class VaultPasswordDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    private lateinit var binding: VaultPasswordDialogBinding

    private var isUnlocking = false

    private var isListenerNotified = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        binding = VaultPasswordDialogBinding.inflate(context.layoutInflater)
        binding.passwordEdit.hideTextInputLayoutErrorOnTextChange(binding.passwordLayout)
        binding.passwordEdit.setOnEditorConfirmActionListener { onOk() }
        return MaterialAlertDialogBuilder(context, theme)
            .setTitle(getTitle(context))
            .setMessage(getMessage(args.vaultDirectory, context))
            .setView(binding.root)
            .setPositiveButton(R.string.vault_unlock, null)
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
        if (isUnlocking) {
            return
        }
        val password = binding.passwordEdit.text!!.toString()
        if (password.isEmpty()) {
            binding.passwordLayout.error =
                getString(R.string.file_action_archive_password_error_empty)
            return
        }
        val remember = binding.rememberCheck.isChecked
        val vaultDirectory = args.vaultDirectory
        setUnlocking(true)
        lifecycleScope.launch {
            val exception = withContext(Dispatchers.IO) {
                try {
                    CryptomatorVaults.unlock(vaultDirectory, password)
                    null
                } catch (e: Exception) {
                    e.printStackTrace()
                    e
                }
            }
            if (exception != null) {
                setUnlocking(false)
                binding.passwordLayout.error =
                    exception.getServerErrorMessage(requireContext()) ?: exception.toString()
                return@launch
            }
            if (remember) {
                withContext(Dispatchers.IO) {
                    try {
                        VaultPasswords.put(vaultDirectory, password)
                        null
                    } catch (e: Exception) {
                        e.printStackTrace()
                        e
                    }
                }?.let {
                    application.showToast(R.string.vault_remember_password_error, Toast.LENGTH_LONG)
                }
            } else {
                VaultPasswords.remove(vaultDirectory)
            }
            notifyListenerOnce(true)
            finish()
        }
    }

    private fun setUnlocking(unlocking: Boolean) {
        isUnlocking = unlocking
        binding.unlockingLayout.isVisible = unlocking
        binding.passwordEdit.isEnabled = !unlocking
        binding.rememberCheck.isEnabled = !unlocking
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !unlocking
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)

        notifyListenerOnce(false)
        finish()
    }

    fun onFinish() {
        notifyListenerOnce(false)
    }

    private fun notifyListenerOnce(successful: Boolean) {
        if (isListenerNotified) {
            return
        }
        args.listener(successful)
        isListenerNotified = true
    }

    companion object {
        fun getTitle(context: Context): String = context.getString(R.string.vault_password_title)

        fun getMessage(vaultDirectory: Path, context: Context): String =
            context.getString(R.string.vault_password_message_format, vaultDirectory.name)
    }

    @Parcelize
    class Args(
        val vaultDirectory: @WriteWith<ParcelableParceler> Path,
        val listener: @WriteWith<ListenerParceler>() (Boolean) -> Unit
    ) : ParcelableArgs {
        object ListenerParceler : Parceler<(Boolean) -> Unit> {
            override fun create(parcel: Parcel): (Boolean) -> Unit =
                parcel.readParcelable<RemoteCallback>()!!.let {
                    { successful ->
                        it.sendResult(Bundle().putArgs(ListenerArgs(successful)))
                    }
                }

            override fun ((Boolean) -> Unit).write(parcel: Parcel, flags: Int) {
                parcel.writeParcelable(
                    RemoteCallback {
                        val args = it.getArgs<ListenerArgs>()
                        this(args.successful)
                    }, flags
                )
            }

            @Parcelize
            private class ListenerArgs(val successful: Boolean) : ParcelableArgs
        }
    }
}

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
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import javax.crypto.Cipher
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
import me.zhanghai.android.files.provider.cryptomator.WrongPasswordException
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

    private var isFingerprintRequested = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        isFingerprintRequested =
            savedInstanceState?.getBoolean(STATE_IS_FINGERPRINT_REQUESTED) == true
        binding = VaultPasswordDialogBinding.inflate(context.layoutInflater)
        binding.rememberCheck.setOnCheckedChangeListener { _, _ -> updateFingerprintCheck() }
        binding.fingerprintButton.setOnClickListener { unlockWithFingerprint() }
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
        unlock(password, false)
    }

    private fun unlock(password: String, isSavedPassword: Boolean) {
        val vaultDirectory = args.vaultDirectory
        setUnlocking(true)
        lifecycleScope.launch {
            val exception = runCatchingInBackground {
                CryptomatorVaults.unlock(vaultDirectory, password)
            }
            if (exception != null) {
                setUnlocking(false)
                if (isSavedPassword && exception is WrongPasswordException) {
                    // The password of the vault was changed.
                    VaultPasswords.remove(vaultDirectory)
                    updateFingerprintButton()
                }
                binding.passwordLayout.error =
                    exception.getServerErrorMessage(requireContext()) ?: exception.toString()
                return@launch
            }
            if (isSavedPassword) {
                onUnlocked()
                return@launch
            }
            if (!binding.rememberCheck.isChecked) {
                VaultPasswords.remove(vaultDirectory)
                onUnlocked()
                return@launch
            }
            if (binding.fingerprintCheck.isVisible && binding.fingerprintCheck.isChecked) {
                saveWithFingerprint(password)
                return@launch
            }
            val saveException = runCatchingInBackground {
                VaultPasswords.put(vaultDirectory, password)
            }
            if (saveException != null) {
                showSaveError()
            }
            onUnlocked()
        }
    }

    private suspend fun runCatchingInBackground(block: () -> Unit): Exception? =
        withContext(Dispatchers.IO) {
            try {
                block()
                null
            } catch (e: Exception) {
                e.printStackTrace()
                e
            }
        }

    private fun saveWithFingerprint(password: String) {
        val cipher = try {
            VaultPasswords.createFingerprintEncryptCipher()
        } catch (e: Exception) {
            e.printStackTrace()
            showSaveError()
            onUnlocked()
            return
        }
        authenticate(
            cipher, R.string.vault_fingerprint_save_title, getString(android.R.string.cancel),
            {
                try {
                    VaultPasswords.putWithFingerprint(args.vaultDirectory, password, it)
                } catch (e: Exception) {
                    e.printStackTrace()
                    showSaveError()
                }
                onUnlocked()
            }, {
                showSaveError()
                onUnlocked()
            }
        )
    }

    private fun unlockWithFingerprint() {
        if (isUnlocking) {
            return
        }
        val vaultDirectory = args.vaultDirectory
        val cipher = VaultPasswords.createFingerprintDecryptCipher(vaultDirectory)
        if (cipher == null) {
            updateFingerprintButton()
            application.showToast(R.string.vault_fingerprint_error_changed, Toast.LENGTH_LONG)
            return
        }
        authenticate(
            cipher, R.string.vault_password_title, getString(R.string.vault_fingerprint_use_password),
            {
                val password = try {
                    VaultPasswords.getWithFingerprint(vaultDirectory, it)
                } catch (e: Exception) {
                    e.printStackTrace()
                    binding.passwordLayout.error = getString(R.string.vault_fingerprint_error)
                    null
                }
                if (password != null) {
                    unlock(password, true)
                }
            }, {}
        )
    }

    private fun authenticate(
        cipher: Cipher,
        @StringRes titleRes: Int,
        negativeButtonText: String,
        onSuccess: (Cipher) -> Unit,
        onError: () -> Unit
    ) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val resultCipher = result.cryptoObject?.cipher
                if (resultCipher != null) onSuccess(resultCipher) else onError()
            }

            // This is also called when cancelled, but not when a finger isn't recognized.
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError()
            }
        }
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(titleRes))
            .setSubtitle(args.vaultDirectory.name)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        BiometricPrompt(this, ContextCompat.getMainExecutor(requireContext()), callback)
            .authenticate(promptInfo, BiometricPrompt.CryptoObject(cipher))
    }

    private val isFingerprintAvailable: Boolean
        get() = BiometricManager.from(requireContext())
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    private fun updateFingerprintButton() {
        binding.fingerprintButton.isVisible = isFingerprintAvailable
            && VaultPasswords.needsFingerprint(args.vaultDirectory)
    }

    private fun updateFingerprintCheck() {
        binding.fingerprintCheck.isVisible = binding.rememberCheck.isChecked
            && isFingerprintAvailable
    }

    override fun onResume() {
        super.onResume()

        updateFingerprintCheck()
        updateFingerprintButton()
        if (!isFingerprintRequested && binding.fingerprintButton.isVisible) {
            isFingerprintRequested = true
            unlockWithFingerprint()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putBoolean(STATE_IS_FINGERPRINT_REQUESTED, isFingerprintRequested)
    }

    private fun showSaveError() {
        application.showToast(R.string.vault_remember_password_error, Toast.LENGTH_LONG)
    }

    private fun onUnlocked() {
        notifyListenerOnce(true)
        finish()
    }

    private fun setUnlocking(unlocking: Boolean) {
        isUnlocking = unlocking
        binding.unlockingLayout.isVisible = unlocking
        binding.passwordEdit.isEnabled = !unlocking
        binding.rememberCheck.isEnabled = !unlocking
        binding.fingerprintCheck.isEnabled = !unlocking
        binding.fingerprintButton.isEnabled = !unlocking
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
        private const val STATE_IS_FINGERPRINT_REQUESTED = "is_fingerprint_requested"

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

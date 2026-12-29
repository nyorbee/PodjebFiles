/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.settings

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VaultLockDialogBinding
import me.zhanghai.android.files.provider.cryptomator.CryptomatorVaults
import me.zhanghai.android.files.util.hideTextInputLayoutErrorOnTextChange
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.setOnEditorConfirmActionListener
import me.zhanghai.android.files.util.show
import me.zhanghai.android.files.util.valueCompat

class VaultLockDialogFragment : AppCompatDialogFragment() {
    private lateinit var binding: VaultLockDialogBinding

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        binding = VaultLockDialogBinding.inflate(context.layoutInflater)
        if (savedInstanceState == null) {
            val minutes = Settings.VAULT_LOCK_MINUTES.valueCompat
            binding.lockGroup.check(if (minutes > 0) R.id.lockAfterRadio else R.id.lockNeverRadio)
            binding.minutesEdit.setText((if (minutes > 0) minutes else DEFAULT_MINUTES).toString())
        }
        updateMinutesEnabled()
        binding.lockGroup.setOnCheckedChangeListener { _, _ -> updateMinutesEnabled() }
        binding.minutesEdit.hideTextInputLayoutErrorOnTextChange(binding.minutesLayout)
        binding.minutesEdit.setOnEditorConfirmActionListener { onOk() }
        return MaterialAlertDialogBuilder(context, theme)
            .setTitle(R.string.settings_vault_lock_title)
            .setView(binding.root)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .apply {
                // Override the listener here so that we have control over when to close the dialog.
                setOnShowListener {
                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { onOk() }
                }
            }
    }

    override fun onStart() {
        super.onStart()

        // The state of views is restored before this.
        updateMinutesEnabled()
    }

    private fun updateMinutesEnabled() {
        binding.minutesLayout.isEnabled =
            binding.lockGroup.checkedRadioButtonId == R.id.lockAfterRadio
    }

    private fun onOk() {
        val minutes = if (binding.lockGroup.checkedRadioButtonId == R.id.lockAfterRadio) {
            val value = binding.minutesEdit.text!!.toString().toIntOrNull()
            if (value == null || value !in 1..MAX_MINUTES) {
                binding.minutesLayout.error =
                    getString(R.string.settings_vault_lock_error, MAX_MINUTES)
                return
            }
            value
        } else {
            0
        }
        Settings.VAULT_LOCK_MINUTES.putValue(minutes)
        CryptomatorVaults.lockUnused()
        dismiss()
    }

    companion object {
        private const val DEFAULT_MINUTES = 15
        private const val MAX_MINUTES = 1440

        fun show(fragment: Fragment) {
            VaultLockDialogFragment().show(fragment)
        }
    }
}

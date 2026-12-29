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
import me.zhanghai.android.files.databinding.TrashDaysDialogBinding
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.hideTextInputLayoutErrorOnTextChange
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.setOnEditorConfirmActionListener
import me.zhanghai.android.files.util.show
import me.zhanghai.android.files.util.valueCompat

class TrashDaysDialogFragment : AppCompatDialogFragment() {
    private lateinit var binding: TrashDaysDialogBinding

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        binding = TrashDaysDialogBinding.inflate(context.layoutInflater)
        if (savedInstanceState == null) {
            val days = Settings.TRASH_DAYS.valueCompat
            binding.trashGroup.check(if (days > 0) R.id.trashAfterRadio else R.id.trashNeverRadio)
            binding.daysEdit.setText((if (days > 0) days else DEFAULT_DAYS).toString())
        }
        updateDaysEnabled()
        binding.trashGroup.setOnCheckedChangeListener { _, _ -> updateDaysEnabled() }
        binding.daysEdit.hideTextInputLayoutErrorOnTextChange(binding.daysLayout)
        binding.daysEdit.setOnEditorConfirmActionListener { onOk() }
        return MaterialAlertDialogBuilder(context, theme)
            .setTitle(R.string.settings_trash_title)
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
        updateDaysEnabled()
    }

    private fun updateDaysEnabled() {
        binding.daysLayout.isEnabled =
            binding.trashGroup.checkedRadioButtonId == R.id.trashAfterRadio
    }

    private fun onOk() {
        val days = if (binding.trashGroup.checkedRadioButtonId == R.id.trashAfterRadio) {
            val value = binding.daysEdit.text!!.toString().toIntOrNull()
            if (value == null || value !in 1..MAX_DAYS) {
                binding.daysLayout.error =
                    getString(R.string.settings_vault_lock_error, MAX_DAYS)
                return
            }
            value
        } else {
            0
        }
        Settings.TRASH_DAYS.putValue(days)
        Trash.deleteExpired()
        dismiss()
    }

    companion object {
        private const val DEFAULT_DAYS = 30
        private const val MAX_DAYS = 3650

        fun show(fragment: Fragment) {
            TrashDaysDialogFragment().show(fragment)
        }
    }
}

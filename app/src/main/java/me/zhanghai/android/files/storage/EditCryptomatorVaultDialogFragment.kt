/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.storage

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.databinding.EditCryptomatorVaultDialogBinding
import me.zhanghai.android.files.provider.cryptomator.CryptomatorVaults
import me.zhanghai.android.files.provider.cryptomator.VaultPasswords
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.setTextWithSelection
import me.zhanghai.android.files.util.showToast

class EditCryptomatorVaultDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    private lateinit var binding: EditCryptomatorVaultDialogBinding

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.storage_edit_vault_title)
            .apply {
                binding = EditCryptomatorVaultDialogBinding.inflate(context.layoutInflater)
                val vault = args.cryptomatorVault
                binding.nameLayout.placeholderText = vault.getDefaultName(context)
                if (savedInstanceState == null) {
                    binding.nameEdit.setTextWithSelection(vault.getName(context))
                }
                binding.pathText.setText(vault.description)
                updateButtons()
                binding.lockButton.setOnClickListener {
                    CryptomatorVaults.lock(vault.vaultDirectory)
                    application.showToast(R.string.vault_locked)
                    updateButtons()
                }
                binding.forgetPasswordButton.setOnClickListener {
                    VaultPasswords.remove(vault.vaultDirectory)
                    application.showToast(R.string.vault_password_forgotten)
                    updateButtons()
                }
                setView(binding.root)
            }
            .setPositiveButton(android.R.string.ok) { _, _ -> save() }
            .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.cancel() }
            .setNeutralButton(R.string.remove) { _, _ -> remove() }
            .create()

    private fun updateButtons() {
        val vaultDirectory = args.cryptomatorVault.vaultDirectory
        binding.lockButton.isVisible = CryptomatorVaults.isUnlocked(vaultDirectory)
        binding.forgetPasswordButton.isVisible = VaultPasswords.contains(vaultDirectory)
    }

    private fun save() {
        val customName = binding.nameEdit.text.toString()
            .takeIf { it.isNotEmpty() && it != binding.nameLayout.placeholderText }
        Storages.replace(args.cryptomatorVault.copy(customName = customName))
        finish()
    }

    // This only removes the vault from the list. Its files are kept.
    private fun remove() {
        val vaultDirectory = args.cryptomatorVault.vaultDirectory
        CryptomatorVaults.lock(vaultDirectory)
        VaultPasswords.remove(vaultDirectory)
        Storages.remove(args.cryptomatorVault)
        finish()
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)

        finish()
    }

    @Parcelize
    class Args(val cryptomatorVault: CryptomatorVault) : ParcelableArgs
}

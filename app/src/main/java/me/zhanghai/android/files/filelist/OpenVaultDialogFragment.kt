/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show

class OpenVaultDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    private val listener: Listener
        get() = requireParentFragment() as Listener

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.vault_open_title)
            .setMessage(R.string.vault_open_message)
            .setPositiveButton(R.string.vault_open) { _, _ ->
                listener.openVault(args.vaultDirectory, false)
            }
            .setNeutralButton(R.string.vault_open_and_add) { _, _ ->
                listener.openVault(args.vaultDirectory, true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()

    companion object {
        fun show(vaultDirectory: Path, fragment: Fragment) {
            OpenVaultDialogFragment().putArgs(Args(vaultDirectory)).show(fragment)
        }
    }

    @Parcelize
    class Args(val vaultDirectory: @WriteWith<ParcelableParceler> Path) : ParcelableArgs

    interface Listener {
        fun openVault(vaultDirectory: Path, addToStorages: Boolean)
    }
}

/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.storage

import android.os.Bundle
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.cryptomator.VaultCryptor
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.showToast

class AddCryptomatorVaultFragment : Fragment() {
    private val openDirectoryLauncher = registerForActivityResult(
        FileListActivity.OpenDirectoryContract(), this::onOpenDirectoryResult
    )

    @Deprecated("Deprecated in Java")
    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        if (savedInstanceState == null) {
            requireContext().showToast(R.string.storage_add_vault_hint, Toast.LENGTH_LONG)
            openDirectoryLauncher.launchSafe(null, this)
        }
    }

    private fun onOpenDirectoryResult(result: Path?) {
        if (result == null) {
            finish()
            return
        }
        application.showToast(R.string.storage_add_vault_checking)
        lifecycleScope.launch {
            val isVault = withContext(Dispatchers.IO) {
                result.resolve(VaultCryptor.CONFIG_FILE_NAME).exists()
                    || result.resolve(VaultCryptor.MASTERKEY_FILE_NAME).exists()
            }
            if (isVault) {
                CryptomatorVault.addIfMissing(result)
                application.showToast(R.string.storage_add_vault_done)
            } else {
                application.showToast(R.string.vault_error_not_vault, Toast.LENGTH_LONG)
            }
            finish()
        }
    }
}

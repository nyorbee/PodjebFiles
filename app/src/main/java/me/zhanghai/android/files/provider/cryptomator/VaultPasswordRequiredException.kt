/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.cryptomator

import android.content.Context
import java8.nio.file.Path
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import me.zhanghai.android.files.fileaction.VaultPasswordDialogActivity
import me.zhanghai.android.files.fileaction.VaultPasswordDialogFragment
import me.zhanghai.android.files.provider.common.UserAction
import me.zhanghai.android.files.provider.common.UserActionRequiredException
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs

class VaultPasswordRequiredException(
    val vaultDirectory: Path
) : UserActionRequiredException(vaultDirectory.toString(), null, "The vault is locked") {
    override fun getUserAction(continuation: Continuation<Boolean>, context: Context): UserAction =
        UserAction(
            VaultPasswordDialogActivity::class.createIntent().putArgs(
                VaultPasswordDialogFragment.Args(vaultDirectory) { continuation.resume(it) }
            ), VaultPasswordDialogFragment.getTitle(context),
            VaultPasswordDialogFragment.getMessage(vaultDirectory, context)
        )
}

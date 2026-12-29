/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import kotlin.random.Random
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.filelist.toUserFriendlyString
import me.zhanghai.android.files.provider.cryptomator.createCryptomatorRootPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.valueCompat

@Parcelize
data class CryptomatorVault(
    override val id: Long,
    override val customName: String?,
    val vaultDirectory: @WriteWith<ParcelableParceler> Path
) : Storage() {
    constructor(vaultDirectory: Path) : this(Random.nextLong(), null, vaultDirectory)

    override val iconRes: Int
        @DrawableRes
        get() = R.drawable.lock_icon_white_24dp

    override fun getDefaultName(context: Context): String = vaultDirectory.name

    override val description: String
        get() = vaultDirectory.toUserFriendlyString()

    override val path: Path
        get() = vaultDirectory.createCryptomatorRootPath()

    override fun createEditIntent(): Intent =
        EditCryptomatorVaultDialogActivity::class.createIntent()
            .putArgs(EditCryptomatorVaultDialogFragment.Args(this))

    companion object {
        fun addIfMissing(vaultDirectory: Path) {
            val isPresent = Settings.STORAGES.valueCompat.any {
                it is CryptomatorVault && it.vaultDirectory == vaultDirectory
            }
            if (!isPresent) {
                Storages.addOrReplace(CryptomatorVault(vaultDirectory))
            }
        }
    }
}

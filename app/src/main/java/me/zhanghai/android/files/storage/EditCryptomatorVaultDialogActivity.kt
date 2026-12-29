/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.storage

import android.os.Bundle
import android.view.View
import androidx.fragment.app.commit
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.putArgs

class EditCryptomatorVaultDialogActivity : AppActivity() {
    private val args by args<EditCryptomatorVaultDialogFragment.Args>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) {
            val fragment = EditCryptomatorVaultDialogFragment().putArgs(args)
            supportFragmentManager.commit {
                add(fragment, EditCryptomatorVaultDialogFragment::class.java.name)
            }
        }
    }
}

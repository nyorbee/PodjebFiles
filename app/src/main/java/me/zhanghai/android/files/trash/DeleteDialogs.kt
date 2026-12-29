/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.trash

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.valueCompat

/** The trash is the main button when it is possible, deleting permanently is always possible. */
fun MaterialAlertDialogBuilder.setDeleteMessageAndButtons(
    message: CharSequence,
    paths: Collection<Path>,
    onTrash: () -> Unit,
    onDelete: () -> Unit
): MaterialAlertDialogBuilder {
    val context = context
    val isTrashPossible = Trash.acceptsAll(paths)
    val hint = if (isTrashPossible) {
        getTrashDaysHint(context)
    } else {
        context.getString(R.string.trash_unsupported)
    }
    setMessage("$message\n\n$hint")
    setNegativeButton(android.R.string.cancel, null)
    if (isTrashPossible) {
        setPositiveButton(R.string.trash_move) { _, _ -> onTrash() }
        setNeutralButton(R.string.trash_delete_permanently) { _, _ -> onDelete() }
    } else {
        setPositiveButton(R.string.trash_delete_permanently) { _, _ -> onDelete() }
    }
    return this
}

fun getTrashDaysHint(context: Context): String {
    val days = Settings.TRASH_DAYS.valueCompat
    return if (days > 0) {
        context.getQuantityString(R.plurals.trash_days_hint_format, days, days)
    } else {
        context.getString(R.string.trash_never_hint)
    }
}

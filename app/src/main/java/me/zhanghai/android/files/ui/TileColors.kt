/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.ui

import android.content.Context
import androidx.annotation.ColorInt
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.isLightTheme
import me.zhanghai.android.files.util.isMaterial3Theme

/**
 * Colors of the tiles behind the icons of directories and storages. They follow the colors of the
 * app, but the tile is always the darker one.
 */
object TileColors {
    // In the dark theme the primary color is a light one.
    private fun usesContainer(context: Context): Boolean =
        context.isMaterial3Theme && !context.isLightTheme

    @ColorInt
    fun getTileColor(context: Context): Int =
        context.getColorByAttr(
            if (usesContainer(context)) {
                com.google.android.material.R.attr.colorPrimaryContainer
            } else {
                androidx.appcompat.R.attr.colorPrimary
            }
        )

    @ColorInt
    fun getIconColor(context: Context): Int =
        context.getColorByAttr(
            if (usesContainer(context)) {
                com.google.android.material.R.attr.colorOnPrimaryContainer
            } else {
                com.google.android.material.R.attr.colorOnPrimary
            }
        )
}

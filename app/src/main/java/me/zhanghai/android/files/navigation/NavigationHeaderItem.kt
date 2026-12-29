/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.navigation

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import me.zhanghai.android.files.app.defaultSharedPreferences

/** A title of a section in the side menu; a click hides or shows the section. */
class NavigationHeaderItem(
    private val key: String,
    @StringRes private val titleRes: Int
) : NavigationItem() {
    override val id: Long
        get() = titleRes.toLong()

    override val iconRes: Int? = null

    override fun getTitle(context: Context): String = context.getString(titleRes)

    var isCollapsed: Boolean
        get() = defaultSharedPreferences.getBoolean(preferenceKey, false)
        private set(value) {
            defaultSharedPreferences.edit { putBoolean(preferenceKey, value) }
        }

    private val preferenceKey: String
        get() = "navigation_section_collapsed_$key"

    override fun onClick(listener: Listener) {
        isCollapsed = !isCollapsed
        listener.onSectionCollapsedChanged()
    }
}

/** Without the items of collapsed sections. A section ends at the next header or divider. */
fun List<NavigationItem?>.withoutCollapsed(): List<NavigationItem?> {
    var isCollapsed = false
    return filter { item ->
        when (item) {
            null -> {
                isCollapsed = false
                true
            }
            is NavigationHeaderItem -> {
                isCollapsed = item.isCollapsed
                true
            }
            else -> !isCollapsed
        }
    }
}

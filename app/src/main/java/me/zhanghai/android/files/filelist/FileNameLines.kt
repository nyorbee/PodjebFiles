/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

// The order is persisted in settings, see pref_entry_values_file_name_lines.
enum class FileNameLines(val maxLines: Int) {
    ONE(1),
    TWO(2),
    THREE(3),
    ALL(Int.MAX_VALUE)
}

/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getDimensionPixelSize

/** Thin lines between the rows of the list, starting where the names start. */
class FileListDividerDecoration(
    context: Context,
    private val isEnabled: () -> Boolean
) : RecyclerView.ItemDecoration() {
    private val startMargin = context.getDimensionPixelSize(R.dimen.content_start_margin)
    private val paint = Paint().apply {
        color = ColorUtils.setAlphaComponent(
            context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), 0x1A
        )
        strokeWidth = 1f
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (!isEnabled()) {
            return
        }
        val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = if (isRtl) 0f else startMargin.toFloat()
        val right = (if (isRtl) parent.width - startMargin else parent.width).toFloat()
        for (index in 0..<parent.childCount) {
            val child = parent.getChildAt(index)
            val y = child.bottom + child.translationY - 0.5f
            canvas.drawLine(left, y, right, y, paint)
        }
    }
}

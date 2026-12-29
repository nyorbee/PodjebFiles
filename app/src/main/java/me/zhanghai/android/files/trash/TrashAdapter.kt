/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.trash

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.getColorCompat
import me.zhanghai.android.files.databinding.TrashItemBinding
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.tileColorRes
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.TileColors
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.valueCompat
import java.time.Instant
import java.util.concurrent.TimeUnit

class TrashAdapter(
    private val onClick: (TrashItem) -> Unit
) : RecyclerView.Adapter<TrashAdapter.ViewHolder>() {
    private var content = TrashContent(emptyList(), emptyMap(), true)
    private var selectedIds = emptySet<String>()

    @SuppressLint("NotifyDataSetChanged")
    fun setContent(content: TrashContent) {
        this.content = content
        notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun setSelectedIds(selectedIds: Set<String>) {
        this.selectedIds = selectedIds
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = content.items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(TrashItemBinding.inflate(parent.context.layoutInflater, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = content.items[position]
        val binding = holder.binding
        val context = binding.root.context
        val mimeType = if (item.isDirectory) {
            MimeType.DIRECTORY
        } else {
            MimeType.guessFromPath(item.name)
        }
        binding.iconImage.setImageResource(mimeType.iconRes)
        val tileColor = if (item.isDirectory) {
            TileColors.getTileColor(context)
        } else {
            context.getColorCompat(mimeType.tileColorRes)
        }
        binding.iconImage.backgroundTintList = ColorStateList.valueOf(tileColor)
        binding.iconImage.imageTintList = ColorStateList.valueOf(
            if (item.isDirectory) TileColors.getIconColor(context) else Color.WHITE
        )
        binding.nameText.text = item.name
        binding.pathText.text = item.originalPath?.parent?.toString()
            ?: context.getString(R.string.trash_unknown_path)
        binding.descriptionText.text = listOfNotNull(
            content.sizes[item.id]?.asFileSize()?.formatHumanReadable(context),
            item.deletionTimeMillis?.let { Instant.ofEpochMilli(it).formatShort(context) }
        ).joinToString(" · ")
        binding.remainingText.text = getRemainingDays(item)?.let {
            context.getQuantityString(R.plurals.trash_days_left_format, it, it)
        }
        binding.checkBox.isChecked = item.id in selectedIds
        binding.root.setOnClickListener { onClick(item) }
    }

    private fun getRemainingDays(item: TrashItem): Int? {
        val days = Settings.TRASH_DAYS.valueCompat
        val deletionTimeMillis = item.deletionTimeMillis
        if (days <= 0 || deletionTimeMillis == null) {
            return null
        }
        val remainingMillis =
            deletionTimeMillis + TimeUnit.DAYS.toMillis(days.toLong()) - System.currentTimeMillis()
        val dayMillis = TimeUnit.DAYS.toMillis(1)
        return ((remainingMillis + dayMillis - 1) / dayMillis).toInt().coerceIn(0, days)
    }

    class ViewHolder(val binding: TrashItemBinding) : RecyclerView.ViewHolder(binding.root)
}

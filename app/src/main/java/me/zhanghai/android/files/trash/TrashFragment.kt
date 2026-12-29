/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.trash

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.TrashFragmentBinding
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.ui.ScrollingViewOnApplyWindowInsetsListener
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.getQuantityString

class TrashFragment : Fragment() {
    private val viewModel by viewModels<TrashViewModel>()

    private lateinit var binding: TrashFragmentBinding

    private lateinit var adapter: TrashAdapter

    private val isBusy: Boolean
        get() = Trash.progressLiveData.value != null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        TrashFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        binding.hintText.text = getTrashDaysHint(requireContext())
        adapter = TrashAdapter {
            if (!isBusy) {
                viewModel.toggle(it.id)
            }
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(activity)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.setOnApplyWindowInsetsListener(
            ScrollingViewOnApplyWindowInsetsListener(binding.recyclerView)
        )

        val viewLifecycleOwner = viewLifecycleOwner
        Trash.changedLiveData.observe(viewLifecycleOwner) { viewModel.load() }
        Trash.progressLiveData.observe(viewLifecycleOwner) { onProgressChanged(it) }
        viewModel.contentLiveData.observe(viewLifecycleOwner) { onContentChanged(it) }
        viewModel.selectedIdsLiveData.observe(viewLifecycleOwner) {
            adapter.setSelectedIds(it)
            updateToolbar()
        }
    }

    private fun onContentChanged(content: TrashContent?) {
        binding.loadingProgress.isVisible = content == null
        if (content != null) {
            adapter.setContent(content)
            viewModel.retainSelection(content.items.map { it.id }.toSet())
        }
        binding.emptyText.isVisible = content != null && content.items.isEmpty()
        updateToolbar()
    }

    private fun onProgressChanged(progress: TrashProgress?) {
        binding.operationLayout.isVisible = progress != null
        if (progress != null) {
            val percentage = if (progress.total > 0) progress.done * 100 / progress.total else 0
            binding.operationProgress.progress = percentage
            binding.operationText.text = getString(
                if (progress.isRestore) {
                    R.string.trash_restore_progress_format
                } else {
                    R.string.trash_delete_progress_format
                }, progress.done, progress.total, percentage
            )
        }
        updateToolbar()
    }

    private fun updateToolbar() {
        val content = viewModel.contentLiveData.value
        val selectedCount = viewModel.selectedIds.size
        binding.toolbar.subtitle = when {
            selectedCount > 0 ->
                getQuantityString(R.plurals.trash_selected_format, selectedCount, selectedCount)
            content == null || content.items.isEmpty() -> null
            else -> {
                val count = content.items.size
                val countText =
                    getQuantityString(R.plurals.file_item_directory_count_format, count, count)
                if (content.isCounted) {
                    val size = content.sizes.values.sum().asFileSize()
                    "$countText, ${size.formatHumanReadable(requireContext())}"
                } else {
                    countText
                }
            }
        }
        requireActivity().invalidateOptionsMenu()
    }

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.trash, menu)
    }

    @Deprecated("Deprecated in Java")
    override fun onPrepareOptionsMenu(menu: Menu) {
        val hasItems = !viewModel.contentLiveData.value?.items.isNullOrEmpty() && !isBusy
        val hasSelection = hasItems && viewModel.selectedIds.isNotEmpty()
        menu.findItem(R.id.action_restore).isVisible = hasSelection
        menu.findItem(R.id.action_delete).isVisible = hasSelection
        menu.findItem(R.id.action_select_all).isVisible = hasItems
        menu.findItem(R.id.action_empty).isVisible = hasItems
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.action_restore -> {
                FileJobService.restoreFromTrash(viewModel.selectedItems, requireContext())
                viewModel.clearSelection()
                true
            }
            R.id.action_delete -> {
                val items = viewModel.selectedItems
                confirmDelete(
                    getQuantityString(R.plurals.trash_delete_message_format, items.size, items.size),
                    items
                )
                true
            }
            R.id.action_select_all -> {
                viewModel.selectAll()
                true
            }
            R.id.action_empty -> {
                confirmDelete(
                    getString(R.string.trash_empty_message),
                    viewModel.contentLiveData.value?.items.orEmpty()
                )
                true
            }
            else -> {
                @Suppress("DEPRECATION")
                super.onOptionsItemSelected(item)
            }
        }

    private fun confirmDelete(message: String, items: List<TrashItem>) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(message)
            .setPositiveButton(R.string.trash_delete_permanently) { _, _ ->
                FileJobService.deleteFromTrash(items, requireContext())
                viewModel.clearSelection()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

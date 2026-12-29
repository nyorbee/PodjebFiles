/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.trash

import android.os.AsyncTask
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import java8.nio.file.FileVisitResult
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.SimpleFileVisitor
import java8.nio.file.attribute.BasicFileAttributes
import java.io.IOException

/** @property sizes sizes of items by their ID, directories are added after they were counted */
class TrashContent(val items: List<TrashItem>, val sizes: Map<String, Long>, val isCounted: Boolean)

class TrashViewModel : ViewModel() {
    private val _contentLiveData = MutableLiveData<TrashContent?>()

    /** Null while loading for the first time. */
    val contentLiveData: LiveData<TrashContent?>
        get() = _contentLiveData

    private val _selectedIdsLiveData = MutableLiveData<Set<String>>(emptySet())
    val selectedIdsLiveData: LiveData<Set<String>>
        get() = _selectedIdsLiveData

    val selectedIds: Set<String>
        get() = _selectedIdsLiveData.value!!

    val selectedItems: List<TrashItem>
        get() = _contentLiveData.value?.items.orEmpty().filter { it.id in selectedIds }

    @Volatile
    private var generation = 0

    fun load() {
        val currentGeneration = ++generation
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            val items = mutableListOf<TrashItem>()
            for (directory in Trash.getDirectories()) {
                try {
                    items.addAll(directory.list())
                } catch (e: IOException) {
                    e.printStackTrace()
                }
            }
            items.sortByDescending { it.deletionTimeMillis ?: 0 }
            val sizes = mutableMapOf<String, Long>()
            items.filter { !it.isDirectory }.forEach { sizes[it.id] = it.size }
            post(currentGeneration, TrashContent(items, sizes.toMap(), sizes.size == items.size))
            for (item in items) {
                if (!item.isDirectory) {
                    continue
                }
                if (generation != currentGeneration) {
                    return@execute
                }
                sizes[item.id] = getDirectorySize(item.path)
            }
            post(currentGeneration, TrashContent(items, sizes, true))
        }
    }

    private fun post(contentGeneration: Int, content: TrashContent) {
        if (generation == contentGeneration) {
            _contentLiveData.postValue(content)
        }
    }

    private fun getDirectorySize(directory: Path): Long {
        var size = 0L
        try {
            Files.walkFileTree(directory, object : SimpleFileVisitor<Path>() {
                override fun visitFile(
                    file: Path,
                    attributes: BasicFileAttributes
                ): FileVisitResult {
                    size += attributes.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(
                    file: Path,
                    exception: IOException
                ): FileVisitResult = FileVisitResult.CONTINUE
            })
        } catch (e: IOException) {
            e.printStackTrace()
        }
        return size
    }

    fun toggle(id: String) {
        val ids = selectedIds
        _selectedIdsLiveData.value = if (id in ids) ids - id else ids + id
    }

    fun selectAll() {
        _selectedIdsLiveData.value =
            _contentLiveData.value?.items.orEmpty().map { it.id }.toSet()
    }

    fun clearSelection() {
        _selectedIdsLiveData.value = emptySet()
    }

    fun retainSelection(ids: Set<String>) {
        val newIds = selectedIds.filter { it in ids }.toSet()
        if (newIds.size != selectedIds.size) {
            _selectedIdsLiveData.value = newIds
        }
    }
}

/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.navigation

import android.os.AsyncTask
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.lifecycle.LiveData
import me.zhanghai.android.files.provider.webdav.findWebDavQuota
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.WebDavServer
import me.zhanghai.android.files.util.valueCompat
import java.util.concurrent.ConcurrentHashMap

/** @property total null when there is no limit */
class ServerQuota(val used: Long, val total: Long?)

/** Used space of Nextcloud and other WebDAV servers for the side menu, only kept in memory. */
object ServerQuotas : LiveData<Unit>() {
    private const val REFRESH_INTERVAL_MILLIS = 5 * 60 * 1000L

    private val quotas = ConcurrentHashMap<String, ServerQuota>()
    private val refreshTimes = mutableMapOf<String, Long>()

    private val WebDavServer.key: String
        get() = "$id ${path.toUri()}"

    operator fun get(server: WebDavServer): ServerQuota? = quotas[server.key]

    @MainThread
    fun refresh() {
        val time = SystemClock.elapsedRealtime()
        for (server in Settings.STORAGES.valueCompat) {
            if (server !is WebDavServer || !server.isVisible) {
                continue
            }
            val key = server.key
            val refreshTime = refreshTimes[key]
            if (refreshTime != null && time - refreshTime < REFRESH_INTERVAL_MILLIS) {
                continue
            }
            refreshTimes[key] = time
            AsyncTask.THREAD_POOL_EXECUTOR.execute {
                val (used, available) = try {
                    server.path.findWebDavQuota()
                } catch (e: Exception) {
                    // The address of the server stays in the menu.
                    e.printStackTrace()
                    return@execute
                }
                if (used != null) {
                    quotas[key] = ServerQuota(used, available?.let { used + it })
                    postValue(Unit)
                }
            }
        }
    }
}

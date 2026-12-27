/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.webdav.client

import okhttp3.HttpUrl

/** The addresses that belong to a file on Nextcloud. */
class NextcloudUrls private constructor(
    private val url: HttpUrl,
    private val baseSegments: List<String>,
    private val username: String?,
    private val fileSegments: List<String>
) {
    /** `null` when we don't know the ID of the user. */
    fun getUploadDirectoryUrl(uploadId: String): HttpUrl? {
        val username = username ?: return null
        return newBuilder(listOf("remote.php", "dav", "uploads", username, uploadId)).build()
    }

    fun getPreviewUrl(size: Int): HttpUrl =
        newBuilder(listOf("index.php", "core", "preview.png"))
            .addQueryParameter("file", "/" + fileSegments.joinToString("/"))
            .addQueryParameter("x", size.toString())
            .addQueryParameter("y", size.toString())
            .addQueryParameter("a", "1")
            .addQueryParameter("forceIcon", "0")
            .build()

    private fun newBuilder(segments: List<String>): HttpUrl.Builder {
        val builder = url.newBuilder().encodedPath("/").query(null)
        for (segment in baseSegments + segments) {
            builder.addPathSegment(segment)
        }
        return builder
    }

    companion object {
        /** @return `null` if this isn't a file on Nextcloud */
        fun of(url: HttpUrl): NextcloudUrls? {
            val segments = url.pathSegments.filter { it.isNotEmpty() }
            val index = segments.indexOf("remote.php")
            if (index == -1) {
                return null
            }
            val baseSegments = segments.take(index)
            return when (segments.getOrNull(index + 1)) {
                // remote.php/dav/files/USER/...
                "dav" ->
                    if (segments.getOrNull(index + 2) == "files" && segments.size > index + 4) {
                        NextcloudUrls(
                            url, baseSegments, segments[index + 3], segments.drop(index + 4)
                        )
                    } else {
                        null
                    }
                // remote.php/webdav/...
                "webdav" ->
                    if (segments.size > index + 2) {
                        NextcloudUrls(url, baseSegments, null, segments.drop(index + 2))
                    } else {
                        null
                    }
                else -> null
            }
        }
    }
}

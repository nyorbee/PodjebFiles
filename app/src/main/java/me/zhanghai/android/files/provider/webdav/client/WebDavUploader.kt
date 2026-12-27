/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.webdav.client

import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.exception.DavException
import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.exception.NotFoundException
import at.bitfire.dav4jvm.property.webdav.GetContentLength
import at.bitfire.dav4jvm.property.webdav.ResourceType
import java8.nio.file.Path as Java8Path
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.webdav.toFileSystemException
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.TimeUnit

class WebDavUploader(
    private val client: OkHttpClient,
    private val path: Client.Path
) : UploadOutputStream.Uploader {
    private val url = path.url

    override fun putWhole(data: ByteArray, size: Int) {
        // This isn't retried, because the file might have been changed by someone else since then.
        put(url, data, size, null)
    }

    override fun startChunks(): UploadOutputStream.ChunkedUpload? {
        val directoryUrl = NextcloudUrls.of(url)
            ?.getUploadDirectoryUrl("podjebfiles-${UUID.randomUUID()}") ?: return null
        try {
            wrapDavException {
                DavResource(client, directoryUrl)
                    .mkCol(null, headers = headersOf("Destination", url.toString())) {}
            }
        } catch (e: IOException) {
            val code = e.httpCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND || code == HttpURLConnection.HTTP_FORBIDDEN
                || code == HttpURLConnection.HTTP_BAD_METHOD
                || code == HttpURLConnection.HTTP_CONFLICT
                || code == HttpURLConnection.HTTP_NOT_IMPLEMENTED) {
                // The server doesn't have chunked upload.
                e.printStackTrace()
                return null
            }
            throw e
        }
        return NextcloudChunkedUpload(directoryUrl)
    }

    override fun openStreaming(): OutputStream {
        val outputStream = wrapDavException { DavResource(client, url).putCompat() }
        return object : OutputStream() {
            override fun write(b: Int) {
                outputStream.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                outputStream.write(b, off, len)
            }

            override fun close() {
                wrapDavException { outputStream.close() }
            }
        }
    }

    override fun getStoredSize(): Long? =
        retryOnFailure {
            wrapDavException {
                Client.findProperties(
                    DavResource(client, url), ResourceType.NAME, GetContentLength.NAME
                )[GetContentLength::class.java]?.contentLength
            }
        }

    override fun onUploaded() {
        LocalWatchService.onEntryModified(path as Java8Path)
    }

    private fun put(url: HttpUrl, data: ByteArray, size: Int, destination: HttpUrl?) {
        val request = Request.Builder()
            .url(url)
            .put(data.toRequestBody(null, 0, size))
            .apply {
                if (destination != null) {
                    header("Destination", destination.toString())
                }
            }
            .build()
        execute(client, request)
    }

    private fun execute(client: OkHttpClient, request: Request) {
        client.newCall(request).execute().use { checkSuccess(it) }
    }

    private fun checkSuccess(response: Response) {
        // 207 means that something has failed.
        if (!response.isSuccessful || response.code == HTTP_MULTI_STATUS) {
            wrapDavException { throw HttpException(response) }
        }
    }

    private fun <T> wrapDavException(block: () -> T): T =
        try {
            block()
        } catch (e: DavException) {
            throw e.toFileSystemException(path.toString())
        }

    private val IOException.httpCode: Int?
        get() = generateSequence<Throwable>(this) { it.cause }.take(5)
            .firstNotNullOfOrNull { (it as? HttpException)?.code }

    /** Only for requests that can be sent again safely. */
    private fun <T> retryOnFailure(block: () -> T): T {
        var tryCount = 0
        while (true) {
            try {
                return block()
            } catch (e: IOException) {
                ++tryCount
                val code = e.httpCode
                val isCancelled = generateSequence<Throwable>(e) { it.cause }.take(5)
                    .any { it is InterruptedIOException && it !is SocketTimeoutException }
                if (tryCount >= MAX_TRY_COUNT || isCancelled || (code != null && code < 500)) {
                    throw e
                }
                e.printStackTrace()
                sleep(RETRY_DELAY_MILLIS)
            }
        }
    }

    private fun sleep(millis: Long) {
        try {
            Thread.sleep(millis)
        } catch (e: InterruptedException) {
            throw InterruptedIOException().apply { initCause(e) }
        }
    }

    /** @see "https://docs.nextcloud.com/server/latest/developer_manual/client_apis/WebDAV/chunking.html" */
    private inner class NextcloudChunkedUpload(
        private val directoryUrl: HttpUrl
    ) : UploadOutputStream.ChunkedUpload {
        private var chunkCount = 0

        override fun putChunk(data: ByteArray, size: Int) {
            ++chunkCount
            val chunkUrl = directoryUrl.newBuilder().addPathSegment(chunkCount.toString()).build()
            retryOnFailure { put(chunkUrl, data, size, url) }
        }

        override fun finish(totalSize: Long) {
            val request = Request.Builder()
                .url(directoryUrl.newBuilder().addPathSegment(".file").build())
                .method("MOVE", null)
                .header("Destination", url.toString())
                .header("OC-Total-Length", totalSize.toString())
                .build()
            // The server puts the chunks together now, which takes a while for a large file.
            val finishClient = client.newBuilder()
                .readTimeout(FINISH_TIMEOUT_MINUTES, TimeUnit.MINUTES)
                .retryOnConnectionFailure(false)
                .build()
            try {
                execute(finishClient, request)
            } catch (e: IOException) {
                val code = e.httpCode
                val isCancelled = generateSequence<Throwable>(e) { it.cause }.take(5)
                    .any { it is InterruptedIOException && it !is SocketTimeoutException }
                if (isCancelled || (code != null && code !in GATEWAY_ERROR_CODES)) {
                    throw e
                }
                // Something in front of the server has given up waiting, but the server is likely
                // still working.
                e.printStackTrace()
                if (!waitForFinish(totalSize)) {
                    throw e
                }
            }
        }

        private fun waitForFinish(totalSize: Long): Boolean {
            repeat(FINISH_CHECK_COUNT) {
                sleep(FINISH_CHECK_INTERVAL_MILLIS)
                try {
                    // The server deletes the chunks when it is done.
                    if (!isDirectoryPresent() && getStoredSize() == totalSize) {
                        return true
                    }
                } catch (e: InterruptedIOException) {
                    if (e !is SocketTimeoutException) {
                        throw e
                    }
                    e.printStackTrace()
                } catch (e: IOException) {
                    e.printStackTrace()
                }
            }
            return false
        }

        private fun isDirectoryPresent(): Boolean =
            try {
                Client.findProperties(DavResource(client, directoryUrl), ResourceType.NAME)
                true
            } catch (e: NotFoundException) {
                false
            } catch (e: DavException) {
                throw e.toFileSystemException(path.toString())
            }

        override fun abort() {
            // The server also does this by itself after a day.
            // Cancelling interrupts the thread, which would cancel this request as well.
            val wasInterrupted = Thread.interrupted()
            try {
                client.newCall(Request.Builder().url(directoryUrl).delete().build()).execute()
                    .close()
            } catch (e: IOException) {
                e.printStackTrace()
            } finally {
                if (wasInterrupted) {
                    Thread.currentThread().interrupt()
                }
            }
        }
    }

    companion object {
        private const val HTTP_MULTI_STATUS = 207

        private const val MAX_TRY_COUNT = 3
        private const val RETRY_DELAY_MILLIS = 2_000L

        private const val FINISH_TIMEOUT_MINUTES = 10L
        private const val FINISH_CHECK_COUNT = 40
        private const val FINISH_CHECK_INTERVAL_MILLIS = 15_000L

        // Including the ones made up by Cloudflare.
        private val GATEWAY_ERROR_CODES = setOf(408, 502, 503, 504, 520, 522, 524)
    }
}

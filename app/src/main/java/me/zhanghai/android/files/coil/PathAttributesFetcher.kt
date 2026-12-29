/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.coil

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.core.graphics.drawable.toDrawable
import coil.ImageLoader
import coil.decode.ImageSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.Options
import coil.size.Dimension
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.use
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isMedia
import me.zhanghai.android.files.file.isPdf
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.file.lastModifiedInstant
import me.zhanghai.android.files.filelist.isRemotePath
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.filelist.shouldReadRemoteFileForThumbnail
import me.zhanghai.android.files.provider.common.AndroidFileTypeDetector
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.content.resolver.ResolverException
import me.zhanghai.android.files.provider.cryptomator.isCryptomatorPath
import me.zhanghai.android.files.provider.document.documentSupportsThumbnail
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.getDimensionPixelSize
import me.zhanghai.android.files.util.getPackageArchiveInfoCompat
import me.zhanghai.android.files.util.isGetPackageArchiveInfoCompatible
import me.zhanghai.android.files.util.isMediaMetadataRetrieverCompatible
import me.zhanghai.android.files.util.runWithCancellationSignal
import me.zhanghai.android.files.util.setDataSource
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.buffer
import okio.source
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import me.zhanghai.android.files.provider.webdav.client.Client as WebDavClient
import me.zhanghai.android.files.util.setDataSource as appSetDataSource

class PathAttributesKeyer : Keyer<Pair<Path, BasicFileAttributes>> {
    override fun key(data: Pair<Path, BasicFileAttributes>, options: Options): String {
        val (path, attributes) = data
        return "$path:${attributes.lastModifiedInstant.toEpochMilli()}"
    }
}

class PathAttributesFetcher(
    private val data: Pair<Path, BasicFileAttributes>,
    private val options: Options,
    private val imageLoader: ImageLoader,
    private val appIconFetcherFactory: AppIconFetcher.Factory<Path>,
    private val videoFrameFetcherFactory: VideoFrameFetcher.Factory<Path>,
    private val pdfPageFetcherFactory: PdfPageFetcher.Factory<Path>
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val (path, attributes) = data
        val (width, height) = options.size
        // @see android.provider.MediaStore.ThumbnailConstants.MINI_SIZE
        // Podjebfiles: the grid is larger than that on many phones, but remote files still need the
        // cheap way there. The image viewer asks for the original size, which isn't in pixels.
        val isThumbnail = width is Dimension.Pixels && height is Dimension.Pixels
            && ((width.px <= 512 && height.px <= 384) || path.isRemotePath)
        if (isThumbnail && path.isCryptomatorPath) {
            return fetchVaultThumbnail(path, attributes)
        }
        if (isThumbnail) {
            width as Dimension.Pixels
            height as Dimension.Pixels
            if (path.isDocumentPath && attributes.documentSupportsThumbnail) {
                val thumbnail = runWithCancellationSignal { signal ->
                    try {
                        DocumentResolver.getThumbnail(
                            path as DocumentResolver.Path, width.px, height.px, signal
                        )
                    } catch (e: ResolverException) {
                        e.printStackTrace()
                        null
                    }
                }
                if (thumbnail != null) {
                    return DrawableResult(
                        thumbnail.toDrawable(options.context.resources), true, path.dataSource
                    )
                }
            }
            if (path.isRemotePath) {
                val mimeType = AndroidFileTypeDetector.getMimeType(path, attributes).asMimeType()
                if (!path.shouldReadRemoteFileForThumbnail(mimeType)) {
                    error("Cannot read $path for thumbnail")
                }
                return fetchRemoteThumbnail(path, attributes, mimeType)
            }
        }
        return fetchContent(false)
    }

    // Podjebfiles: nothing from a vault may be written to the storage without encryption, so these
    // thumbnails are only kept in memory.
    private suspend fun fetchVaultThumbnail(
        path: Path,
        attributes: BasicFileAttributes
    ): FetchResult? {
        val mimeType = AndroidFileTypeDetector.getMimeType(path, attributes).asMimeType()
        if (path.isRemotePath && !path.shouldReadRemoteFileForThumbnail(mimeType)) {
            error("Cannot read $path for thumbnail")
        }
        val semaphore =
            if (mimeType.isVideo) remoteVideoThumbnailSemaphore else remoteThumbnailSemaphore
        return semaphore.withPermit {
            when {
                mimeType.isImage -> {
                    if (attributes.size() > MAX_VAULT_IMAGE_SIZE) {
                        return@withPermit null
                    }
                    val buffer = Buffer()
                    val inputStream = path.newInputStream()
                    try {
                        val bytes = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val size = inputStream.read(bytes)
                            if (size == -1) {
                                break
                            }
                            buffer.write(bytes, 0, size)
                        }
                    } finally {
                        inputStream.close()
                    }
                    SourceResult(
                        ImageSource(buffer, options.context), mimeType.value, path.dataSource
                    )
                }
                mimeType.value == MIME_TYPE_MP3 && path.name.endsWith(".mp3", true) -> {
                    val inputStream = path.newInputStream()
                    val cover = try {
                        Id3CoverReader.read(inputStream)
                    } finally {
                        inputStream.close()
                    } ?: return@withPermit null
                    SourceResult(
                        ImageSource(Buffer().write(cover), options.context), null, path.dataSource
                    )
                }
                mimeType.isMedia -> fetchContent(false)
                else -> null
            }
        }
    }

    // Podjebfiles: use the cheapest way to get a thumbnail, and only do it once for a file.
    private suspend fun fetchRemoteThumbnail(
        path: Path,
        attributes: BasicFileAttributes,
        mimeType: MimeType
    ): FetchResult? {
        RemoteThumbnailCache.get(path, attributes)?.let { return createCachedResult(it, path) }
        if (mimeType.isVideo) {
            return fetchRemoteVideoThumbnail(path, attributes)
        }
        // Only read a few files at a time so that we don't choke the server.
        return remoteThumbnailSemaphore.withPermit {
            // M4A files have the same MIME type here, but not the same tag.
            if (mimeType.value == MIME_TYPE_MP3 && path.name.endsWith(".mp3", true)) {
                val inputStream = openFirstPart(path)
                val cover = try {
                    Id3CoverReader.read(inputStream)
                } finally {
                    inputStream.close()
                }
                createCachedResult(RemoteThumbnailCache.put(path, attributes, cover), path)
            } else {
                val preview = getNextcloudPreview(path)
                if (preview != null) {
                    createCachedResult(RemoteThumbnailCache.put(path, attributes, preview), path)
                } else {
                    fetchContent(true)
                }
            }
        }
    }

    // Videos have a separate permit, so that a slow one doesn't hold up covers and photos.
    private suspend fun fetchRemoteVideoThumbnail(
        path: Path,
        attributes: BasicFileAttributes
    ): FetchResult? {
        val key = path.toUri().toString()
        if (key in failedRemoteVideos) {
            return null
        }
        return remoteVideoThumbnailSemaphore.withPermit {
            val preview = getNextcloudPreview(path)
            if (preview != null) {
                return@withPermit createCachedResult(
                    RemoteThumbnailCache.put(path, attributes, preview), path
                )
            }
            val result = fetchContent(true)
            if (result == null) {
                // Don't try again until the app is restarted.
                failedRemoteVideos += key
            } else if (result is DrawableResult) {
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap
                if (bitmap != null) {
                    val outputStream = ByteArrayOutputStream()
                    if (bitmap.compress(Bitmap.CompressFormat.JPEG, 85, outputStream)) {
                        RemoteThumbnailCache.put(path, attributes, outputStream.toByteArray())
                    }
                }
            }
            result
        }
    }

    private fun createCachedResult(file: File, path: Path): FetchResult? {
        if (file.length() == 0L) {
            return null
        }
        return SourceResult(
            ImageSource(file.toOkioPath(), FileSystem.SYSTEM, null, null), null, path.dataSource
        )
    }

    private fun openFirstPart(path: Path): InputStream =
        if (path is WebDavClient.Path) WebDavClient.getFirstPart(path) else path.newInputStream()

    private fun getNextcloudPreview(path: Path): ByteArray? {
        if (path !is WebDavClient.Path) {
            return null
        }
        return try {
            WebDavClient.getNextcloudPreview(path, NEXTCLOUD_PREVIEW_SIZE)
        } catch (e: IOException) {
            e.printStackTrace()
            null
        }
    }

    private suspend fun fetchContent(isRemoteThumbnail: Boolean): FetchResult? {
        val (path, attributes) = data
        val mimeType = AndroidFileTypeDetector.getMimeType(path, attributes).asMimeType()
        when {
            mimeType.isApk && path.isGetPackageArchiveInfoCompatible -> {
                try {
                    return appIconFetcherFactory.create(path, options, imageLoader).fetch()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            mimeType.isImage || mimeType == MimeType.GENERIC -> {
                if (isRemoteThumbnail) {
                    return SourceResult(
                        downloadImage(path),
                        if (mimeType != MimeType.GENERIC) mimeType.value else null, path.dataSource
                    )
                }
                val inputStream = path.newInputStream()
                return SourceResult(
                    ImageSource(inputStream.source().buffer(), options.context),
                    if (mimeType != MimeType.GENERIC) mimeType.value else null, path.dataSource
                )
            }
            mimeType.isMedia && path.isMediaMetadataRetrieverCompatible -> {
                val embeddedPicture = try {
                    MediaMetadataRetriever().use { retriever ->
                        retriever.setDataSource(path)
                        retriever.embeddedPicture
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    null
                }
                if (embeddedPicture != null) {
                    if (isRemoteThumbnail) {
                        RemoteThumbnailCache.put(path, attributes, embeddedPicture)
                    }
                    return SourceResult(
                        ImageSource(
                            embeddedPicture.inputStream().source().buffer(), options.context
                        ), null, path.dataSource
                    )
                }
                if (mimeType.isVideo) {
                    try {
                        return videoFrameFetcherFactory.create(path, options, imageLoader).fetch()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
            mimeType.isPdf && (path.isLinuxPath || path.isDocumentPath) -> {
                try {
                    return pdfPageFetcherFactory.create(path, options, imageLoader).fetch()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
        return null
    }

    // Podjebfiles: download the whole image while holding the permit, because the decoder would
    // otherwise read from the server after we have released it.
    private suspend fun downloadImage(path: Path): ImageSource {
        val file = File.createTempFile("thumbnail", null, options.context.cacheDir)
        try {
            val inputStream = path.newInputStream()
            try {
                val outputStream = FileOutputStream(file)
                try {
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = inputStream.read(buffer)
                        if (size == -1) {
                            break
                        }
                        outputStream.write(buffer, 0, size)
                    }
                } finally {
                    outputStream.close()
                }
            } finally {
                inputStream.close()
            }
        } catch (t: Throwable) {
            file.delete()
            throw t
        }
        return ImageSource(
            file.toOkioPath(), FileSystem.SYSTEM, null, Closeable { file.delete() }
        )
    }

    companion object {
        private const val MAX_REMOTE_THUMBNAIL_COUNT = 3
        private const val NEXTCLOUD_PREVIEW_SIZE = 512
        private const val MIME_TYPE_MP3 = "audio/mpeg"
        private const val MAX_VAULT_IMAGE_SIZE = 32 * 1024 * 1024

        private val remoteThumbnailSemaphore = Semaphore(MAX_REMOTE_THUMBNAIL_COUNT)
        private val remoteVideoThumbnailSemaphore = Semaphore(1)

        private val failedRemoteVideos = Collections.synchronizedSet(mutableSetOf<String>())
    }

    class Factory(private val context: Context) : Fetcher.Factory<Pair<Path, BasicFileAttributes>> {
        private val appIconFetcherFactory = object : AppIconFetcher.Factory<Path>(
            // This is used by FileListAdapter.
            context.getDimensionPixelSize(R.dimen.large_icon_size), context
        ) {
            override fun getApplicationInfo(data: Path): Pair<ApplicationInfo, Closeable?> {
                val (packageInfo, closeable) =
                    context.packageManager.getPackageArchiveInfoCompat(data, 0)
                val applicationInfo = packageInfo?.applicationInfo
                if (applicationInfo == null) {
                    closeable?.close()
                    throw IOException("ApplicationInfo is null")
                }
                return applicationInfo to closeable
            }
        }

        private val videoFrameFetcherFactory = object : VideoFrameFetcher.Factory<Path>() {
            override fun MediaMetadataRetriever.setDataSource(data: Path) {
                appSetDataSource(data)
            }
        }

        private val pdfPageFetcherFactory = object : PdfPageFetcher.Factory<Path>() {
            override fun openParcelFileDescriptor(data: Path): ParcelFileDescriptor =
                when {
                    data.isLinuxPath ->
                        ParcelFileDescriptor.open(data.toFile(), ParcelFileDescriptor.MODE_READ_ONLY)
                    data.isDocumentPath ->
                        DocumentResolver.openParcelFileDescriptor(data as DocumentResolver.Path, "r")
                    else -> throw IllegalArgumentException(data.toString())
                }
        }

        override fun create(
            data: Pair<Path, BasicFileAttributes>,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher =
            PathAttributesFetcher(
                data, options, imageLoader, appIconFetcherFactory, videoFrameFetcherFactory,
                pdfPageFetcherFactory
            )
    }
}

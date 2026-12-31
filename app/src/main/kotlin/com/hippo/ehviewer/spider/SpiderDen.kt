/*
 * Copyright 2016 Hippo Seven
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.hippo.ehviewer.spider

import android.util.Log
import com.hippo.ehviewer.EhApplication.Companion.imageCache
import com.hippo.ehviewer.EhApplication.Companion.nonCacheOkHttpClient
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhRequestBuilder
import com.hippo.ehviewer.client.EhUtils.getSuitableTitle
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.getImageKey
import com.hippo.ehviewer.coil.edit
import com.hippo.ehviewer.coil.read
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.image.UniFileSource
import com.hippo.unifile.UniFile
import com.hippo.unifile.openInputStream
import com.hippo.unifile.openOutputStream
import com.hippo.util.runInterruptibleOkio
import com.hippo.util.runSuspendCatching
import com.hippo.util.sendTo
import com.hippo.yorozuya.FileUtils
import com.hippo.yorozuya.cleanAsDirname
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import okio.BufferedSink
import okio.BufferedSource
import okio.HashingSource
import okio.buffer
import okio.sink

class SpiderDen(private val galleryInfo: GalleryInfo) {
    private val fileHashRegex = Regex("/h/([0-9a-f]{40})")
    private val gid = galleryInfo.gid

    @Volatile
    var downloadDir: UniFile? = null

    @Volatile
    @SpiderQueen.Mode
    var mode = SpiderQueen.MODE_READ
        set(value) {
            field = value
            if (field == SpiderQueen.MODE_DOWNLOAD && downloadDir == null) {
                val title = getSuitableTitle(galleryInfo)
                val dirname = FileUtils.sanitizeFilename("$gid-$title")
                downloadDir = perSafeDownloadDir(gid, dirname)
            }
        }

    private fun containInCache(index: Int): Boolean {
        val key = getImageKey(gid, index)
        return imageCache.openSnapshot(key)?.use { true } == true
    }

    private fun containInDownloadDir(index: Int): Boolean {
        val dir = downloadDir ?: return false
        return findImageFile(dir, index) != null
    }

    private fun copyFromCacheToDownloadDir(index: Int, skip: Boolean): Boolean {
        val dir = downloadDir ?: return false
        // Find image file in cache
        val key = getImageKey(gid, index)
        return runCatching {
            imageCache.read(key) {
                // Get extension
                val extension = fixExtension("." + metadata.toFile().readText())
                // Don't copy from cache if `download original image` enabled, ignore GIF
                if (skip && extension != GIF_IMAGE_EXTENSION) {
                    return false
                }
                // Copy from cache to download dir
                val tmp = dir.createFile(perFilename(index, TMP_EXTENSION)) ?: return false
                try {
                    UniFile.fromFile(data.toFile()) sendTo tmp
                    if (!commitTempFile(dir, tmp, index, extension)) error("Can't rename ${tmp.name}")
                } catch (e: Throwable) {
                    tmp.delete()
                    throw e
                }
            }
        }.getOrElse {
            Log.e(TAG, "Error", it)
            false
        }
    }

    fun copyFromUniFileToDownloadDir(oldDir: UniFile, oldIndex: Int, index: Int): Boolean {
        val dir = downloadDir ?: return false
        return runCatching {
            val oldFile = findImageFile(oldDir, oldIndex) ?: return false
            val extension = FileUtils.extensionOf(oldFile.name)
            val tmp = dir.createFile(perFilename(index, TMP_EXTENSION)) ?: return false
            try {
                oldFile sendTo tmp
                commitTempFile(dir, tmp, index, ".$extension")
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
        }.getOrElse {
            Log.e(TAG, "Error", it)
            false
        }
    }

    fun containsExistingImage(index: Int, @SpiderQueen.Mode mode: Int): Boolean = (mode == SpiderQueen.MODE_READ && containInCache(index)) || containInDownloadDir(index)

    operator fun contains(index: Int): Boolean = when (mode) {
        SpiderQueen.MODE_READ -> {
            containInCache(index) || containInDownloadDir(index)
        }
        SpiderQueen.MODE_DOWNLOAD -> {
            containInDownloadDir(index) || copyFromCacheToDownloadDir(index, Settings.skipCopyImage)
        }
        else -> {
            false
        }
    }

    private fun removeFromCache(index: Int): Boolean {
        val key = getImageKey(gid, index)
        return imageCache.remove(key)
    }

    private fun removeFromDownloadDir(index: Int): Boolean {
        val dir = downloadDir ?: return false
        dir.findFile(perFilename(index, TMP_EXTENSION))?.delete()
        return findImageFile(dir, index)?.delete() == true
    }

    fun remove(index: Int): Boolean = removeFromCache(index) or removeFromDownloadDir(index)

    /**
     * Images are written to a temporary file first, so that write interrupted by a crash or a cancellation can't be taken for a finished image.
     *
     * @param extension with dot
     */
    private fun commitTempFile(dir: UniFile, tmp: UniFile, index: Int, extension: String): Boolean {
        findImageFile(dir, index)?.delete()
        return tmp.renameTo(perFilename(index, fixExtension(extension)))
    }

    /** Streams the image at [url] into [output], which is left open; throws if the image can't be fully received. */
    @Throws(IOException::class)
    suspend fun saveImageFromUrl(
        url: String,
        referer: String?,
        output: OutputStream,
        notifyProgress: (Long, Long, Int) -> Unit,
    ) {
        nonCacheOkHttpClient.newCall(EhRequestBuilder(url, referer).build()).executeAsync().use {
            if (it.code >= 400) throw IOException("HTTP ${it.code}")
            val length = it.body.contentLength()
            val received = runInterruptibleOkio {
                val sink = output.sink().buffer()
                val received = transfer(it.body.source(), sink, length, notifyProgress)
                sink.flush()
                received
            }
            if (length > 0 && received != length) throw IOException("Incomplete image: $received of $length bytes")
        }
    }

    /** Copies the stored image of [index] into [output], returns false if it isn't stored. */
    fun copyImageTo(index: Int, output: OutputStream): Boolean {
        imageCache.read(getImageKey(gid, index)) {
            data.toFile().inputStream().use { it.copyTo(output) }
            return true
        }
        val file = downloadDir?.let { findImageFile(it, index) } ?: return false
        file.openInputStream().use { it.copyTo(output) }
        return true
    }

    /**
     * Moves everything from [source] to [sink] and returns the number of bytes moved.
     * Progress is reported at most once per interval, together with the bytes read since the last report.
     */
    private fun transfer(source: BufferedSource, sink: BufferedSink, length: Long, notifyProgress: (Long, Long, Int) -> Unit): Long {
        var total = 0L
        var unreported = 0
        var lastReport = TimeSource.Monotonic.markNow()
        while (true) {
            val bytesRead = source.read(sink.buffer, READ_BUFFER_SIZE)
            if (bytesRead == -1L) break
            total += bytesRead
            unreported += bytesRead.toInt()
            sink.emitCompleteSegments()
            if (lastReport.elapsedNow() >= PROGRESS_INTERVAL) {
                notifyProgress(length, total, unreported)
                unreported = 0
                lastReport = TimeSource.Monotonic.markNow()
            }
        }
        if (unreported > 0) notifyProgress(length, total, unreported)
        return total
    }

    @Throws(IOException::class)
    suspend fun makeHttpCallAndSaveImage(
        index: Int,
        url: String,
        referer: String?,
        notifyProgress: (Long, Long, Int) -> Unit,
    ): Boolean {
        // TODO: Use HttpEngine[https://developer.android.com/reference/android/net/http/HttpEngine] directly here if available
        // Since we don't want unnecessary copy between jvm heap & native heap
        nonCacheOkHttpClient.newCall(EhRequestBuilder(url, referer).build()).executeAsync().use {
            return it.code < 400 && saveFromHttpResponse(index, it, notifyProgress)
        }
    }

    private suspend fun saveFromHttpResponse(index: Int, response: Response, notifyProgress: (Long, Long, Int) -> Unit): Boolean {
        val url = response.request.url.toString()
        val extension = imageExtensionOf(response)
        val length = response.body.contentLength()

        suspend fun doSave(outFile: UniFile): Long {
            var ret = 0L
            runInterruptibleOkio {
                // The hash is taken from the received bytes, since reading the file back right after writing
                // may not see all of it on slow or proxied storage such as an SD card
                val hashing = HashingSource.sha1(response.body.source())
                val output = outFile.openOutputStream()
                output.sink().buffer().use { sink ->
                    hashing.buffer().use { source ->
                        ret = transfer(source, sink, length, notifyProgress)
                    }
                    // The file has to be on the storage before anything decodes it, which an SD card may do late
                    sink.flush()
                    runCatching { output.fd.sync() }.onFailure { Log.w(TAG, "Unable to sync downloaded image", it) }
                }
                fileHashRegex.find(url)?.let {
                    val expected = it.groupValues[1]
                    val actual = hashing.hash.hex()
                    check(expected == actual) { "File hash mismatch: expected $expected, but got $actual\nURL: $url" }
                }
            }
            return ret
        }

        val dir = downloadDir
        val tmp = dir?.createFile(perFilename(index, TMP_EXTENSION))
        if (dir != null && tmp != null) {
            // A cancellation leaves the temporary file behind, it is dropped by [remove]
            val saved = runSuspendCatching {
                doSave(tmp) == length && commitTempFile(dir, tmp, index, ".$extension")
            }.onFailure {
                Log.e(TAG, "Error", it)
            }.getOrDefault(false)
            if (!saved) tmp.delete()
            return saved
        }

        // Read Mode, allow save to cache
        if (mode == SpiderQueen.MODE_READ) {
            val key = getImageKey(gid, index)
            var received: Long = 0
            runSuspendCatching {
                imageCache.edit(key) {
                    metadata.toFile().writeText(extension)
                    received = doSave(UniFile.fromFile(data.toFile()))
                }
            }.onFailure {
                Log.e(TAG, "Error", it)
            }.onSuccess {
                return received == length
            }
        }

        return false
    }

    fun saveToUniFile(index: Int, file: UniFile): Boolean {
        val key = getImageKey(gid, index)

        // Read from diskCache first
        imageCache.read(key) {
            runCatching {
                UniFile.fromFile(data.toFile()) sendTo file
                return true
            }.onFailure {
                Log.e(TAG, "Error", it)
                return false
            }
        }

        // Read from download dir
        val dir = downloadDir ?: return false
        val source = findImageFile(dir, index) ?: return false
        runCatching {
            source sendTo file
        }.onFailure {
            Log.e(TAG, "Error", it)
            return false
        }.onSuccess {
            return true
        }
        return false
    }

    fun getExtension(index: Int): String? {
        val key = getImageKey(gid, index)
        // Entries written before the extension was normalized may hold anything the server sent
        return imageCache.openSnapshot(key)?.use { fixExtension("." + it.metadata.toFile().readText()).removePrefix(".") }
            ?: downloadDir?.let { findImageFile(it, index) }
                ?.name.let(FileUtils::extensionOf)
    }

    fun getImageSource(index: Int): UniFileSource? {
        if (mode == SpiderQueen.MODE_READ) {
            val key = getImageKey(gid, index)
            imageCache.openSnapshot(key)?.let {
                val source = UniFile.fromFile(it.data.toFile())
                return object : UniFileSource, AutoCloseable by it {
                    override val source = source
                }
            }
        }
        val dir = downloadDir ?: return null
        val source = findImageFile(dir, index) ?: return null
        return object : UniFileSource {
            override val source = source
            override fun close() {}
        }
    }

    companion object {
        private val TAG = SpiderDen::class.java.simpleName
        private val SUPPORT_IMAGE_EXTENSIONS = listOf(".jpg", ".png", ".gif", ".webp")
        private val COMPAT_IMAGE_EXTENSIONS = SUPPORT_IMAGE_EXTENSIONS + ".jpeg"
        private const val GIF_IMAGE_EXTENSION = ".gif"
        private const val TMP_EXTENSION = ".tmp"
        private const val READ_BUFFER_SIZE = 64L * 1024
        private val PROGRESS_INTERVAL = 100.milliseconds

        /** The extension for the image in [response], without dot; anything that isn't a supported image type is saved as jpg. */
        private fun imageExtensionOf(response: Response): String = response.body.contentType()?.subtype?.takeIf { ".$it" in SUPPORT_IMAGE_EXTENSIONS } ?: "jpg"

        /**
         * @param extension with dot
         */
        private fun fixExtension(extension: String): String = extension.takeIf { it in SUPPORT_IMAGE_EXTENSIONS } ?: SUPPORT_IMAGE_EXTENSIONS.first()

        fun findImageFile(dir: UniFile, index: Int): UniFile? = COMPAT_IMAGE_EXTENSIONS.firstNotNullOfOrNull { dir.findFile(perFilename(index, it)) }

        /**
         * @param extension with dot
         */
        fun perFilename(index: Int, extension: String?): String = "%08d%s".format(Locale.US, index + 1, extension)

        fun getGalleryDownloadDir(gid: Long): UniFile? {
            val dir = Settings.downloadLocation ?: return null
            val dirname = DownloadManager.getDownloadDirname(gid) ?: return null
            return dir.subFile(dirname)
        }

        private fun perDownloadDir(gid: Long, dirname: String): UniFile? {
            DownloadManager.putDownloadDirname(gid, dirname)
            return getGalleryDownloadDir(gid)?.takeIf { it.ensureDir() }
        }

        fun perSafeDownloadDir(gid: Long, dirname: String): UniFile? = perDownloadDir(gid, dirname) ?: perDownloadDir(gid, dirname.cleanAsDirname())
    }
}

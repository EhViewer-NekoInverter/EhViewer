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
import com.hippo.ehviewer.gallery.GalleryProvider2.Companion.SUPPORT_IMAGE_EXTENSIONS
import com.hippo.image.UniFileSource
import com.hippo.unifile.UniFile
import com.hippo.unifile.openOutputStream
import com.hippo.unifile.sha1
import com.hippo.util.runInterruptibleOkio
import com.hippo.util.runSuspendCatching
import com.hippo.util.sendTo
import com.hippo.yorozuya.FileUtils
import com.hippo.yorozuya.cleanAsDirname
import java.io.IOException
import java.util.Locale
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import okio.buffer
import okio.sink

class SpiderDen(private val galleryInfo: GalleryInfo) {
    private val fileHashRegex = Regex("/h/([0-9a-f]{40})")
    private val gid = galleryInfo.gid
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
                // Don't copy from cache if `download original image` enabled, ignore gif
                if (skip && extension != GIF_IMAGE_EXTENSION) {
                    return false
                }
                // Copy from cache to download dir
                val file = dir.createFile(perFilename(index, extension)) ?: return false
                UniFile.fromFile(data.toFile()) sendTo file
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
            val file = dir.createFile(perFilename(index, ".$extension")) ?: return false
            oldFile sendTo file
            true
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

    private fun removeFromDownloadDir(index: Int): Boolean = downloadDir?.let { findImageFile(it, index)?.delete() } == true

    fun remove(index: Int): Boolean = removeFromCache(index) or removeFromDownloadDir(index)

    private fun findDownloadFileForIndex(index: Int, extension: String): UniFile? {
        val dir = downloadDir ?: return null
        val ext = fixExtension(".$extension")
        return dir.createFile(perFilename(index, ext))
    }

    @Throws(IOException::class)
    suspend fun saveImageFromUrl(
        url: String,
        referer: String?,
        dir: UniFile,
        filename: String,
    ): UniFile? {
        nonCacheOkHttpClient.newCall(EhRequestBuilder(url, referer).build()).executeAsync().use {
            if (it.code >= 400) return null
            val ext = it.body.contentType()?.subtype ?: "jpg"
            val dst = dir.subFile("$filename.$ext") ?: return null
            return runSuspendCatching {
                var ret = 0L
                runInterruptibleOkio {
                    dst.openOutputStream().sink().buffer().use { sink ->
                        it.body.source().use { source ->
                            while (true) {
                                val bytesRead = source.read(sink.buffer, 8192)
                                if (bytesRead == -1L) break
                                ret += bytesRead
                                sink.emitCompleteSegments()
                            }
                        }
                    }
                }
                if (ret == it.body.contentLength()) dst else null
            }.onFailure { e ->
                Log.e(TAG, "Error", e)
            }.getOrNull()
        }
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
            if (it.code >= 400) return false
            return saveFromHttpResponse(index, it, notifyProgress)
        }
    }

    private suspend fun saveFromHttpResponse(index: Int, response: Response, notifyProgress: (Long, Long, Int) -> Unit): Boolean {
        val url = response.request.url.toString()
        val extension = response.body.contentType()?.subtype ?: "jpg"
        val length = response.body.contentLength()

        suspend fun doSave(outFile: UniFile): Long {
            var ret = 0L
            runInterruptibleOkio {
                outFile.openOutputStream().sink().buffer().use { sink ->
                    response.body.source().use { source ->
                        while (true) {
                            val bytesRead = source.read(sink.buffer, 8192)
                            if (bytesRead == -1L) break
                            ret += bytesRead
                            sink.emitCompleteSegments()
                            notifyProgress(length, ret, bytesRead.toInt())
                        }
                    }
                }
                fileHashRegex.find(url)?.let {
                    val expected = it.groupValues[1]
                    val actual = outFile.sha1()
                    check(expected == actual) { "File hash mismatch: expected $expected, but got $actual\nURL: $url" }
                }
            }
            return ret
        }

        findDownloadFileForIndex(index, extension)?.runSuspendCatching {
            return doSave(this) == length
        }?.onFailure {
            Log.e(TAG, "Error", it)
            return false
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
        return imageCache.openSnapshot(key)?.use { it.metadata.toFile().readText() }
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
        private val COMPAT_IMAGE_EXTENSIONS = SUPPORT_IMAGE_EXTENSIONS + ".jpeg"
        private val GIF_IMAGE_EXTENSION = SUPPORT_IMAGE_EXTENSIONS[2]

        /**
         * @param extension with dot
         */
        private fun fixExtension(extension: String): String = extension.takeIf { SUPPORT_IMAGE_EXTENSIONS.contains(it) }
            ?: SUPPORT_IMAGE_EXTENSIONS[0]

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

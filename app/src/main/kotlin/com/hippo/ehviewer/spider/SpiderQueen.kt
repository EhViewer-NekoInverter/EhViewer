/*
 * Copyright 2016 Hippo Seven
 * Rewrite with Kotlin coroutines, Tarsin Norbin 2023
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
import androidx.annotation.IntDef
import androidx.collection.LongSparseArray
import androidx.collection.set
import com.hippo.ehviewer.EhApplication.Companion.okHttpClient as plainTextOkHttpClient
import com.hippo.ehviewer.GetText
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhRequestBuilder
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils.isMPVAvailable
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.exception.QuotaExceededException
import com.hippo.ehviewer.client.parser.GalleryDetailParser
import com.hippo.ehviewer.client.parser.GalleryPageUrlParser
import com.hippo.image.Image
import com.hippo.unifile.UniFile
import com.hippo.util.ExceptionUtils
import com.hippo.util.launchIO
import com.hippo.util.runSuspendCatching
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import okhttp3.coroutines.executeAsync

class SpiderQueen private constructor(private val galleryInfo: GalleryInfo) : CoroutineScope {
    override val coroutineContext = Dispatchers.IO + Job()

    @Volatile
    private lateinit var pageStates: IntArray
    private lateinit var spiderInfo: SpiderInfo

    private val spiderDen: SpiderDen = SpiderDen(galleryInfo)
    private val pageStateLock = Any()
    private val downloadedPages = AtomicInteger(0)
    private val finishedPages = AtomicInteger(0)
    private val spiderListeners = mutableListOf<OnSpiderListener>()

    private var oldDownloadDir: UniFile? = null
    private var oldHashMap: MutableMap<String, Int>? = null
    private var readReference = 0
    private var downloadReference = 0

    fun addOnSpiderListener(listener: OnSpiderListener) {
        synchronized(spiderListeners) { spiderListeners.add(listener) }
    }

    fun removeOnSpiderListener(listener: OnSpiderListener) {
        synchronized(spiderListeners) { spiderListeners.remove(listener) }
    }

    private fun notifyGetPages(pages: Int) {
        synchronized(spiderListeners) {
            spiderListeners.forEach { it.onGetPages(pages) }
        }
    }

    private fun notifyGet509(index: Int) {
        synchronized(spiderListeners) {
            spiderListeners.forEach { it.onGet509(index) }
        }
    }

    private fun notifyPageDownload(index: Int, contentLength: Long, receivedSize: Long, bytesRead: Int) {
        synchronized(spiderListeners) {
            spiderListeners.forEach {
                it.onPageDownload(
                    index,
                    contentLength,
                    receivedSize,
                    bytesRead,
                )
            }
        }
    }

    private fun notifyPageSuccess(index: Int) {
        synchronized(spiderListeners) {
            spiderListeners.forEach {
                it.onPageSuccess(
                    index,
                    finishedPages.get(),
                    downloadedPages.get(),
                    pageStates.size,
                )
            }
        }
    }

    private fun notifyPageFailure(index: Int, error: String?) {
        synchronized(spiderListeners) {
            spiderListeners.forEach {
                it.onPageFailure(
                    index,
                    error,
                    finishedPages.get(),
                    downloadedPages.get(),
                    pageStates.size,
                )
            }
        }
    }

    private fun notifyAllPageDownloaded() {
        synchronized(spiderListeners) {
            spiderListeners.forEach {
                it.onFinish(
                    finishedPages.get(),
                    downloadedPages.get(),
                    pageStates.size,
                )
            }
        }
        spiderInfo.upgradeFrom = null
    }

    private fun notifyGetImageSuccess(index: Int, image: Image) {
        synchronized(spiderListeners) {
            spiderListeners.forEach {
                it.onGetImageSuccess(index, image)
            }
        }
    }

    private fun notifyGetImageFailure(index: Int, error: String) {
        synchronized(spiderListeners) {
            spiderListeners.forEach {
                it.onGetImageFailure(index, error)
            }
        }
    }

    private var downloadMode = false
    val isReady
        get() = this::spiderInfo.isInitialized && this::pageStates.isInitialized

    @Synchronized
    private fun updateMode() {
        if (!isReady) return
        val mode: Int = if (downloadReference > 0) {
            MODE_DOWNLOAD
        } else {
            MODE_READ
        }
        spiderDen.mode = mode

        // Update download page
        val intoDownloadMode = mode == MODE_DOWNLOAD
        if (intoDownloadMode && !downloadMode) {
            // Clear download state
            synchronized(pageStateLock) {
                val temp: IntArray = pageStates
                var i = 0
                val n = temp.size
                while (i < n) {
                    val oldState = temp[i]
                    if (STATE_DOWNLOADING != oldState) {
                        temp[i] = STATE_NONE
                    }
                    i++
                }
                downloadedPages.lazySet(0)
                finishedPages.lazySet(0)
            }
            workerScope.enterDownloadMode()
        }
        downloadMode = intoDownloadMode
    }

    private fun resetStates() {
        synchronized(pageStateLock) {
            if (this::pageStates.isInitialized) {
                pageStates.fill(STATE_NONE)
            }
            downloadedPages.set(0)
            finishedPages.set(0)
        }
        workerScope.clearRAList()
    }

    private fun setMode(@Mode mode: Int) {
        when (mode) {
            MODE_READ -> readReference++
            MODE_DOWNLOAD -> downloadReference++
        }
        check(downloadReference <= 1) { "downloadReference can't more than 1" }
    }

    private fun clearMode(@Mode mode: Int) {
        when (mode) {
            MODE_READ -> readReference--
            MODE_DOWNLOAD -> downloadReference--
        }
        check(!(readReference < 0 || downloadReference < 0)) { "Mode reference < 0" }
    }

    private val prepareJob = launchIO { doPrepare() }

    private suspend fun doPrepare() {
        spiderDen.downloadDir = SpiderDen.getGalleryDownloadDir(galleryInfo.gid)?.takeIf { it.isDirectory }
        spiderInfo = readSpiderInfoFromLocal() ?: readSpiderInfoFromInternet() ?: return
        pageStates = IntArray(spiderInfo.pages)
        prepareUpgrade()
        notifyGetPages(spiderInfo.pages)
    }

    private suspend fun prepareUpgrade() {
        oldDownloadDir = spiderInfo.upgradeFrom?.let { gid ->
            SpiderDen.getGalleryDownloadDir(gid)?.takeIf { it.isDirectory }
        }
        oldDownloadDir?.findFile(SPIDER_INFO_FILENAME)?.let { oldSpiderInfoFile ->
            val oldSpiderInfo = readFromUniFile(oldSpiderInfoFile)
            if (oldSpiderInfo != null && oldSpiderInfo.gid == spiderInfo.upgradeFrom) {
                if (oldSpiderInfo.pTokenMap.size != oldSpiderInfo.pages) {
                    oldSpiderInfo.token?.let { token ->
                        getPTokenFromMultiPageViewer(
                            oldSpiderInfo.gid,
                            token,
                            oldSpiderInfo,
                        )
                        if (oldSpiderInfo.pTokenMap.size == oldSpiderInfo.pages) {
                            oldSpiderInfo.saveToUniFile(oldSpiderInfoFile)
                        }
                    }
                }
                oldHashMap = oldSpiderInfo.pTokenMap.entries.associateBy({ it.value }, { it.key }).toMutableMap()
            }
        }
    }

    suspend fun awaitReady(): Boolean {
        prepareJob.join()
        return isReady
    }

    suspend fun awaitStartPage(): Int {
        prepareJob.join()
        if (!isReady) return 0
        return spiderInfo.startPage
    }

    private fun stop() {
        val queenScope = this
        launchIO {
            queenScope.cancel()
            runCatching {
                writeSpiderInfoToLocal()
            }.onFailure {
                Log.e(TAG, "Error", it)
            }
        }
    }

    val size
        get() = pageStates.size

    fun forceRequest(index: Int) {
        request(index, true)
    }

    fun request(index: Int) {
        request(index, false)
    }

    private fun getPageState(index: Int): Int {
        synchronized(pageStateLock) {
            return if (index >= 0 && index < pageStates.size) {
                pageStates[index]
            } else {
                STATE_NONE
            }
        }
    }

    fun cancelRequest(index: Int) {
        workerScope.cancelDecode(index)
    }

    fun preloadPages(pages: List<Int>, pair: Pair<Int, Int>) {
        workerScope.updateRAList(pages, pair)
    }

    private fun request(index: Int, force: Boolean) {
        // Get page state
        val state = getPageState(index)

        // Fix state for force
        if (force && state == STATE_FINISHED || state == STATE_FAILED) {
            // Update state to none at once
            updatePageState(index, STATE_NONE)
        }
        workerScope.launch(index, force)
    }

    suspend fun downloadOriginal(index: Int, dir: UniFile, filename: String): UniFile? {
        val pToken = getPToken(index) ?: return null
        val pageUrl = EhUrl.getPageUrl(spiderInfo.gid, index, pToken)
        val originImageUrl = EhEngine.getGalleryPage(pageUrl, spiderInfo.gid, spiderInfo.token)
            .originImageUrl ?: return save(index, dir, filename)
        return runSuspendCatching {
            val targetImageUrl = EhEngine.getOriginalImageUrl(originImageUrl, pageUrl)
            spiderDen.saveImageFromUrl(targetImageUrl, pageUrl, dir, filename)
        }.onFailure {
            Log.e(TAG, "Error", it)
        }.getOrNull()
    }

    fun save(index: Int, file: UniFile): Boolean {
        val state = getPageState(index)
        return if (STATE_FINISHED != state) {
            false
        } else {
            spiderDen.saveToUniFile(index, file)
        }
    }

    fun save(index: Int, dir: UniFile, filename: String): UniFile? {
        val state = getPageState(index)
        if (STATE_FINISHED != state) {
            return null
        }
        val ext = spiderDen.getExtension(index)
        val dst = dir.subFile(if (ext != null) "$filename.$ext" else filename) ?: return null
        return if (!spiderDen.saveToUniFile(index, dst)) null else dst
    }

    fun getExtension(index: Int): String? {
        val state = getPageState(index)
        return if (STATE_FINISHED != state) {
            null
        } else {
            spiderDen.getExtension(index)
        }
    }

    val startPage: Int
        get() = spiderInfo.startPage

    fun putStartPage(page: Int) {
        spiderInfo.startPage = page
    }

    private fun readSpiderInfoFromLocal(): SpiderInfo? = spiderDen.downloadDir?.run {
        findFile(SPIDER_INFO_FILENAME)?.let { file ->
            readFromUniFile(file)?.takeIf {
                it.gid == galleryInfo.gid && it.token == galleryInfo.token
            }
        }
    }
        ?: readFromCache(galleryInfo.gid)?.takeIf { it.gid == galleryInfo.gid && it.token == galleryInfo.token }

    private suspend fun readSpiderInfoFromInternet(): SpiderInfo? {
        val url = EhUrl.getGalleryDetailUrl(
            galleryInfo.gid,
            galleryInfo.token,
            0,
            false,
            GET_FULL_HASH,
        )
        val request = EhRequestBuilder(url, EhUrl.referer).build()
        return runSuspendCatching {
            plainTextOkHttpClient.newCall(request).executeAsync().use { response ->
                val body = response.body.string()
                val pages = GalleryDetailParser.parsePages(body)
                val spiderInfo = SpiderInfo(galleryInfo.gid, galleryInfo.token, pages)
                readPreviews(body, 0, spiderInfo)
                spiderInfo
            }
        }.onFailure {
            Log.e(TAG, "Error", it)
        }.getOrNull()
    }

    private suspend fun getPTokenFromMultiPageViewer(gid: Long, token: String, spiderInfo: SpiderInfo) {
        if (!isMPVAvailable) return
        runSuspendCatching {
            EhEngine.getPTokenFromMultiPageViewer(
                gid,
                token,
                GET_FULL_HASH,
            ).forEachIndexed { index, pToken ->
                spiderInfo.pTokenMap[index] = pToken
            }
        }.onFailure {
            Log.e(TAG, "Error", it)
        }
    }

    private suspend fun getPTokenFromMultiPageViewer(index: Int): String? {
        val token = galleryInfo.token ?: return null
        getPTokenFromMultiPageViewer(galleryInfo.gid, token, spiderInfo)
        return spiderInfo.pTokenMap[index]
    }

    private suspend fun getPTokenFromInternet(index: Int): String? {
        // Check previewIndex
        val previewIndex = if (spiderInfo.previewPerPage >= 0) {
            (index / spiderInfo.previewPerPage).coerceAtMost(spiderInfo.previewPages.takeIf { it > 0 }?.minus(1) ?: Int.MAX_VALUE)
        } else {
            0
        }
        val url = EhUrl.getGalleryDetailUrl(
            galleryInfo.gid,
            galleryInfo.token,
            previewIndex,
            false,
            GET_FULL_HASH,
        )
        val request = EhRequestBuilder(url, EhUrl.referer).build()
        return runSuspendCatching {
            plainTextOkHttpClient.newCall(request).executeAsync().use { response ->
                val body = response.body.string()
                readPreviews(body, previewIndex, spiderInfo)
                spiderInfo.pTokenMap[index]
            }
        }.getOrElse {
            Log.e(TAG, "Error", it)
            null
        }
    }

    suspend fun getPToken(index: Int): String? {
        if (index !in 0 until size) return null
        return spiderInfo.pTokenMap[index]
            ?: getPTokenFromMultiPageViewer(index)
            ?: getPTokenFromInternet(index)
            // Preview size may changed, so try to get pToken twice
            ?: getPTokenFromInternet(index)
    }

    @Synchronized
    private fun writeSpiderInfoToLocal() {
        if (!isReady) return
        spiderDen.downloadDir?.run { createFile(SPIDER_INFO_FILENAME)?.also { spiderInfo.saveToUniFile(it) } }
        spiderInfo.saveToCache()
    }

    private fun isStateDone(state: Int): Boolean = state == STATE_FINISHED || state == STATE_FAILED

    fun updatePageState(index: Int, @State state: Int, error: String? = null) {
        var oldState: Int
        synchronized(pageStateLock) {
            oldState = pageStates[index]
            pageStates[index] = state
            if (!isStateDone(oldState) && isStateDone(state)) {
                downloadedPages.incrementAndGet()
            } else if (isStateDone(oldState) && !isStateDone(state)) {
                downloadedPages.decrementAndGet()
            }
            if (oldState != STATE_FINISHED && state == STATE_FINISHED) {
                finishedPages.incrementAndGet()
            } else if (oldState == STATE_FINISHED && state != STATE_FINISHED) {
                finishedPages.decrementAndGet()
            }
        }

        // Notify listeners
        if (state == STATE_FAILED) {
            notifyPageFailure(index, error)
        } else if (state == STATE_FINISHED) {
            notifyPageSuccess(index)
        }
        if (downloadedPages.get() == size) notifyAllPageDownloaded()
    }

    @IntDef(MODE_READ, MODE_DOWNLOAD)
    @Retention
    annotation class Mode

    @IntDef(STATE_NONE, STATE_DOWNLOADING, STATE_FINISHED, STATE_FAILED)
    @Retention(AnnotationRetention.SOURCE)
    annotation class State
    interface OnSpiderListener {
        fun onGetPages(pages: Int) {}
        fun onGet509(index: Int) {}
        fun onPageDownload(index: Int, contentLength: Long, receivedSize: Long, bytesRead: Int)
        fun onPageSuccess(index: Int, finished: Int, downloaded: Int, total: Int) {}
        fun onPageFailure(index: Int, error: String?, finished: Int, downloaded: Int, total: Int)
        fun onFinish(finished: Int, downloaded: Int, total: Int) {}
        fun onGetImageSuccess(index: Int, image: Image?)
        fun onGetImageFailure(index: Int, error: String?)
    }

    private val workerScope = object {
        private val fetcherJobs = hashMapOf<Int, Job>()
        private val foregroundPages = hashSetOf<Int>()
        private val semaphore = Semaphore(Settings.downloadThreadCount)
        private val pTokenLock = Mutex()
        private var showKey: String? = null
        private val showKeyLock = Mutex()
        private val downloadDelay = Settings.downloadDelay.milliseconds
        private val downloadTimeout = Settings.downloadTimeout.seconds
        private var lastRequestTime = TimeSource.Monotonic.markNow()

        @Volatile
        private var isDownloadMode = false

        fun cancelDecode(index: Int) {
            synchronized(fetcherJobs) { foregroundPages.remove(index) }
            decoder.cancel(index)
        }

        @Synchronized
        fun enterDownloadMode() {
            if (isDownloadMode) return
            updateRAList((0 until size).toList())
            isDownloadMode = true
        }

        fun updateRAList(list: List<Int>, cancelBounds: Pair<Int, Int> = 0 to Int.MAX_VALUE) {
            if (isDownloadMode) return
            synchronized(fetcherJobs) {
                fetcherJobs.forEach { (i, job) ->
                    if ((i < cancelBounds.first || i > cancelBounds.second) && i !in foregroundPages) {
                        job.cancel()
                    }
                }
                list.forEach {
                    if (fetcherJobs[it]?.isActive != true) {
                        doLaunchDownloadJob(it, false)
                    }
                }
            }
        }

        fun clearRAList() {
            synchronized(fetcherJobs) {
                fetcherJobs.forEach { (_, job) ->
                    job.cancel(CancellationException(FORCE_RETRY))
                }
                foregroundPages.clear()
            }
        }

        private fun doLaunchDownloadJob(index: Int, force: Boolean) {
            val state = pageStates[index]
            if (!force && state == STATE_FINISHED) return
            val currentJob = fetcherJobs[index]
            val skipHath = force && currentJob?.isActive == true
            if (force) currentJob?.cancel(CancellationException(FORCE_RETRY))
            if (currentJob?.isActive != true) {
                val job = launch(start = CoroutineStart.LAZY) {
                    currentJob?.join()
                    runCatching {
                        // Local images must not wait for unrelated downloads or the pToken lock.
                        val mode = spiderDen.mode
                        if (!force && spiderDen.containsExistingImage(index, mode)) {
                            val context = currentCoroutineContext()
                            synchronized(this@SpiderQueen) {
                                context.ensureActive()
                                if (spiderDen.mode == mode) {
                                    updatePageState(index, STATE_FINISHED)
                                    return@launch
                                }
                            }
                        }
                        semaphore.withPermit {
                            doInJob(index, force, skipHath)
                        }
                    }.onFailure {
                        if (it is CancellationException) {
                            if (readReference > 0) {
                                Log.d(WORKER_DEBUG_TAG, "Download image $index cancelled")
                            }
                            throw it
                        }
                        currentCoroutineContext().ensureActive()
                        updatePageState(index, STATE_FAILED, ExceptionUtils.getReadableString(it))
                    }
                }
                fetcherJobs[index] = job
                job.start()
            }
        }

        fun launch(index: Int, force: Boolean = false) {
            check(index in 0 until size)
            if (!isDownloadMode) {
                synchronized(fetcherJobs) {
                    foregroundPages.add(index)
                    doLaunchDownloadJob(index, force)
                }
            }
            if (force) decoder.cancel(index)
            decoder.launch(index)
        }

        private suspend fun doInJob(index: Int, force: Boolean, skipHath: Boolean) {
            val previousPToken: String?
            val pToken: String
            pTokenLock.withLock {
                if (!force && index in spiderDen) {
                    return updatePageState(index, STATE_FINISHED)
                }
                pToken = getPToken(index) ?: return updatePageState(index, STATE_FAILED, PTOKEN_FAILED_MESSAGE)
                previousPToken = getPToken(index - 1)

                oldDownloadDir?.let { oldDir ->
                    (oldHashMap?.get(pToken) ?: oldHashMap?.get(pToken.take(10)))?.let { oldIndex ->
                        if (spiderDen.copyFromUniFileToDownloadDir(oldDir, oldIndex, index)) {
                            return updatePageState(index, STATE_FINISHED)
                        }
                    }
                }

                // The lock for delay should be acquired before anything else to maintain FIFO order
                delay(downloadDelay - lastRequestTime.elapsedNow())
                lastRequestTime = TimeSource.Monotonic.markNow()
            }
            updatePageState(index, STATE_DOWNLOADING)

            var skipHathKey: String? = null
            var originImageUrl: String? = null
            var error: String? = null
            var forceHtml = false
            runSuspendCatching {
                repeat(2) { retries ->
                    var imageUrl: String? = null
                    var localShowKey: String?

                    showKeyLock.withLock {
                        localShowKey = showKey
                        if (localShowKey == null || forceHtml) {
                            var pageUrl = EhUrl.getPageUrl(spiderInfo.gid, index, pToken)
                            // Skipping H@H costs 50 points, only use it as last resort
                            if (skipHathKey != null) {
                                pageUrl += if ("?" in pageUrl) {
                                    "&nl=$skipHathKey"
                                } else {
                                    "?nl=$skipHathKey"
                                }
                            }
                            EhEngine.getGalleryPage(pageUrl, spiderInfo.gid, spiderInfo.token)
                                .let { result ->
                                    check509(result.imageUrl)
                                    imageUrl = result.imageUrl
                                    skipHathKey = result.skipHathKey
                                    originImageUrl = result.originImageUrl
                                    localShowKey = result.showKey
                                    showKey = result.showKey
                                }
                        }
                    }

                    if (imageUrl == null) {
                        runSuspendCatching {
                            EhEngine.getGalleryPageApi(
                                spiderInfo.gid,
                                index,
                                pToken,
                                localShowKey,
                                previousPToken,
                            )
                        }.getOrElse {
                            forceHtml = true
                            return@repeat
                        }.let {
                            check509(it.imageUrl)
                            imageUrl = it.imageUrl
                            skipHathKey = it.skipHathKey
                            originImageUrl = it.originImageUrl
                        }
                    }

                    if (retries == 0 && skipHath) {
                        forceHtml = true
                        return@repeat
                    }

                    val targetImageUrl: String?
                    val referer: String?

                    val originalImageUrl = originImageUrl
                    if (Settings.getDownloadOriginImage(spiderDen.downloadDir != null) &&
                        originalImageUrl != null
                    ) {
                        val requestUrl = if (retries == 1 && skipHathKey != null) {
                            if ("?" in originalImageUrl) {
                                "$originalImageUrl&nl=$skipHathKey"
                            } else {
                                "$originalImageUrl?nl=$skipHathKey"
                            }
                        } else {
                            originalImageUrl
                        }
                        val pageUrl = EhUrl.getPageUrl(spiderInfo.gid, index, pToken)
                        targetImageUrl = EhEngine.getOriginalImageUrl(requestUrl, pageUrl)
                        referer = EhUrl.referer
                    } else {
                        // Original image url won't change, so only set forceHtml in this case
                        forceHtml = true
                        targetImageUrl = imageUrl
                        referer = null
                    }
                    checkNotNull(targetImageUrl)

                    repeat(3) { times ->
                        runCatching {
                            Log.d(WORKER_DEBUG_TAG, "Start download image $index attempt #$times")
                            val success = withTimeout(downloadTimeout) {
                                spiderDen.makeHttpCallAndSaveImage(
                                    index,
                                    targetImageUrl,
                                    referer,
                                ) { contentLength: Long, receivedSize: Long, bytesRead: Int ->
                                    notifyPageDownload(index, contentLength, receivedSize, bytesRead)
                                }
                            }

                            check(success)
                            Log.d(WORKER_DEBUG_TAG, "Download image $index succeed")
                            updatePageState(index, STATE_FINISHED)
                            return
                        }.onFailure {
                            spiderDen.remove(index)
                            Log.d(WORKER_DEBUG_TAG, "Download image $index attempt #$times failed")
                            error = when (it) {
                                is TimeoutCancellationException -> ERROR_TIMEOUT
                                is CancellationException -> throw it
                                else -> ExceptionUtils.getReadableString(it)
                            }
                        }
                    }
                }
            }.onFailure {
                when (it) {
                    is QuotaExceededException -> notifyGet509(index)
                }
                error = ExceptionUtils.getReadableString(it)
            }
            updatePageState(index, STATE_FAILED, error)
        }

        private val decoder = object {
            private val semaphore = Semaphore(4)
            private val decodeJobs = hashMapOf<Int, Job>()

            fun cancel(index: Int) {
                synchronized(decodeJobs) {
                    decodeJobs.remove(index)?.cancel()
                }
            }

            fun launch(index: Int) {
                synchronized(decodeJobs) {
                    val currentJob = decodeJobs[index]
                    if (currentJob?.isActive != true) {
                        decodeJobs[index] = launch {
                            doInJob(index)
                        }
                    }
                }
            }

            private suspend fun doInJob(index: Int) {
                while (true) {
                    val fetcher = synchronized(fetcherJobs) { fetcherJobs[index] } ?: break
                    fetcher.join()
                    if (synchronized(fetcherJobs) { fetcherJobs[index] === fetcher }) break
                }
                val src = spiderDen.getImageSource(index) ?: return
                val image = semaphore.withPermit { Image.decode(src) }
                runCatching {
                    currentCoroutineContext().ensureActive()
                }.onFailure {
                    image?.recycle()
                    throw it
                }
                if (image == null) {
                    notifyGetImageFailure(index, DECODE_ERROR)
                } else {
                    notifyGetImageSuccess(index, image)
                }
            }
        }
    }

    companion object {
        private val TAG = SpiderQueen::class.java.simpleName
        const val MODE_READ = 0
        const val MODE_DOWNLOAD = 1
        const val STATE_NONE = 0
        const val STATE_DOWNLOADING = 1
        const val STATE_FINISHED = 2
        const val STATE_FAILED = 3
        const val SPIDER_INFO_FILENAME = ".ehviewer"
        const val GET_FULL_HASH = true
        private val queenMap = LongSparseArray<SpiderQueen>()
        private val PTOKEN_FAILED_MESSAGE = GetText.getString(R.string.error_get_ptoken_error)
        private val ERROR_TIMEOUT = GetText.getString(R.string.error_timeout)
        private val DECODE_ERROR = GetText.getString(R.string.error_decoding_failed)
        private val URL_509_PATTERN = Regex("\\.org/.+/509s?\\.gif")
        private const val FORCE_RETRY = "Force retry"
        private const val WORKER_DEBUG_TAG = "SpiderQueenWorker"

        fun reset(gid: Long) {
            queenMap[gid]?.resetStates()
        }

        private fun check509(url: String) {
            if (URL_509_PATTERN in url) throw QuotaExceededException()
        }

        fun obtainSpiderQueen(galleryInfo: GalleryInfo, @Mode mode: Int): SpiderQueen {
            val gid = galleryInfo.gid
            return (queenMap[gid] ?: SpiderQueen(galleryInfo).also { queenMap[gid] = it }).apply {
                setMode(mode)
                launchIO { if (awaitReady()) updateMode() }
            }
        }

        fun releaseSpiderQueen(queen: SpiderQueen, @Mode mode: Int) {
            queen.run {
                clearMode(mode)
                if (readReference == 0 && downloadReference == 0) {
                    stop()
                    queenMap.remove(galleryInfo.gid)
                } else {
                    launchIO { if (awaitReady()) updateMode() }
                }
            }
        }

        fun readPreviews(body: String, index: Int, spiderInfo: SpiderInfo) {
            spiderInfo.previewPages = GalleryDetailParser.parsePreviewPages(body)
            val previewSet = GalleryDetailParser.parsePreviewSet(body)
            if (previewSet.size > 0) {
                if (index == 0) {
                    spiderInfo.previewPerPage = previewSet.size
                } else {
                    spiderInfo.previewPerPage = previewSet.positionAt(0) / index
                }
            }
            for (i in 0 until previewSet.size) {
                if (GET_FULL_HASH) {
                    spiderInfo.pTokenMap[previewSet.positionAt(i)] = previewSet.sha1At(i)
                } else {
                    GalleryPageUrlParser.parse(previewSet.pageUrlAt(i))?.let {
                        spiderInfo.pTokenMap[it.page] = it.pToken
                    }
                }
            }
        }
    }
}

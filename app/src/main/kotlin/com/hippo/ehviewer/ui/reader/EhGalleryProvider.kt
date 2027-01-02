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
package com.hippo.ehviewer.ui.reader

import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.GetText
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.spider.SpiderQueen
import com.hippo.ehviewer.spider.SpiderQueen.Companion.obtainSpiderQueen
import com.hippo.ehviewer.spider.SpiderQueen.Companion.releaseSpiderQueen
import com.hippo.ehviewer.spider.SpiderQueen.OnSpiderListener
import com.hippo.image.Image
import com.hippo.unifile.UniFile
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class EhGalleryProvider(private val galleryInfo: GalleryInfo) :
    GalleryProvider2(),
    OnSpiderListener {
    private lateinit var spiderQueen: SpiderQueen

    override val size: Int get() = spiderQueen.size

    override val isReady: Boolean get() = spiderQueen.isReady

    override suspend fun awaitStartPage(): Int = EhDB.getReadProgress(galleryInfo.gid)

    override suspend fun putStartPage(page: Int) = EhDB.putReadProgress(galleryInfo.gid, page)

    override fun start() {
        spiderQueen = obtainSpiderQueen(galleryInfo, SpiderQueen.MODE_READ)
        spiderQueen.addOnSpiderListener(this)
    }

    override fun stop() {
        super.stop()
        val queen = spiderQueen
        queen.removeOnSpiderListener(this)
        // Activity recreation may happen soon, so keep the shared queen briefly.
        releaseScope.launch {
            delay(3000.milliseconds)
            releaseSpiderQueen(queen, SpiderQueen.MODE_READ)
        }
    }

    override suspend fun awaitReady(): Boolean = spiderQueen.awaitReady()

    override fun getImageFilename(index: Int): String = "%d-%s-%08d".format(Locale.US, galleryInfo.gid, galleryInfo.token, index + 1)

    override fun getImageFilenameWithExtension(index: Int): String {
        val name = getImageFilename(index)
        return spiderQueen.getExtension(index)?.let { "$name.$it" } ?: name
    }

    override suspend fun getOriginalExtension(index: Int): String? = spiderQueen.getOriginalExtension(index)

    override fun save(index: Int, file: UniFile): Boolean = spiderQueen.save(index, file)

    override fun save(index: Int, dir: UniFile, filename: String): UniFile? = spiderQueen.save(index, dir, filename)

    override fun onRequest(index: Int) {
        notifyPageWait(index)
        spiderQueen.request(index)
    }

    override fun onForceRequest(index: Int) {
        notifyPageWait(index)
        spiderQueen.forceRequest(index)
    }

    override fun onCancelRequest(index: Int) = spiderQueen.cancelRequest(index)

    override fun preloadPages(pages: List<Int>, pair: Pair<Int, Int>) = spiderQueen.preloadPages(pages, pair)

    override fun onPageDownload(index: Int, contentLength: Long, receivedSize: Long, bytesRead: Int) {
        if (contentLength > 0) notifyPagePercent(index, receivedSize.toFloat() / contentLength)
    }

    override fun onPageFailure(index: Int, error: String?, finished: Int, downloaded: Int, total: Int) = notifyPageFailed(index, error)

    override fun onGetImageSuccess(index: Int, image: Image?) {
        if (image != null) {
            notifyPageSucceed(index, image)
        } else {
            notifyPageFailed(index, GetText.getString(R.string.error_decoding_failed))
        }
    }

    override fun onGetImageFailure(index: Int, error: String?) = notifyPageFailed(index, error)

    companion object {
        private val releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}

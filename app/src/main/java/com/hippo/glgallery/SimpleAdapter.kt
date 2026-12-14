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

package com.hippo.glgallery

import com.hippo.glview.image.ImageTexture
import com.hippo.glview.image.ImageWrapper
import com.hippo.glview.view.GLRootView

open class SimpleAdapter(glRootView: GLRootView, private val provider: GalleryProvider) :
    GalleryView.Adapter(), GalleryProvider.Listener {
    private val uploader = ImageTexture.Uploader(glRootView)

    open fun clearUploader() {
        uploader.clear()
    }

    override fun onBind(view: GalleryPageView, index: Int) {
        provider.request(index)
        view.showInfo()
        view.setImage(null)
        view.setPage(index + 1)
        view.setProgress(GalleryPageView.PROGRESS_INDETERMINATE)
        view.setError(null, null)
    }

    override fun onUnbind(view: GalleryPageView, index: Int) {
        provider.cancelRequest(index)
        view.setImage(null)
        view.setError(null, null)
    }

    override fun size(): Int = provider.size

    override fun onDataChanged() {
        galleryView?.onDataChanged()
    }

    override fun onPageWait(index: Int) {
        val page = findPageByIndex(index) ?: return
        page.showInfo()
        page.setImage(null)
        page.setPage(index + 1)
        page.setProgress(GalleryPageView.PROGRESS_INDETERMINATE)
        page.setError(null, null)
    }

    override fun onPagePercent(index: Int, percent: Float) {
        val page = findPageByIndex(index) ?: return
        page.showInfo()
        page.setImage(null)
        page.setPage(index + 1)
        page.setProgress(percent)
        page.setError(null, null)
    }

    override fun onPageSucceed(index: Int, image: ImageWrapper?) {
        val page = findPageByIndex(index) ?: return
        if (image?.obtain() == true) {
            val imageTexture = ImageTexture(image)
            uploader.addTexture(imageTexture)
            page.showImage()
            page.setImage(imageTexture)
            page.setPage(index + 1)
            page.setProgress(GalleryPageView.PROGRESS_GONE)
            page.setError(null, null)
        } else {
            provider.request(index)
        }
    }

    override fun onPageFailed(index: Int, error: String?) {
        val page = findPageByIndex(index) ?: return
        page.showInfo()
        page.setImage(null)
        page.setPage(index + 1)
        page.setProgress(GalleryPageView.PROGRESS_GONE)
        page.setError(error, galleryView)
    }

    override fun onDataChanged(index: Int) {
        if (findPageByIndex(index) != null) provider.request(index)
    }

    private fun findPageByIndex(index: Int): GalleryPageView? = galleryView?.findPageByIndex(index)
}

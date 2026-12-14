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
package com.hippo.ehviewer.client.data

import com.hippo.ehviewer.client.getLargePreviewKey
import com.hippo.ehviewer.client.thumbUrl
import com.hippo.widget.LoadImageView

class LargePreviewSet : PreviewSet() {
    private val items = mutableListOf<PreviewItem>()

    fun addItem(index: Int, imageUrl: String, pageUrl: String, sha1: String) {
        items.add(PreviewItem(index, imageUrl, pageUrl, sha1))
    }

    override val size: Int
        get() = items.size

    override fun positionAt(index: Int): Int = items[index].position

    override fun pageUrlAt(index: Int): String = items[index].pageUrl

    override fun sha1At(index: Int): String = items[index].sha1

    override fun galleryPreview(gid: Long, index: Int): GalleryPreview = items[index].let {
        GalleryPreview(
            imageKey = getLargePreviewKey(gid, it.position),
            imageUrl = it.imageUrl,
            pageUrl = it.pageUrl,
            position = it.position,
        )
    }

    override fun load(view: LoadImageView, gid: Long, index: Int) {
        val item = items[index]
        view.resetClip()
        view.load(
            getLargePreviewKey(gid, item.position),
            item.imageUrl.thumbUrl,
        )
    }

    private data class PreviewItem(
        val position: Int,
        val imageUrl: String,
        val pageUrl: String,
        val sha1: String,
    )
}

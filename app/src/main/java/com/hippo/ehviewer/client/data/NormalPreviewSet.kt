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

import com.hippo.ehviewer.client.getNormalPreviewKey
import com.hippo.util.isAtLeastQ
import com.hippo.widget.LoadImageView

class NormalPreviewSet : PreviewSet() {
    private val items = mutableListOf<PreviewItem>()

    fun addItem(
        position: Int,
        imageUrl: String,
        xOffset: Int,
        yOffset: Int,
        width: Int,
        height: Int,
        pageUrl: String,
        sha1: String,
    ) {
        items.add(
            PreviewItem(
                position,
                getNormalPreviewKey(imageUrl),
                imageUrl,
                xOffset,
                yOffset,
                width,
                height,
                pageUrl,
                sha1,
            ),
        )
    }

    override val size: Int
        get() = items.size

    override fun positionAt(index: Int): Int = items[index].position

    override fun pageUrlAt(index: Int): String = items[index].pageUrl

    override fun sha1At(index: Int): String = items[index].sha1

    override fun galleryPreview(gid: Long, index: Int): GalleryPreview = items[index].let {
        GalleryPreview(
            imageKey = it.imageKey,
            imageUrl = it.imageUrl,
            pageUrl = it.pageUrl,
            position = it.position,
            offsetX = it.offsetX,
            offsetY = it.offsetY,
            clipWidth = it.clipWidth,
            clipHeight = it.clipHeight,
        )
    }

    override fun load(view: LoadImageView, gid: Long, index: Int) {
        val item = items[index]
        view.setClip(item.offsetX, item.offsetY, item.clipWidth, item.clipHeight)
        view.load(item.imageKey, item.imageUrl, isAtLeastQ)
    }

    private data class PreviewItem(
        val position: Int,
        val imageKey: String,
        val imageUrl: String,
        val offsetX: Int,
        val offsetY: Int,
        val clipWidth: Int,
        val clipHeight: Int,
        val pageUrl: String,
        val sha1: String,
    )
}

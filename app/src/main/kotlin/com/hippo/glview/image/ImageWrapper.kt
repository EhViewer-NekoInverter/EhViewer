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

package com.hippo.glview.image

import com.hippo.image.Image

/** Shares an [Image] between holders and recycles it once every reference is released. */
class ImageWrapper(private val image: Image) {
    private var references = 0

    val animated get() = image.animated
    val width get() = image.width
    val height get() = image.height
    val isOpaque get() = image.isOpaque
    val isRecycled get() = image.isRecycled
    val isAnimationRunning get() = image.isAnimationRunning

    @Synchronized
    fun obtain(): Boolean {
        if (image.isRecycled) return false
        references++
        return true
    }

    @Synchronized
    fun release() {
        references--
        if (references <= 0 && !image.isRecycled) image.recycle()
    }

    fun prepareFrame(): Long = image.prepareFrame()

    fun texImage(init: Boolean, offsetX: Int, offsetY: Int, width: Int, height: Int) {
        image.texImage(init, offsetX, offsetY, width, height)
    }

    fun start() = image.start()
}

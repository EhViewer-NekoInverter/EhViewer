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

import android.graphics.Rect
import android.util.Log
import com.hippo.image.Image
import kotlin.math.max
import kotlin.math.min

/** Shares an image and recycles it when its references are released. */
open class ImageWrapper(private val image: Image) {
    private val cut = Rect(0, 0, image.width, image.height)
    private var references = 0

    open fun setCutRect(left: Int, top: Int, right: Int, bottom: Int) {
        cut.left = max(0, left)
        cut.top = max(0, top)
        cut.right = min(image.width, right)
        cut.bottom = min(image.height, bottom)
        if (cut.isEmpty) {
            Log.e("ImageWrapper", "Cut rect is empty")
            cut.set(0, 0, image.width, image.height)
        }
    }

    open fun setCutPercent(left: Float, top: Float, right: Float, bottom: Float) {
        setCutRect(
            (width * left).toInt(),
            (height * top).toInt(),
            (width * right).toInt(),
            (height * bottom).toInt(),
        )
    }

    @Synchronized
    open fun obtain(): Boolean {
        if (image.isRecycled) return false
        references++
        return true
    }

    @Synchronized
    open fun release() {
        references--
        if (references <= 0 && !image.isRecycled) image.recycle()
    }

    open fun isImageRecycled(): Boolean = image.isRecycled

    open val animated: Boolean?
        get() = image.animated

    open val width: Int
        get() = cut.width()

    open val height: Int
        get() = cut.height()

    open fun prepareFrame(): Long = image.prepareFrame()

    open fun isAnimationRunning(): Boolean = image.isAnimationRunning

    open fun texImage(init: Boolean, offsetX: Int, offsetY: Int, width: Int, height: Int) {
        image.texImage(init, offsetX + cut.left, offsetY + cut.top, width, height)
    }

    open fun start() {
        image.start()
    }

    open fun isOpaque(): Boolean = image.isOpaque

    open fun isRecycled(): Boolean = image.isRecycled
}

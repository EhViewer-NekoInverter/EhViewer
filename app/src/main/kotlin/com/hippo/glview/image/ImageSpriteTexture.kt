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

import android.graphics.RectF
import com.hippo.glview.glrenderer.GLCanvas

/** A texture made of sprites, where [rects] holds `x, y, width, height` for every sprite. */
open class ImageSpriteTexture(image: ImageWrapper, private val rects: IntArray) : ImageTexture(image) {
    private val source = RectF()
    private val target = RectF()

    init {
        require(rects.size % 4 == 0) { "rects.size must be a multiple of 4" }
    }

    fun drawSprite(
        canvas: GLCanvas,
        index: Int,
        x: Int,
        y: Int,
        width: Int = rects[index * 4 + 2],
        height: Int = rects[index * 4 + 3],
    ) {
        val offset = index * 4
        val sourceX = rects[offset].toFloat()
        val sourceY = rects[offset + 1].toFloat()
        source.set(sourceX, sourceY, sourceX + rects[offset + 2], sourceY + rects[offset + 3])
        target.set(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
        draw(canvas, source, target)
    }
}

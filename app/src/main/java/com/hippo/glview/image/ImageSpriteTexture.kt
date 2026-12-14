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

open class ImageSpriteTexture(image: ImageWrapper, private val count: Int, private val rects: IntArray) : ImageTexture(image) {
    private val source = RectF()
    private val target = RectF()

    init {
        check(rects.size == count * 4) { "rects.length must be count * 4" }
    }

    open val spriteCount: Int
        get() = count

    private fun setRectangles(index: Int, x: Int, y: Int, width: Int, height: Int) {
        val offset = index * 4
        val sourceX = rects[offset]
        val sourceY = rects[offset + 1]
        source.set(
            sourceX.toFloat(),
            sourceY.toFloat(),
            (sourceX + rects[offset + 2]).toFloat(),
            (sourceY + rects[offset + 3]).toFloat(),
        )
        target.set(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
    }

    open fun drawSprite(canvas: GLCanvas, index: Int, x: Int, y: Int) {
        val offset = index * 4
        setRectangles(index, x, y, rects[offset + 2], rects[offset + 3])
        draw(canvas, source, target)
    }

    open fun drawSprite(canvas: GLCanvas, index: Int, x: Int, y: Int, width: Int, height: Int) {
        setRectangles(index, x, y, width, height)
        draw(canvas, source, target)
    }

    open fun drawSpriteMixed(canvas: GLCanvas, index: Int, color: Int, ratio: Float, x: Int, y: Int) {
        val offset = index * 4
        setRectangles(index, x, y, rects[offset + 2], rects[offset + 3])
        drawMixed(canvas, color, ratio, source, target)
    }

    open fun drawSpriteMixed(canvas: GLCanvas, index: Int, color: Int, ratio: Float, x: Int, y: Int, width: Int, height: Int) {
        setRectangles(index, x, y, width, height)
        drawMixed(canvas, color, ratio, source, target)
    }
}

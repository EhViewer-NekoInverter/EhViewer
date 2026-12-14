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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.image.Image
import java.util.Arrays
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

open class ImageMovableTextTexture(
    image: ImageWrapper,
    count: Int,
    rects: IntArray,
    private val characters: CharArray,
    private val widths: FloatArray,
    open val textHeight: Float,
    maxWidth: Float,
) : ImageSpriteTexture(image, count, rects) {
    private val fallbackWidth = maxWidth

    open val maxWidth: Float
        get() = fallbackWidth

    open fun getTextIndexes(text: String): IntArray = IntArray(text.length) { Arrays.binarySearch(characters, text[it]) }

    open fun getTextWidth(text: String): Float {
        var width = 0f
        for (char in text) {
            val index = Arrays.binarySearch(characters, char)
            width += if (index >= 0) widths[index] else fallbackWidth
        }
        return width
    }

    open fun getTextWidth(indexes: IntArray): Float {
        var width = 0f
        for (index in indexes) {
            width += if (index >= 0) widths[index] else fallbackWidth
        }
        return width
    }

    open fun drawText(canvas: GLCanvas, text: String, x: Int, y: Int) {
        var currentX = x
        for (char in text) {
            val index = Arrays.binarySearch(characters, char)
            if (index >= 0) {
                drawSprite(canvas, index, currentX, y)
                currentX += widths[index].toInt()
            } else {
                currentX += fallbackWidth.toInt()
            }
        }
    }

    open fun drawText(canvas: GLCanvas, indexes: IntArray, x: Int, y: Int) {
        var currentX = x
        for (index in indexes) {
            if (index >= 0) {
                drawSprite(canvas, index, currentX, y)
                currentX += widths[index].toInt()
            } else {
                currentX += fallbackWidth.toInt()
            }
        }
    }

    companion object {
        @JvmStatic
        fun create(typeface: Typeface?, size: Int, color: Int, characters: CharArray): ImageMovableTextTexture? {
            val paint = Paint().apply {
                isAntiAlias = true
                textSize = size.toFloat()
                this.color = color
                this.typeface = typeface
            }
            val metrics = paint.fontMetricsInt
            val height = metrics.bottom - metrics.top
            val length = characters.size
            val widths = FloatArray(length)
            paint.getTextWidths(characters, 0, length, widths)

            var maxWidth = 0f
            for (width in widths) maxWidth = max(maxWidth, width)
            var hCount = ceil(sqrt((height / maxWidth * length).toDouble())).toInt()
            var vCount = ceil(sqrt((maxWidth / height * length).toDouble())).toInt()
            if (hCount * (vCount - 1) > length) vCount--
            if ((hCount - 1) * vCount > length) hCount--

            val bitmap = Bitmap.createBitmap(
                ceil((hCount * maxWidth).toDouble()).toInt(),
                vCount * height,
                Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(bitmap)
            canvas.translate(0f, (height - metrics.bottom).toFloat())
            val rects = IntArray(length * 4)
            var x = 0
            var y = 0
            for (i in characters.indices) {
                val offset = i * 4
                rects[offset] = x
                rects[offset + 1] = y
                rects[offset + 2] = widths[i].toInt()
                rects[offset + 3] = height
                canvas.drawText(characters, i, 1, x.toFloat(), y.toFloat(), paint)
                if (i % hCount == hCount - 1) {
                    x = 0
                    y += height
                } else {
                    x += maxWidth.toInt()
                }
            }

            val image = ImageWrapper(Image.create(bitmap))
            return if (image.obtain()) {
                ImageMovableTextTexture(image, length, rects, characters, widths, height.toFloat(), maxWidth)
            } else {
                null
            }
        }
    }
}

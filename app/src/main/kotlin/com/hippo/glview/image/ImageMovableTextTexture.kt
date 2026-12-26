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

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.image.Image
import kotlin.math.ceil
import kotlin.math.sqrt

/** Pre-rendered glyphs of [characters] (sorted) that can be drawn as text. */
class ImageMovableTextTexture private constructor(
    image: ImageWrapper,
    rects: IntArray,
    private val characters: CharArray,
    private val widths: FloatArray,
    val textHeight: Float,
    private val fallbackWidth: Float,
) : ImageSpriteTexture(image, rects) {
    private fun advance(index: Int) = if (index >= 0) widths[index] else fallbackWidth

    fun getTextIndexes(text: String): IntArray = IntArray(text.length) { characters.binarySearch(text[it]) }

    fun getTextWidth(indexes: IntArray): Float = indexes.fold(0f) { width, index -> width + advance(index) }

    fun drawText(canvas: GLCanvas, indexes: IntArray, x: Int, y: Int) {
        var currentX = x
        for (index in indexes) {
            if (index >= 0) drawSprite(canvas, index, currentX, y)
            currentX += advance(index).toInt()
        }
    }

    companion object {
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

            val maxWidth = widths.maxOrNull() ?: 0f
            var hCount = ceil(sqrt(height / maxWidth.toDouble() * length)).toInt()
            var vCount = ceil(sqrt(maxWidth / height.toDouble() * length)).toInt()
            if (hCount * (vCount - 1) > length) vCount--
            if ((hCount - 1) * vCount > length) hCount--

            val bitmap = createBitmap(ceil(hCount * maxWidth).toInt(), vCount * height)
            val canvas = Canvas(bitmap)
            canvas.translate(0f, (height - metrics.bottom).toFloat())
            val rects = IntArray(length * 4)
            var x = 0
            var y = 0
            for (i in characters.indices) {
                rects[i * 4] = x
                rects[i * 4 + 1] = y
                rects[i * 4 + 2] = widths[i].toInt()
                rects[i * 4 + 3] = height
                canvas.drawText(characters, i, 1, x.toFloat(), y.toFloat(), paint)
                if (i % hCount == hCount - 1) {
                    x = 0
                    y += height
                } else {
                    x += maxWidth.toInt()
                }
            }

            val image = ImageWrapper(Image.create(bitmap))
            if (!image.obtain()) return null
            return ImageMovableTextTexture(image, rects, characters, widths, height.toFloat(), maxWidth)
        }
    }
}

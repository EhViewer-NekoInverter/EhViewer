/*
 * Copyright (C) 2010 The Android Open Source Project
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

package com.hippo.glview.glrenderer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint.FontMetricsInt
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.ceil

class StringTexture private constructor(
    private val text: String,
    private val paint: TextPaint,
    private val metrics: FontMetricsInt,
    width: Int,
    height: Int,
) : CanvasTexture(width, height) {
    override fun onDraw(canvas: Canvas, backing: Bitmap) {
        canvas.translate(0f, (-metrics.ascent).toFloat())
        canvas.drawText(text, 0f, 0f, paint)
    }

    companion object {
        @JvmStatic
        fun getDefaultPaint(textSize: Float, color: Int): TextPaint = TextPaint().apply {
            this.textSize = textSize
            isAntiAlias = true
            this.color = color
            setShadowLayer(2f, 0f, 0f, Color.BLACK)
        }

        @JvmStatic
        fun newInstance(text: String, textSize: Float, color: Int): StringTexture = newInstance(text, getDefaultPaint(textSize, color))

        @JvmStatic
        fun newInstance(text: String, textSize: Float, color: Int, lengthLimit: Float, isBold: Boolean): StringTexture {
            val paint = getDefaultPaint(textSize, color)
            if (isBold) paint.typeface = Typeface.defaultFromStyle(Typeface.BOLD)
            val result = if (lengthLimit > 0) {
                TextUtils.ellipsize(text, paint, lengthLimit, TextUtils.TruncateAt.END).toString()
            } else {
                text
            }
            return newInstance(result, paint)
        }

        private fun newInstance(text: String, paint: TextPaint): StringTexture {
            val metrics = paint.fontMetricsInt
            val width = ceil(paint.measureText(text).toDouble()).toInt().coerceAtLeast(1)
            val height = (metrics.bottom - metrics.top).coerceAtLeast(1)
            return StringTexture(text, paint, metrics, width, height)
        }
    }
}

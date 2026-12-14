/*
 * Copyright 2015 Hippo Seven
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
package com.hippo.easyrecyclerview

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

class HandlerDrawable : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var color = Color.BLACK

    init {
        paint.color = color
        paint.style = Paint.Style.FILL
    }

    override fun draw(canvas: Canvas) {
        val width = bounds.width()
        val height = bounds.height()
        if (width > height) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        } else {
            rect[0f, 0f, width.toFloat()] = width.toFloat()
            canvas.drawArc(rect, -180f, 180f, true, paint)
            rect[0f, (height - width).toFloat(), width.toFloat()] = height.toFloat()
            canvas.drawArc(rect, 0f, 180f, true, paint)
            val halfWidth = width.toFloat() / 2.0f
            canvas.drawRect(0f, halfWidth, width.toFloat(), height - halfWidth, paint)
        }
    }

    fun setColor(color: Int) {
        if (this.color != color) {
            this.color = color
            paint.color = color
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int {
        val alpha = Color.alpha(color)
        return when (alpha) {
            0xff -> {
                PixelFormat.OPAQUE
            }
            0x00 -> {
                PixelFormat.TRANSPARENT
            }
            else -> {
                PixelFormat.TRANSLUCENT
            }
        }
    }
}

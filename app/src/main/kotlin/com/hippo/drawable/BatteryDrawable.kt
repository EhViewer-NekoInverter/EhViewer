/*
 * Copyright (C) 2014 Hippo Seven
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
package com.hippo.drawable

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import com.hippo.yorozuya.MathUtils
import kotlin.math.sqrt

class BatteryDrawable : Drawable() {
    private val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val topRect: Rect
    private val bottomRect: Rect
    private val rightRect: Rect
    private val headRect: Rect
    private val electricRect: Rect
    private var color = Color.WHITE
    private var warningColor = Color.RED
    private var electricity = -1
    private var start = 0
    private var stop = 0

    init {
        paint.style = Paint.Style.FILL
        topRect = Rect()
        bottomRect = Rect()
        rightRect = Rect()
        headRect = Rect()
        electricRect = Rect()
        updatePaint()
    }

    override fun onBoundsChange(bounds: Rect) {
        val width = bounds.width()
        val height = bounds.height()
        val strokeWidth = (sqrt((width * width + height * height).toDouble()) * 0.06f).toInt()
        val turn1 = width * 6 / 7
        val turn2 = height / 3
        val secBottom = height - strokeWidth
        start = strokeWidth
        stop = turn1 - strokeWidth
        topRect[0, 0, turn1] = strokeWidth
        bottomRect[0, secBottom, turn1] = height
        rightRect[turn1 - strokeWidth, strokeWidth, turn1] = secBottom
        headRect[turn1, turn2, width] = height - turn2
        electricRect[0, strokeWidth, stop] = secBottom
    }

    /**
     * How to draw:
     * |------------------------------|
     * |\\\\\\\\\\\\\\\\\\\\\\\\\\\\\\|
     * |------------------------------|---|
     * |/////////////////|         |//|\\\|
     * |/////////////////|         |//|\\\|
     * |------------------------------|---|
     * |\\\\\\\\\\\\\\\\\\\\\\\\\\\\\\|
     * |------------------------------|
     */
    override fun draw(canvas: Canvas) {
        if (electricity == -1) {
            return
        }
        electricRect.right = MathUtils.lerp(start, stop, electricity / 100.0f)
        canvas.drawRect(topRect, paint)
        canvas.drawRect(bottomRect, paint)
        canvas.drawRect(rightRect, paint)
        canvas.drawRect(headRect, paint)
        canvas.drawRect(electricRect, paint)
    }

    private val isWarn: Boolean
        get() = electricity <= WARN_LIMIT

    fun setColor(color: Int) {
        if (this.color == color) {
            return
        }
        this.color = color
        if (!isWarn) {
            paint.color = color
            invalidateSelf()
        }
    }

    fun setWarningColor(color: Int) {
        if (warningColor == color) {
            return
        }
        warningColor = color
        if (isWarn) {
            paint.color = warningColor
            invalidateSelf()
        }
    }

    fun setElect(elect: Int) {
        if (electricity == elect) {
            return
        }
        electricity = elect
        updatePaint()
    }

    fun setElect(elect: Int, warn: Boolean) {
        if (electricity == elect) {
            return
        }
        electricity = elect
        updatePaint(warn)
    }

    private fun updatePaint(warn: Boolean = isWarn) {
        if (warn) {
            paint.color = warningColor
        } else {
            paint.color = color
        }
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(cf: ColorFilter?) {
        paint.colorFilter = cf
    }

    @Deprecated(
        "Deprecated in Java",
        ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"),
    )
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val WARN_LIMIT = 15
    }
}

/*
 * Copyright (C) 2015 Hippo Seven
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

import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.annotation.Keep
import androidx.core.graphics.withTranslation
import com.hippo.ehviewer.R
import com.hippo.yorozuya.MathUtils
import kotlin.math.roundToInt

/**
 * @param context used to get the configuration for the drawable from
 */
class AddDeleteDrawable(context: Context, color: Int) : Drawable() {
    private val paint = Paint()
    private val path = Path()
    private val size: Int
    private var progressValue = 0f
    private var autoUpdateMirror = false
    private var verticalMirror = false

    init {
        val resources = context.resources
        size = resources.getDimensionPixelSize(R.dimen.add_size)
        val barThickness = resources.getDimension(R.dimen.add_thickness).roundToInt().toFloat()
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.MITER
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = barThickness
        val halfSize = (size / 2).toFloat()
        path.moveTo(0f, -halfSize)
        path.lineTo(0f, halfSize)
        path.moveTo(-halfSize, 0f)
        path.lineTo(halfSize, 0f)
    }

    override fun draw(canvas: Canvas) {
        val bounds = getBounds()
        val canvasRotate: Float = if (verticalMirror) {
            MathUtils.lerp(270f, 135f, progressValue)
        } else {
            MathUtils.lerp(0f, 135f, progressValue)
        }
        canvas.withTranslation(bounds.centerX().toFloat(), bounds.centerY().toFloat()) {
            rotate(canvasRotate)
            drawPath(path, paint)
        }
    }

    fun setColor(color: Int) {
        paint.color = color
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(cf: ColorFilter?) {
        paint.colorFilter = cf
    }

    override fun getIntrinsicHeight(): Int = size * 6 / 5

    override fun getIntrinsicWidth(): Int = size * 6 / 5

    /**
     * If set, canvas is flipped when progress reached to end and going back to start.
     */
    private fun setVerticalMirror(verticalMirror: Boolean) {
        this.verticalMirror = verticalMirror
    }

    @get:Keep
    @set:Keep
    var progress: Float
        get() = progressValue
        set(progress) {
            if (autoUpdateMirror) {
                if (progress == 1f) {
                    setVerticalMirror(true)
                } else if (progress == 0f) {
                    setVerticalMirror(false)
                }
            }
            progressValue = progress
            invalidateSelf()
        }

    fun setAdd(duration: Long) {
        setShape(false, duration)
    }

    fun setDelete(duration: Long) {
        setShape(true, duration)
    }

    private fun setShape(delete: Boolean, duration: Long) {
        if (!(!delete && progressValue == 0f || delete && progressValue == 1f)) {
            val endProgress = if (delete) 1f else 0f
            if (duration <= 0) {
                progress = endProgress
            } else {
                ObjectAnimator.ofFloat(this, "progress", endProgress).apply {
                    this.duration = duration
                    setAutoCancel(true)
                    start()
                }
            }
        }
    }

    @Deprecated(
        "Deprecated in Java",
        ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"),
    )
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

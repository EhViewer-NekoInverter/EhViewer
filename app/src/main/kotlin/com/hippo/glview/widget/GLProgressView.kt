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

package com.hippo.glview.widget

import android.graphics.Color
import android.graphics.Path
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import com.hippo.glview.anim.Animation
import com.hippo.glview.anim.FloatAnimation
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.glrenderer.GLPaint
import com.hippo.glview.view.AnimationTime
import com.hippo.glview.view.GLView
import kotlin.math.max
import kotlin.math.min

open class GLProgressView : GLView() {
    private val paint = GLPaint().apply {
        setColor(Color.WHITE)
        setBackgroundColor(Color.BLACK)
    }
    private val animations = ArrayList<Animation>()
    private var cx = 0f
    private var cy = 0f
    private var radiusX = 0f
    private var radiusY = 0f
    private var trimStart = 0f
    private var trimEnd = 0f
    private var trimOffset = 0f
    private var trimRotation = 0f
    private var indeterminate = false

    init {
        setupAnimations()
    }

    open fun setupAnimations() {
        animations.add(animation(0.75f, 1333L, trimStartInterpolator) { trimStart = it })
        animations.add(animation(0.75f, 1333L, trimEndInterpolator) { trimEnd = it })
        animations.add(animation(0.25f, 1333L, linearInterpolator) { trimOffset = it })
        animations.add(animation(720f, 6665L, linearInterpolator) { trimRotation = it })
    }

    private fun animation(end: Float, duration: Long, interpolator: Interpolator, update: (Float) -> Unit): FloatAnimation = object : FloatAnimation() {
        override fun onCalculate(progress: Float) {
            super.onCalculate(progress)
            update(value)
        }
    }.apply {
        setRange(0f, end)
        this.duration = duration
        this.interpolator = interpolator
        repeatCount = Animation.INFINITE
    }

    override fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changeSize, left, top, right, bottom)
        val width = right - left
        val height = bottom - top
        paint.setLineWidth(min(width, height) / 12f)
        cx = width.toFloat() / 2
        cy = height.toFloat() / 2
        radiusX = width / 48f * 19f
        radiusY = height / 48f * 19f
    }

    open var color: Int = Color.WHITE
        set(value) {
            field = value
            paint.setColor(value)
            invalidate()
        }

    override fun setBackgroundColor(color: Int) {
        super.setBackgroundColor(color)
        paint.setBackgroundColor(color)
        invalidate()
    }
    open var isIndeterminate: Boolean
        get() = indeterminate
        set(value) {
            if (indeterminate != value) {
                indeterminate = value
                if (value) {
                    animations.forEach { it.reset() }
                } else {
                    animations.forEach { it.cancel() }
                }
                invalidate()
            }
        }

    open fun setProgress(progress: Float) {
        if (!indeterminate) {
            trimStart = 0f
            trimEnd = progress
            trimOffset = 0f
            trimRotation = 0f
            invalidate()
        }
    }

    override fun onRender(canvas: GLCanvas) {
        update()
        val centerX = getWidth() / 2
        val centerY = getHeight() / 2
        val startAngle = (trimStart + trimOffset) * 360f - 90
        val sweepAngle = max(12f, (trimEnd - trimStart) * 360f)
        val rotation = trimRotation + startAngle

        canvas.save()
        canvas.translate(centerX.toFloat(), centerY.toFloat())
        canvas.rotate(rotation, 0f, 0f, 1f)
        if (rotation % 180 != 0f) {
            canvas.translate((-centerY).toFloat(), (-centerX).toFloat())
        } else {
            canvas.translate((-centerX).toFloat(), (-centerY).toFloat())
        }
        canvas.drawArc(cx, cy, radiusX, radiusY, sweepAngle, paint)
        canvas.restore()
    }

    private fun update() {
        var needsInvalidate = false
        if (indeterminate) {
            val currentTime = AnimationTime.get()
            for (animation in animations) {
                needsInvalidate = animation.calculate(currentTime) or needsInvalidate
            }
        }
        if (needsInvalidate) invalidate()
    }

    companion object {
        private val linearInterpolator = LinearInterpolator()
        private val trimStartInterpolator = PathInterpolator(
            Path().apply {
                moveTo(0f, 0f)
                lineTo(0.5f, 0f)
                cubicTo(0.7f, 0f, 0.6f, 1f, 1f, 1f)
            },
        )
        private val trimEndInterpolator = PathInterpolator(
            Path().apply {
                moveTo(0f, 0f)
                cubicTo(0.2f, 0f, 0.1f, 1f, 0.5f, 1f)
                lineTo(1f, 1f)
            },
        )
    }
}

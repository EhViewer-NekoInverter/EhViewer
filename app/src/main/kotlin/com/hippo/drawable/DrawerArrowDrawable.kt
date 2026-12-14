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
import androidx.annotation.ColorInt
import androidx.annotation.Keep
import androidx.core.graphics.withTranslation
import com.hippo.ehviewer.R
import com.hippo.yorozuya.MathUtils
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A drawable that can draw a "Drawer hamburger" menu or an Arrow and animate between them.
 * @param context used to get the configuration for the drawable from
*/
class DrawerArrowDrawable(context: Context, color: Int) : Drawable() {
    private val paint = Paint()
    private val barThickness: Float

    // The length of top and bottom bars when they merge into an arrow
    private val topBottomArrowSize: Float

    // The length of middle bar
    private val barSize: Float

    // The length of the middle bar when arrow is shaped
    private val middleArrowSize: Float

    // The space between bars when they are parallel
    private val barGap: Float

    // Whether bars should spin or not during progress
    private val spin: Boolean

    // Use Path instead of canvas operations so that if color has transparency, overlapping sections
    // wont look different
    private val path = Path()

    // The reported intrinsic size of the drawable.
    private val size: Int

    // the amount that overlaps w/ bar size when rotation is max
    private val maxCutForBarSize: Float

    // Whether we should mirror animation when animation is reversed.
    private var verticalMirror = false

    // The interpolated version of the original progress
    private var progressValue = 0f

    init {
        val resources = context.resources
        paint.isAntiAlias = true
        paint.color = color
        size = resources.getDimensionPixelSize(R.dimen.dad_drawable_size)
        // round this because having this floating may cause bad measurements
        barSize = resources.getDimension(R.dimen.dad_bar_size).roundToInt().toFloat()
        // round this because having this floating may cause bad measurements
        topBottomArrowSize =
            resources.getDimension(R.dimen.dad_top_bottom_bar_arrow_size).roundToInt().toFloat()
        barThickness = resources.getDimension(R.dimen.dad_thickness)
        // round this because having this floating may cause bad measurements
        barGap = resources.getDimension(R.dimen.dad_gap_between_bars).roundToInt().toFloat()
        spin = resources.getBoolean(R.bool.dad_spin_bars)
        middleArrowSize = resources.getDimension(R.dimen.dad_middle_bar_arrow_size)
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.MITER
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = barThickness
        maxCutForBarSize = (barThickness / 2 * cos(ARROW_HEAD_ANGLE.toDouble())).toFloat()
    }

    /**
     * If set, canvas is flipped when progress reached to end and going back to start.
     */
    private fun setVerticalMirror(verticalMirror: Boolean) {
        this.verticalMirror = verticalMirror
    }

    override fun draw(canvas: Canvas) {
        val bounds = getBounds()
        // Interpolated widths of arrow bars
        val arrowSize = MathUtils.lerp(barSize, topBottomArrowSize, progressValue)
        val middleBarSize = MathUtils.lerp(barSize, middleArrowSize, progressValue)
        // Interpolated size of middle bar
        val middleBarCut = MathUtils.lerp(0f, maxCutForBarSize, progressValue).roundToInt().toFloat()
        // The rotation of the top and bottom bars (that make the arrow head)
        val rotation = MathUtils.lerp(0f, ARROW_HEAD_ANGLE, progressValue)

        // The whole canvas rotates as the transition happens
        val canvasRotate = MathUtils.lerp(-180, 0, progressValue).toFloat()
        val arrowWidth = (arrowSize * cos(rotation.toDouble())).roundToInt().toFloat()
        val arrowHeight = (arrowSize * sin(rotation.toDouble())).roundToInt().toFloat()
        path.rewind()
        val topBottomBarOffset = MathUtils.lerp(
            barGap + barThickness,
            -maxCutForBarSize,
            progressValue,
        )
        val arrowEdge = -middleBarSize / 2
        // draw middle bar
        path.moveTo(arrowEdge + middleBarCut, 0f)
        path.rLineTo(middleBarSize - middleBarCut * 2, 0f)

        // bottom bar
        path.moveTo(arrowEdge, topBottomBarOffset)
        path.rLineTo(arrowWidth, arrowHeight)

        // top bar
        path.moveTo(arrowEdge, -topBottomBarOffset)
        path.rLineTo(arrowWidth, -arrowHeight)
        path.close()
        canvas.withTranslation(bounds.centerX().toFloat(), bounds.centerY().toFloat()) {
            // Rotate the whole canvas if spinning, if not, rotate it 180 to get
            // the arrow pointing the other way for RTL.
            if (spin) {
                rotate(canvasRotate * if (verticalMirror) -1 else 1)
            }
            drawPath(path, paint)
        }
    }

    fun setColor(@ColorInt color: Int) {
        paint.color = color
        invalidateSelf()
    }

    override fun setAlpha(i: Int) {
        paint.alpha = i
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    override fun getIntrinsicHeight(): Int = size

    override fun getIntrinsicWidth(): Int = size

    @Deprecated(
        "Deprecated in Java",
        ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"),
    )
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    @get:Keep
    @set:Keep
    var progress: Float
        get() = progressValue
        set(progress) {
            if (progress == 1f) {
                setVerticalMirror(true)
            } else if (progress == 0f) {
                setVerticalMirror(false)
            }
            progressValue = progress
            invalidateSelf()
        }

    fun setMenu(duration: Long) {
        setShape(false, duration)
    }

    fun setArrow(duration: Long) {
        setShape(true, duration)
    }

    private fun setShape(arrow: Boolean, duration: Long) {
        if (!(!arrow && progressValue == 0f || arrow && progressValue == 1f)) {
            val endProgress = if (arrow) 1f else 0f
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

    companion object {
        // The angle in degrees that the arrow head is inclined at.
        private val ARROW_HEAD_ANGLE = Math.toRadians(45.0).toFloat()
    }
}

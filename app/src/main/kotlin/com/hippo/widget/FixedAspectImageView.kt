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
package com.hippo.widget

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import androidx.core.content.withStyledAttributes
import com.google.android.material.imageview.ShapeableImageView
import com.hippo.ehviewer.R
import com.hippo.yorozuya.MathUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

open class FixedAspectImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : ShapeableImageView(
    context,
    attrs,
    defStyle,
) {
    private var minWidth = 0
    private var minHeight = 0
    private var maxWidth = Int.MAX_VALUE
    private var maxHeight = Int.MAX_VALUE
    private var adjustViewBounds = false

    // width / height
    private var aspectRatio = -1f

    @SuppressLint("ResourceType")
    private fun init(context: Context, attrs: AttributeSet?, defStyle: Int) {
        // Make sure we get value from xml
        context.withStyledAttributes(attrs, MIN_ATTRS, defStyle, 0) {
            setMinimumWidth(getDimensionPixelSize(0, 0))
            setMinimumHeight(getDimensionPixelSize(1, 0))
        }
        context.withStyledAttributes(attrs, ATTRS, defStyle, 0) {
            setAdjustViewBounds(getBoolean(0, false))
            setMaxWidth(getDimensionPixelSize(1, Int.MAX_VALUE))
            setMaxHeight(getDimensionPixelSize(2, Int.MAX_VALUE))
        }
        context.withStyledAttributes(
            attrs,
            R.styleable.FixedAspectImageView,
            defStyle,
            0,
        ) {
            aspectRatio = getFloat(R.styleable.FixedAspectImageView_aspect, -1f)
        }
    }

    override fun setMinimumWidth(minWidth: Int) {
        super.setMinimumWidth(minWidth)
        this.minWidth = minWidth
    }

    override fun setMinimumHeight(minHeight: Int) {
        super.setMinimumHeight(minHeight)
        this.minHeight = minHeight
    }

    override fun setMaxWidth(maxWidth: Int) {
        super.setMaxWidth(maxWidth)
        this.maxWidth = maxWidth
    }

    override fun setMaxHeight(maxHeight: Int) {
        super.setMaxHeight(maxHeight)
        this.maxHeight = maxHeight
    }

    override fun setAdjustViewBounds(adjustViewBounds: Boolean) {
        super.setAdjustViewBounds(adjustViewBounds)
        this.adjustViewBounds = adjustViewBounds
    }

    /**
     * Enable aspect will set AdjustViewBounds true.
     * Any negative float to disable it,
     * disable Aspect will not disable AdjustViewBounds.
     *
     * @param aspect width/height
     */
    var aspect: Float
        get() = aspectRatio
        set(aspect) {
            aspectRatio = if (aspect > 0) {
                aspect
            } else {
                -1f
            }
            requestLayout()
        }

    private fun resolveAdjustedSize(
        desiredSize: Int,
        minSize: Int,
        maxSize: Int,
        measureSpec: Int,
    ): Int {
        var result = desiredSize
        val specMode = MeasureSpec.getMode(measureSpec)
        val specSize = MeasureSpec.getSize(measureSpec)
        when (specMode) {
            MeasureSpec.UNSPECIFIED ->
                // Parent says we can be as big as we want. Just don't be smaller
                // than min size, and don't be larger than max size.
                result = MathUtils.clamp(desiredSize, minSize, maxSize)
            MeasureSpec.AT_MOST ->
                // Parent says we can be as big as we want, up to specSize.
                // Don't be larger than specSize, and don't be smaller
                // than min size, and don't be larger than max size.
                result = min(
                    MathUtils.clamp(desiredSize, minSize, maxSize).toDouble(),
                    specSize.toDouble(),
                ).toInt()
            MeasureSpec.EXACTLY ->
                // No choice. Do what we are told.
                result = specSize
        }
        return result
    }

    private fun isSizeAcceptable(size: Int, minSize: Int, maxSize: Int, measureSpec: Int): Boolean {
        val specMode = MeasureSpec.getMode(measureSpec)
        val specSize = MeasureSpec.getSize(measureSpec)
        return when (specMode) {
            MeasureSpec.UNSPECIFIED ->
                // Parent says we can be as big as we want. Just don't be smaller
                // than min size, and don't be larger than max size.
                size in minSize..maxSize
            MeasureSpec.AT_MOST ->
                // Parent says we can be as big as we want, up to specSize.
                // Don't be larger than specSize, and don't be smaller
                // than min size, and don't be larger than max size.
                size in minSize..specSize && size <= maxSize
            MeasureSpec.EXACTLY ->
                // No choice.
                size == specSize
            else -> // WTF? Return true to make you happy. (´・ω・`)
                true
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var w: Int
        var h: Int

        // Desired aspect ratio of the view's contents (not including padding)
        var desiredAspect = 0.0f

        // We are allowed to change the view's width
        var resizeWidth = false

        // We are allowed to change the view's height
        var resizeHeight = false
        val widthSpecMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightSpecMode = MeasureSpec.getMode(heightMeasureSpec)
        val drawable = getDrawable()
        if (drawable == null) {
            // If no drawable, its intrinsic size is 0.
            h = 0
            w = 0

            // Aspect is forced set.
            if (aspect > 0.0f) {
                resizeWidth = widthSpecMode != MeasureSpec.EXACTLY
                resizeHeight = heightSpecMode != MeasureSpec.EXACTLY
                desiredAspect = aspect
            }
        } else {
            w = drawable.intrinsicWidth
            h = drawable.intrinsicHeight
            if (w <= 0) w = 1
            if (h <= 0) h = 1
            if (adjustViewBounds) {
                // We are supposed to adjust view bounds to match the aspect
                // ratio of our drawable. See if that is possible.
                resizeWidth = widthSpecMode != MeasureSpec.EXACTLY
                resizeHeight = heightSpecMode != MeasureSpec.EXACTLY
                desiredAspect = w.toFloat() / h.toFloat()
            } else if (aspect > 0.0f) {
                // Aspect is forced set.
                resizeWidth = widthSpecMode != MeasureSpec.EXACTLY
                resizeHeight = heightSpecMode != MeasureSpec.EXACTLY
                desiredAspect = aspect
            }
        }
        val pLeft = paddingLeft
        val pRight = paddingRight
        val pTop = paddingTop
        val pBottom = paddingBottom
        var widthSize: Int
        var heightSize: Int
        if (resizeWidth || resizeHeight) {
            // If we get here, it means we want to resize to match the
            // drawables aspect ratio, and we have the freedom to change at
            // least one dimension.

            // Get the max possible width given our constraints
            widthSize =
                resolveAdjustedSize(w + pLeft + pRight, minWidth, maxWidth, widthMeasureSpec)

            // Get the max possible height given our constraints
            heightSize =
                resolveAdjustedSize(h + pTop + pBottom, minHeight, maxHeight, heightMeasureSpec)
            if (desiredAspect != 0.0f) {
                // See what our actual aspect ratio is
                val actualAspect = (widthSize - pLeft - pRight).toFloat() /
                    (heightSize - pTop - pBottom)
                if (abs((actualAspect - desiredAspect).toDouble()) > 0.0000001) {
                    var done = false

                    // Try adjusting width to be proportional to height
                    if (resizeWidth) {
                        val newWidth = (desiredAspect * (heightSize - pTop - pBottom)).toInt() +
                            pLeft + pRight

                        // Allow the width to outgrow its original estimate if height is fixed.
                        // if (!resizeHeight) {
                        // widthSize = resolveAdjustedSize(newWidth, minWidth, maxWidth, widthMeasureSpec);
                        // }
                        if (isSizeAcceptable(newWidth, minWidth, maxWidth, widthMeasureSpec)) {
                            widthSize = newWidth
                            done = true
                        }
                    }

                    // Try adjusting height to be proportional to width
                    if (!done && resizeHeight) {
                        val newHeight = ((widthSize - pLeft - pRight) / desiredAspect).toInt() +
                            pTop + pBottom

                        // Allow the height to outgrow its original estimate if width is fixed.
                        if (!resizeWidth) {
                            heightSize = resolveAdjustedSize(
                                newHeight,
                                minHeight,
                                maxHeight,
                                heightMeasureSpec,
                            )
                        }
                        if (isSizeAcceptable(
                                newHeight,
                                minHeight,
                                maxHeight,
                                heightMeasureSpec,
                            )
                        ) {
                            heightSize = newHeight
                        }
                    }
                }
            }
        } else {
            // We are either don't want to preserve the drawables aspect ratio,
            // or we are not allowed to change view dimensions. Just measure in
            // the normal way.
            w += pLeft + pRight
            h += pTop + pBottom
            w = max(w.toDouble(), suggestedMinimumWidth.toDouble()).toInt()
            h = max(h.toDouble(), suggestedMinimumHeight.toDouble()).toInt()
            widthSize = resolveSizeAndState(w, widthMeasureSpec, 0)
            heightSize = resolveSizeAndState(h, heightMeasureSpec, 0)
        }
        setMeasuredDimension(widthSize, heightSize)
    }

    companion object {
        private val MIN_ATTRS = intArrayOf(
            android.R.attr.minWidth,
            android.R.attr.minHeight,
        )
        private val ATTRS = intArrayOf(
            android.R.attr.adjustViewBounds,
            android.R.attr.maxWidth,
            android.R.attr.maxHeight,
        )
    }

    init {
        init(context, attrs, defStyle)
    }
}

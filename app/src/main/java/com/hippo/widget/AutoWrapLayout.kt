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
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import com.hippo.ehviewer.R

class AutoWrapLayout : ViewGroup {
    private val rects = ArrayList<Rect>()
    var alignment: Alignment? = null
        set(value) {
            if (value != null && field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)

    constructor(context: Context, attrs: AttributeSet?, defStyle: Int) : super(context, attrs, defStyle) {
        val a = context.obtainStyledAttributes(attrs, R.styleable.AutoWrapLayout, defStyle, 0)
        try {
            val index = a.getInt(R.styleable.AutoWrapLayout_alignment, -1)
            if (index >= 0) alignment = Alignment.entries[index]
        } finally {
            a.recycle()
        }
    }

    private fun adjustBaseline(lineHeight: Int, startIndex: Int, endIndex: Int) {
        if (alignment == Alignment.TOP) return
        for (index in startIndex until endIndex) {
            val child = getChildAt(index)
            val lp = child.layoutParams as MarginLayoutParams
            val rect = rects[index]
            val offset = lineHeight - rect.height() - lp.topMargin - lp.bottomMargin
            when (alignment) {
                Alignment.CENTER -> rect.offset(0, offset / 2)
                Alignment.BOTTOM -> rect.offset(0, offset)
                else -> Unit
            }
        }
    }

    @SuppressLint("DrawAllocation")
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val maxWidth = if (widthMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(widthMeasureSpec)
        val maxHeight = if (heightMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(heightMeasureSpec)
        val maxRightBound = maxWidth - paddingRight
        val maxBottomBound = maxHeight - paddingBottom
        var rightBound = paddingLeft
        var maxRightNoPadding = rightBound
        var lastMaxBottom = paddingTop
        var maxBottom = lastMaxBottom
        var lineStartIndex = 0

        rects.clear()
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            child.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
            if (child.visibility == View.GONE) continue
            val lp = child.layoutParams as MarginLayoutParams
            var childWidth = child.measuredWidth
            var childHeight = child.measuredHeight
            var left = rightBound + lp.leftMargin
            var right = left + childWidth
            rightBound = right + lp.rightMargin
            if (rightBound > maxRightBound) {
                adjustBaseline(maxBottom - lastMaxBottom, lineStartIndex, index)
                if (maxBottom >= maxBottomBound) break
                if (index == lineStartIndex) {
                    child.measure(
                        MeasureSpec.makeMeasureSpec(maxWidth - paddingLeft - paddingRight - lp.leftMargin - lp.rightMargin, MeasureSpec.AT_MOST),
                        MeasureSpec.UNSPECIFIED,
                    )
                    childWidth = child.measuredWidth
                    childHeight = child.measuredHeight
                }
                left = paddingLeft + lp.leftMargin
                right = left + childWidth
                rightBound = right + lp.rightMargin
                lastMaxBottom = maxBottom
                lineStartIndex = index
            }
            val top = lastMaxBottom + lp.topMargin
            val bottom = top + childHeight
            val bottomBound = bottom + lp.bottomMargin
            maxRightNoPadding = maxOf(maxRightNoPadding, rightBound)
            maxBottom = maxOf(maxBottom, bottomBound)
            rects.add(Rect(left, top, right, bottom))
        }
        adjustBaseline(maxBottom - lastMaxBottom, lineStartIndex, rects.size)
        val measuredWidth = if (widthMode == MeasureSpec.EXACTLY) maxWidth else maxRightNoPadding + paddingRight
        val measuredHeight = if (heightMode == MeasureSpec.EXACTLY) {
            maxHeight
        } else {
            val height = maxBottom + paddingBottom
            if (heightMode == MeasureSpec.AT_MOST) minOf(height, maxHeight) else height
        }
        setMeasuredDimension(measuredWidth, measuredHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in rects.indices) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val rect = rects[i]
            child.layout(rect.left, rect.top, rect.right, rect.bottom)
        }
    }

    override fun generateLayoutParams(attrs: AttributeSet): MarginLayoutParams = MarginLayoutParams(context, attrs)

    override fun generateDefaultLayoutParams(): MarginLayoutParams = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    override fun generateLayoutParams(p: LayoutParams): MarginLayoutParams = MarginLayoutParams(p)

    enum class Alignment(val nativeInt: Int) {
        TOP(0),
        CENTER(1),
        BOTTOM(2),
    }
}

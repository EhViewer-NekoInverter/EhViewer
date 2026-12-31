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

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone
import com.hippo.ehviewer.R
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.ViewUtils
import kotlin.math.max

open class SimpleGridLayout(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : ViewGroup(context, attrs, defStyle) {
    private var columnCount = 0
    private var itemMargin = 0
    private var rowHeights = IntArray(0)
    private var itemWidth = 0

    init {
        init(context, attrs)
    }

    private fun init(context: Context, attrs: AttributeSet?) {
        val attributes = context.obtainStyledAttributes(attrs, R.styleable.SimpleGridLayout)
        try {
            columnCount = attributes.getInteger(R.styleable.SimpleGridLayout_columnCount, 3)
            itemMargin = attributes.getDimensionPixelOffset(R.styleable.SimpleGridLayout_itemMargin, 0)
        } finally {
            attributes.recycle()
        }
    }

    open fun setItemMargin(itemMargin: Int) {
        if (this.itemMargin != itemMargin) {
            this.itemMargin = itemMargin
            requestLayout()
        }
    }

    open fun setColumnCount(columnCount: Int) {
        check(columnCount > 0) { "Column count can't be $columnCount" }
        if (this.columnCount != columnCount) {
            this.columnCount = columnCount
            ensureRowCapacity()
            requestLayout()
        }
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        ensureRowCapacity()
    }

    private fun ensureRowCapacity() {
        val required = MathUtils.ceilDivide(childCount, columnCount)
        if (required > rowHeights.size) {
            rowHeights = IntArray(max(required, rowHeights.size * 2))
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val heights = rowHeights
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val maxWidth = if (widthMode == MeasureSpec.UNSPECIFIED) 300 else MeasureSpec.getSize(widthMeasureSpec)
        val maxHeight = if (heightMode == MeasureSpec.UNSPECIFIED) ViewUtils.MAX_SIZE else MeasureSpec.getSize(heightMeasureSpec)

        itemWidth = max((maxWidth - paddingLeft - paddingRight - ((columnCount - 1) * itemMargin)) / columnCount, 1)
        val childWidthSpec = MeasureSpec.makeMeasureSpec(itemWidth, MeasureSpec.EXACTLY)
        var measuredHeight = 0
        var rowHeight = 0
        var row = 0
        var indexInRow = 0
        val count = childCount
        for (index in 0 until count) {
            val child = getChildAt(index)
            if (child.isGone) continue
            child.measure(childWidthSpec, MeasureSpec.UNSPECIFIED)
            if (indexInRow == columnCount) {
                indexInRow = 0
                rowHeight = 0
                row++
            }
            rowHeight = max(rowHeight, child.measuredHeight)
            if (indexInRow == columnCount - 1 || index == count - 1) {
                heights[row] = rowHeight
                measuredHeight += rowHeight + itemMargin
            }
            indexInRow++
        }
        measuredHeight -= itemMargin
        measuredHeight = (measuredHeight + paddingTop + paddingBottom).coerceIn(0, maxHeight)
        setMeasuredDimension(maxWidth, measuredHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val paddingLeft = paddingLeft
        var left = paddingLeft
        var top = paddingTop
        var row = 0
        var indexInRow = 0
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.isGone) continue
            if (indexInRow == columnCount) {
                left = paddingLeft
                top += rowHeights[row] + itemMargin
                indexInRow = 0
                row++
            }
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
            left += itemWidth + itemMargin
            indexInRow++
        }
    }
}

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

package com.hippo.widget

import android.content.Context
import android.util.AttributeSet

internal fun suitableGridSpanCount(total: Int, single: Int): Int {
    val span = total / single
    if (span <= 0) return 1
    val span2 = span + 1
    val deviation = Math.abs(1 - total.toFloat() / span / single.toFloat())
    val deviation2 = Math.abs(1 - total.toFloat() / span2 / single.toFloat())
    return if (deviation < deviation2) span else span2
}

internal fun minGridSpanCount(total: Int, single: Int): Int = Math.max(1, total / single)

open class SimpleGridAutoSpanLayout : SimpleGridLayout {
    private var columnSize = -1
    private var columnSizeChanged = true
    private var strategy = 0

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyle: Int) : super(context, attrs, defStyle)

    open fun setColumnSize(columnSize: Int) {
        if (columnSize == this.columnSize) return
        this.columnSize = columnSize
        columnSizeChanged = true
    }

    open fun setStrategy(strategy: Int) {
        if (strategy == this.strategy) return
        this.strategy = strategy
        columnSizeChanged = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        if (columnSizeChanged && columnSize > 0 && widthMode == MeasureSpec.EXACTLY) {
            val totalSpace = widthSize - paddingRight - paddingLeft
            val spanCount = if (strategy == STRATEGY_SUITABLE_SIZE) {
                getSpanCountForSuitableSize(totalSpace, columnSize)
            } else {
                getSpanCountForMinSize(totalSpace, columnSize)
            }
            setColumnCount(spanCount)
            columnSizeChanged = false
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    companion object {
        const val STRATEGY_SUITABLE_SIZE = 1

        @JvmStatic
        fun getSpanCountForSuitableSize(total: Int, single: Int): Int = suitableGridSpanCount(total, single)

        @JvmStatic
        fun getSpanCountForMinSize(total: Int, single: Int): Int = minGridSpanCount(total, single)
    }
}

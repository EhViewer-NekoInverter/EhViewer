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

package com.hippo.widget.recyclerview

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.hippo.widget.minGridSpanCount
import com.hippo.widget.suitableGridSpanCount

open class AutoStaggeredGridLayoutManager(columnSize: Int, orientation: Int) :
    StaggeredGridLayoutManager(1, orientation) {
    private var columnSize = -1
    private var columnSizeChanged = true
    private var strategy = 0
    private var listeners: MutableList<OnUpdateSpanCountListener?>? = null

    init {
        setColumnSize(columnSize)
    }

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

    override fun onMeasure(recycler: RecyclerView.Recycler, state: RecyclerView.State, widthSpec: Int, heightSpec: Int) {
        if (columnSizeChanged && columnSize > 0) {
            val totalSpace = if (orientation == VERTICAL) {
                check(View.MeasureSpec.getMode(widthSpec) == View.MeasureSpec.EXACTLY) {
                    "RecyclerView need a fixed width for AutoStaggeredGridLayoutManager"
                }
                View.MeasureSpec.getSize(widthSpec) - paddingRight - paddingLeft
            } else {
                check(View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.EXACTLY) {
                    "RecyclerView need a fixed height for AutoStaggeredGridLayoutManager"
                }
                View.MeasureSpec.getSize(heightSpec) - paddingTop - paddingBottom
            }
            val count = if (strategy == STRATEGY_SUITABLE_SIZE) {
                getSpanCountForSuitableSize(totalSpace, columnSize)
            } else {
                getSpanCountForMinSize(totalSpace, columnSize)
            }
            spanCount = count
            columnSizeChanged = false
            listeners?.let { items ->
                val countBeforeCallbacks = items.size
                for (i in 0 until countBeforeCallbacks) items[i]!!.onUpdateSpanCount(count)
            }
        }
        super.onMeasure(recycler, state, widthSpec, heightSpec)
    }

    open fun addOnUpdateSpanCountListener(listener: OnUpdateSpanCountListener?) {
        val items = listeners ?: mutableListOf<OnUpdateSpanCountListener?>().also { listeners = it }
        items.add(listener)
    }

    open fun removeOnUpdateSpanCountListener(listener: OnUpdateSpanCountListener?) {
        listeners?.remove(listener)
    }

    fun interface OnUpdateSpanCountListener {
        fun onUpdateSpanCount(spanCount: Int)
    }

    companion object {
        const val STRATEGY_MIN_SIZE = 0
        const val STRATEGY_SUITABLE_SIZE = 1

        @JvmStatic
        fun getSpanCountForSuitableSize(total: Int, single: Int): Int = suitableGridSpanCount(total, single)

        @JvmStatic
        fun getSpanCountForMinSize(total: Int, single: Int): Int = minGridSpanCount(total, single)
    }
}

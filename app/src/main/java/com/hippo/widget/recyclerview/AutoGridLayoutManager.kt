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

import android.content.Context
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hippo.widget.minGridSpanCount
import com.hippo.widget.suitableGridSpanCount

open class AutoGridLayoutManager : GridLayoutManager {
    private var columnSize = -1
    private var columnSizeChanged = true
    private var strategy = 0
    private var fakePadding = 0
    private var listeners: MutableList<OnUpdateSpanCountListener?>? = null

    constructor(context: Context, columnSize: Int, fakePadding: Int) : super(context, 1) {
        this.fakePadding = fakePadding
        setColumnSize(columnSize)
    }

    constructor(context: Context, columnSize: Int, orientation: Int, reverseLayout: Boolean) :
        super(context, 1, orientation, reverseLayout) {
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

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        if (columnSizeChanged && columnSize > 0) {
            val totalSpace = if (orientation == RecyclerView.VERTICAL) {
                width - paddingRight - paddingLeft - fakePadding
            } else {
                height - paddingTop - paddingBottom - fakePadding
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
        super.onLayoutChildren(recycler, state)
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
        const val STRATEGY_SUITABLE_SIZE = 1

        @JvmStatic
        fun getSpanCountForSuitableSize(total: Int, single: Int): Int = suitableGridSpanCount(total, single)

        @JvmStatic
        fun getSpanCountForMinSize(total: Int, single: Int): Int = minGridSpanCount(total, single)
    }
}

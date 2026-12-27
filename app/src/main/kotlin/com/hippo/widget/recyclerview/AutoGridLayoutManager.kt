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
import com.hippo.widget.suitableGridSpanCount

class AutoGridLayoutManager(context: Context, columnSize: Int, private val fakePadding: Int) :
    GridLayoutManager(context, 1) {
    private var columnSizeChanged = true

    var columnSize = columnSize
        set(value) {
            if (field == value) return
            field = value
            columnSizeChanged = true
        }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        if (columnSizeChanged && columnSize > 0) {
            val totalSpace = if (orientation == RecyclerView.VERTICAL) {
                width - paddingRight - paddingLeft - fakePadding
            } else {
                height - paddingTop - paddingBottom - fakePadding
            }
            spanCount = suitableGridSpanCount(totalSpace, columnSize)
            columnSizeChanged = false
        }
        super.onLayoutChildren(recycler, state)
    }
}

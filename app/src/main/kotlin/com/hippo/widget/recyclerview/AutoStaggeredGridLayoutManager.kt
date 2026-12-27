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

class AutoStaggeredGridLayoutManager(columnSize: Int, orientation: Int) : StaggeredGridLayoutManager(1, orientation) {
    /** How the number of spans is worked out from the size of a column. */
    enum class Strategy {
        /** As many spans as fit when each of them is at least as large as the column size. */
        MIN_SIZE,

        /** The number of spans that makes them closest to the column size. */
        SUITABLE_SIZE,
    }

    private var spanCountOutdated = true

    var columnSize = columnSize
        set(value) {
            if (field == value) return
            field = value
            spanCountOutdated = true
        }

    var strategy = Strategy.MIN_SIZE
        set(value) {
            if (field == value) return
            field = value
            spanCountOutdated = true
        }

    override fun onMeasure(recycler: RecyclerView.Recycler, state: RecyclerView.State, widthSpec: Int, heightSpec: Int) {
        if (spanCountOutdated && columnSize > 0) {
            val vertical = orientation == VERTICAL
            val measureSpec = if (vertical) widthSpec else heightSpec
            check(View.MeasureSpec.getMode(measureSpec) == View.MeasureSpec.EXACTLY) {
                "RecyclerView need a fixed ${if (vertical) "width" else "height"} for AutoStaggeredGridLayoutManager"
            }
            val padding = if (vertical) paddingLeft + paddingRight else paddingTop + paddingBottom
            val totalSpace = View.MeasureSpec.getSize(measureSpec) - padding
            spanCount = when (strategy) {
                Strategy.SUITABLE_SIZE -> suitableGridSpanCount(totalSpace, columnSize)
                Strategy.MIN_SIZE -> minGridSpanCount(totalSpace, columnSize)
            }
            spanCountOutdated = false
        }
        super.onMeasure(recycler, state, widthSpec, heightSpec)
    }
}

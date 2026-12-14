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
package com.hippo.easyrecyclerview

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.ItemDecoration

/**
 * Only work for [androidx.recyclerview.widget.LinearLayoutManager].
 * Show divider between item, just like
 * [android.widget.ListView.setDivider]
 */
class LinearDividerItemDecoration(orientation: Int, color: Int, thickness: Int) : ItemDecoration() {
    private val rect = Rect()
    private val paint = Paint()
    private var showFirstDivider = false
    private var showLastDivider = false
    private var orientation = 0
    private var thickness = 0
    private var paddingStart = 0
    private var paddingEnd = 0
    private var overlap = false
    private var showDividerHelper: ShowDividerHelper? = null

    init {
        paint.style = Paint.Style.FILL
        setOrientation(orientation)
        setColor(color)
        setThickness(thickness)
    }

    fun setShowDividerHelper(showDividerHelper: ShowDividerHelper?) {
        this.showDividerHelper = showDividerHelper
    }

    fun setOrientation(orientation: Int) {
        require(orientation == HORIZONTAL || orientation == VERTICAL) { "invalid orientation" }
        this.orientation = orientation
    }

    fun setColor(color: Int) {
        paint.color = color
    }

    fun setThickness(thickness: Int) {
        this.thickness = thickness
    }

    fun setShowFirstDivider(showFirstDivider: Boolean) {
        this.showFirstDivider = showFirstDivider
    }

    fun setShowLastDivider(showLastDivider: Boolean) {
        this.showLastDivider = showLastDivider
    }

    fun setPadding(padding: Int) {
        setPaddingStart(padding)
        setPaddingEnd(padding)
    }

    fun setPaddingStart(paddingStart: Int) {
        this.paddingStart = paddingStart
    }

    fun setPaddingEnd(paddingEnd: Int) {
        this.paddingEnd = paddingEnd
    }

    fun setOverlap(overlap: Boolean) {
        this.overlap = overlap
    }

    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        if (parent.adapter == null) {
            outRect[0, 0, 0] = 0
            return
        }
        if (overlap) {
            outRect[0, 0, 0] = 0
            return
        }
        val position = parent.getChildLayoutPosition(view)
        val itemCount = parent.adapter?.itemCount ?: return
        showDividerHelper?.let { helper ->
            if (orientation == VERTICAL) {
                if (position == 0 && helper.showDivider(0)) {
                    outRect.top = thickness
                }
                if (helper.showDivider(position + 1)) {
                    outRect.bottom = thickness
                }
            } else {
                if (position == 0 && helper.showDivider(0)) {
                    outRect.left = thickness
                }
                if (helper.showDivider(position + 1)) {
                    outRect.right = thickness
                }
            }
        } ?: run {
            if (orientation == VERTICAL) {
                if (position == 0 && showFirstDivider) {
                    outRect.top = thickness
                }
                outRect.bottom = thickness
                if (position == itemCount - 1 && !showLastDivider) {
                    outRect.bottom = 0
                }
            } else {
                if (position == 0 && showFirstDivider) {
                    outRect.left = thickness
                }
                outRect.right = thickness
                if (position == itemCount - 1 && !showLastDivider) {
                    outRect.right = 0
                }
            }
        }
    }

    override fun onDrawOver(
        c: Canvas,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        val adapter = parent.adapter ?: return
        val itemCount = adapter.itemCount
        if (orientation == VERTICAL) {
            val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val paddingLeft = if (isRtl) paddingEnd else paddingStart
            val paddingRight = if (isRtl) paddingStart else paddingEnd
            val left = parent.paddingLeft + paddingLeft
            val right = parent.width - parent.paddingRight - paddingRight
            val childCount = parent.childCount
            for (i in 0 until childCount) {
                val child = parent.getChildAt(i)
                val lp = child.layoutParams as RecyclerView.LayoutParams
                val position = parent.getChildLayoutPosition(child)
                var show = showDividerHelper?.showDivider(position + 1)
                    ?: (position != itemCount - 1 || showLastDivider)
                if (show) {
                    var top = child.bottom + lp.bottomMargin
                    if (overlap) {
                        top -= thickness
                    }
                    val bottom = top + thickness
                    rect[left, top, right] = bottom
                    c.drawRect(rect, paint)
                }
                if (position == 0) {
                    show = showDividerHelper?.showDivider(0) ?: showFirstDivider
                    if (show) {
                        var bottom = child.top + lp.topMargin
                        if (overlap) {
                            bottom += thickness
                        }
                        val top = bottom - thickness
                        rect[left, top, right] = bottom
                        c.drawRect(rect, paint)
                    }
                }
            }
        } else {
            val top = parent.paddingTop + paddingStart
            val bottom = parent.height - parent.paddingBottom - paddingEnd
            val childCount = parent.childCount
            for (i in 0 until childCount) {
                val child = parent.getChildAt(i)
                val lp = child.layoutParams as RecyclerView.LayoutParams
                val position = parent.getChildLayoutPosition(child)
                var show = showDividerHelper?.showDivider(position + 1)
                    ?: (position != itemCount - 1 || showLastDivider)
                if (show) {
                    var left = child.right + lp.rightMargin
                    if (overlap) {
                        left -= thickness
                    }
                    val right = left + thickness
                    rect[left, top, right] = bottom
                    c.drawRect(rect, paint)
                }
                if (position == 0) {
                    show = showDividerHelper?.showDivider(0) ?: showFirstDivider
                    if (show) {
                        var right = child.left + lp.leftMargin
                        if (overlap) {
                            right += thickness
                        }
                        val left = right - thickness
                        rect[left, top, right] = bottom
                        c.drawRect(rect, paint)
                    }
                }
            }
        }
    }

    fun interface ShowDividerHelper {
        fun showDivider(index: Int): Boolean
    }

    companion object {
        const val HORIZONTAL = LinearLayoutManager.HORIZONTAL
        const val VERTICAL = LinearLayoutManager.VERTICAL
    }
}

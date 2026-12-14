/*
 * Copyright 2019 Hippo Seven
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

package com.hippo.ehviewer.widget

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import androidx.core.view.DisplayCutoutCompat
import com.hippo.ehviewer.R

class GalleryHeader(context: Context, attrs: AttributeSet?) : ViewGroup(context, attrs) {
    private val batteryRect = Rect()
    private val progressRect = Rect()
    private val clockRect = Rect()
    private val location = IntArray(2)
    private var displayCutout: DisplayCutoutCompat? = null
    private var topInsets = 0
    private var battery: View? = null
    private var progress: View? = null
    private var clock: View? = null
    private var lastX = 0
    private var lastY = 0

    fun setDisplayCutout(displayCutout: DisplayCutoutCompat?) {
        if (this.displayCutout != displayCutout) {
            this.displayCutout = displayCutout
            requestLayout()
        }
    }

    fun setTopInsets(topInsets: Int) {
        if (this.topInsets != topInsets) {
            this.topInsets = topInsets
            requestLayout()
        }
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        battery = findViewById(R.id.battery)
        progress = findViewById(R.id.progress)
        clock = findViewById(R.id.clock)
    }

    private fun placeChild(rect: Rect, view: View, width: Int, paddingLeft: Int, paddingRight: Int) {
        val lp = view.layoutParams as MarginLayoutParams
        val left = when {
            view === battery -> paddingLeft + lp.leftMargin
            view === progress -> paddingLeft + (width - paddingLeft - paddingRight) / 2 - view.measuredWidth / 2
            else -> width - paddingRight - lp.rightMargin - view.measuredWidth
        }
        rect.set(left, lp.topMargin + topInsets, left + view.measuredWidth, lp.topMargin + topInsets + view.measuredHeight)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun offsetVertically(rect: Rect, view: View, width: Int): Boolean {
        var offset = 0
        placeChild(rect, view, width, 0, 0)
        rect.offset(lastX, lastY)
        for (notch in displayCutout!!.boundingRects) {
            if (Rect.intersects(notch, rect)) offset = Math.max(offset, notch.bottom - lastY)
        }
        if (offset == 0) return false
        rect.offset(-lastX, -lastY)
        rect.offset(0, offset)
        return true
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun getOffsetLeft(rect: Rect, view: View, width: Int): Int {
        var offset = 0
        placeChild(rect, view, width, 0, 0)
        rect.offset(lastX, lastY)
        for (notch in displayCutout!!.boundingRects) {
            if (Rect.intersects(notch, rect)) offset = Math.max(offset, notch.right - lastX)
        }
        return offset
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun getOffsetRight(rect: Rect, view: View, width: Int): Int {
        var offset = 0
        placeChild(rect, view, width, 0, 0)
        rect.offset(lastX, lastY)
        for (notch in displayCutout!!.boundingRects) {
            if (Rect.intersects(notch, rect)) offset = Math.max(offset, lastX + width - notch.left)
        }
        return offset
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        check(MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY)
        val width = MeasureSpec.getSize(widthMeasureSpec)
        var height = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            measureChild(child, widthMeasureSpec, heightMeasureSpec)
            val lp = child.layoutParams as MarginLayoutParams
            height = Math.max(height, child.measuredHeight + lp.topMargin + topInsets)
        }
        val battery = battery!!
        val progress = progress!!
        val clock = clock!!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && displayCutout != null) {
            if (offsetVertically(progressRect, progress, width)) {
                offsetVertically(batteryRect, battery, width)
                offsetVertically(clockRect, clock, width)
                height = Math.max(progressRect.bottom, Math.max(batteryRect.bottom, clockRect.bottom))
            } else {
                val left = getOffsetLeft(batteryRect, battery, width)
                val right = getOffsetRight(clockRect, clock, width)
                placeChild(batteryRect, battery, width, left, right)
                placeChild(progressRect, progress, width, left, right)
                placeChild(clockRect, clock, width, left, right)
            }
        } else {
            placeChild(batteryRect, battery, width, 0, 0)
            placeChild(progressRect, progress, width, 0, 0)
            placeChild(clockRect, clock, width, 0, 0)
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        battery!!.layout(batteryRect.left, batteryRect.top, batteryRect.right, batteryRect.bottom)
        progress!!.layout(progressRect.left, progressRect.top, progressRect.right, progressRect.bottom)
        clock!!.layout(clockRect.left, clockRect.top, clockRect.right, clockRect.bottom)
        getLocationOnScreen(location)
        if (lastX != location[0] || lastY != location[1]) {
            lastX = location[0]
            lastY = location[1]
            requestLayout()
        }
    }

    override fun generateLayoutParams(attrs: AttributeSet): MarginLayoutParams = MarginLayoutParams(context, attrs)

    override fun checkLayoutParams(p: LayoutParams?): Boolean = p is MarginLayoutParams

    override fun generateLayoutParams(lp: LayoutParams): MarginLayoutParams = if (lp is MarginLayoutParams) MarginLayoutParams(lp) else MarginLayoutParams(lp)
}

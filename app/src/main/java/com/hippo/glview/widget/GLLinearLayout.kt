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

package com.hippo.glview.widget

import androidx.annotation.IntDef
import com.hippo.glview.view.GLView
import com.hippo.glview.view.Gravity
import kotlin.math.max

open class GLLinearLayout : GLView() {
    private val tempList = ArrayList<GLView>()
    private var interval = 0
    private var orientation = VERTICAL

    open fun setInterval(interval: Int) {
        if (this.interval != interval) {
            this.interval = interval
            requestLayout()
        }
    }

    open fun setOrientation(@OrientationMode orientation: Int) {
        if (this.orientation != orientation) {
            this.orientation = orientation
            requestLayout()
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val layoutWidthSpec = MeasureSpec.makeMeasureSpec(
            MeasureSpec.getSize(widthSpec) - mPaddings.left - mPaddings.right,
            MeasureSpec.getMode(widthSpec),
        )
        val layoutHeightSpec = MeasureSpec.makeMeasureSpec(
            MeasureSpec.getSize(heightSpec) - mPaddings.top - mPaddings.bottom,
            MeasureSpec.getMode(heightSpec),
        )

        if (orientation == HORIZONTAL && MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) {
            var width = MeasureSpec.getSize(layoutWidthSpec)
            var sumWeight = 0f
            for (i in 0 until getComponentCount()) {
                val component = getComponent(i)
                if (component.getVisibility() == GONE) continue
                val lp = component.getLayoutParams() as LayoutParams
                if (lp.weight > 0f) {
                    sumWeight += lp.weight
                    tempList.add(component)
                } else {
                    measureComponent(component, layoutWidthSpec, layoutHeightSpec)
                    width -= component.getMeasuredWidth()
                }
            }
            for (component in tempList) {
                val lp = component.getLayoutParams() as LayoutParams
                val childWidthSpec = MeasureSpec.makeMeasureSpec((width * lp.weight / sumWeight).toInt(), MeasureSpec.EXACTLY)
                val childHeightSpec = getComponentSpec(layoutHeightSpec, lp.height)
                component.measure(childWidthSpec, childHeightSpec)
            }
            tempList.clear()
        } else if (orientation == VERTICAL && MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
            var height = MeasureSpec.getSize(layoutHeightSpec)
            var sumWeight = 0f
            for (i in 0 until getComponentCount()) {
                val component = getComponent(i)
                if (component.getVisibility() == GONE) continue
                val lp = component.getLayoutParams() as LayoutParams
                if (lp.weight > 0f) {
                    sumWeight += lp.weight
                    tempList.add(component)
                } else {
                    measureComponent(component, layoutWidthSpec, layoutHeightSpec)
                    height -= component.getMeasuredHeight()
                }
            }
            for (component in tempList) {
                val lp = component.getLayoutParams() as LayoutParams
                val childWidthSpec = getComponentSpec(layoutWidthSpec, lp.width)
                val childHeightSpec = MeasureSpec.makeMeasureSpec((height * lp.weight / sumWeight).toInt(), MeasureSpec.EXACTLY)
                component.measure(childWidthSpec, childHeightSpec)
            }
            tempList.clear()
        } else {
            measureAllComponents(this, layoutWidthSpec, layoutHeightSpec)
        }

        var maxWidth = 0
        var maxHeight = 0
        for (i in 0 until getComponentCount()) {
            val component = getComponent(i)
            if (component.getVisibility() == GONE) continue
            if (orientation == VERTICAL) {
                maxWidth = max(maxWidth, component.getMeasuredWidth())
                if (i != 0) maxHeight += interval
                maxHeight += component.getMeasuredHeight()
            } else if (orientation == HORIZONTAL) {
                maxHeight = max(maxHeight, component.getMeasuredHeight())
                if (i != 0) maxWidth += interval
                maxWidth += component.getMeasuredWidth()
            }
        }
        val paddings = getPaddings()
        maxWidth += paddings.left + paddings.right
        maxHeight += paddings.top + paddings.bottom
        setMeasuredSize(getDefaultSize(maxWidth, widthSpec), getDefaultSize(maxHeight, heightSpec))
    }

    override fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = getWidth()
        val height = getHeight()
        val paddings = getPaddings()
        if (orientation == VERTICAL) {
            var componentTop = paddings.top
            for (i in 0 until getComponentCount()) {
                val component = getComponent(i)
                if (component.getVisibility() == GONE) continue
                val measureWidth = component.getMeasuredWidth()
                val measureHeight = component.getMeasuredHeight()
                val lp = component.getLayoutParams() as LayoutParams
                val componentLeft = getDefaultBegin(width, measureWidth, paddings.left, paddings.right, Gravity.getPosition(lp.gravity, Gravity.HORIZONTAL))
                component.layout(componentLeft, componentTop, componentLeft + measureWidth, componentTop + measureHeight)
                componentTop += measureHeight + interval
            }
        } else if (orientation == HORIZONTAL) {
            var componentLeft = paddings.left
            for (i in 0 until getComponentCount()) {
                val component = getComponent(i)
                if (component.getVisibility() == GONE) continue
                val measureWidth = component.getMeasuredWidth()
                val measureHeight = component.getMeasuredHeight()
                val lp = component.getLayoutParams() as LayoutParams
                val componentTop = getDefaultBegin(height, measureHeight, paddings.top, paddings.bottom, Gravity.getPosition(lp.gravity, Gravity.VERTICAL))
                component.layout(componentLeft, componentTop, componentLeft + measureWidth, componentTop + measureHeight)
                componentLeft += measureWidth + interval
            }
        }
    }

    override fun checkLayoutParams(p: GLView.LayoutParams?): Boolean = p is LayoutParams

    override fun generateDefaultLayoutParams(): GLView.LayoutParams = LayoutParams(GLView.LayoutParams.WRAP_CONTENT, GLView.LayoutParams.WRAP_CONTENT)

    override fun generateLayoutParams(p: GLView.LayoutParams?): GLView.LayoutParams = if (p == null) generateDefaultLayoutParams() else LayoutParams(p)

    @IntDef(HORIZONTAL, VERTICAL)
    @Retention(AnnotationRetention.SOURCE)
    annotation class OrientationMode

    open class LayoutParams : GravityLayoutParams {
        @JvmField
        var weight = 0f

        constructor(source: GLView.LayoutParams) : super(source) {
            if (source is LayoutParams) weight = source.weight
        }

        constructor(width: Int, height: Int) : super(width, height)
    }

    companion object {
        const val HORIZONTAL = 0
        const val VERTICAL = 1
    }
}

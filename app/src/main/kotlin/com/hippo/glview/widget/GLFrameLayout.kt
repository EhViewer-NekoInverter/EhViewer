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

import com.hippo.glview.view.GLView
import com.hippo.glview.view.Gravity
import kotlin.math.max

open class GLFrameLayout : GLView() {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        var maxWidth = 0
        var maxHeight = 0
        for (i in 0 until getComponentCount()) {
            val component = getComponent(i)
            if (component.getVisibility() == GONE) continue
            measureComponent(component, widthSpec, heightSpec)
            maxWidth = max(maxWidth, component.getMeasuredWidth())
            maxHeight = max(maxHeight, component.getMeasuredHeight())
        }

        maxWidth = getDefaultSize(max(maxWidth, getSuggestedMinimumWidth()), widthSpec)
        maxHeight = getDefaultSize(max(maxHeight, getSuggestedMinimumHeight()), heightSpec)
        setMeasuredSize(maxWidth, maxHeight)

        if (MeasureSpec.getSize(widthSpec) != MeasureSpec.EXACTLY ||
            MeasureSpec.getSize(heightSpec) != MeasureSpec.EXACTLY
        ) {
            measureAllComponents(
                this,
                MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = getWidth()
        val height = getHeight()
        for (i in 0 until getComponentCount()) {
            val component = getComponent(i)
            if (component.getVisibility() == GONE) continue
            val measureWidth = component.getMeasuredWidth()
            val measureHeight = component.getMeasuredHeight()
            val gravity = (component.getLayoutParams() as GravityLayoutParams).gravity
            val componentLeft = when {
                Gravity.centerHorizontal(gravity) -> width / 2 - measureWidth / 2
                Gravity.right(gravity) -> width - measureWidth
                else -> 0
            }
            val componentTop = when {
                Gravity.centerVertical(gravity) -> height / 2 - measureHeight / 2
                Gravity.bottom(gravity) -> height - measureHeight
                else -> 0
            }
            component.layout(componentLeft, componentTop, componentLeft + measureWidth, componentTop + measureHeight)
        }
    }

    override fun checkLayoutParams(p: LayoutParams?): Boolean = p is GravityLayoutParams

    override fun generateDefaultLayoutParams(): LayoutParams = GravityLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = if (p == null) generateDefaultLayoutParams() else GravityLayoutParams(p)
}

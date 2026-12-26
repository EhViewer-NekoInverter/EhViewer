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

package com.hippo.glview.image

import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.view.GLView
import com.hippo.glview.view.Gravity
import kotlin.math.max

class GLImageMovableTextView : GLView() {
    private var indexes = IntArray(0)

    var textTexture: ImageMovableTextTexture? = null
        set(value) {
            if (field === value) return
            field = value
            updateIndexes()
            requestLayout()
        }

    var text = ""
        set(value) {
            if (field == value) return
            field = value
            updateIndexes()
            requestLayout()
        }

    var gravity = Gravity.NO_GRAVITY
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private fun updateIndexes() {
        indexes = textTexture?.takeIf { text.isNotEmpty() }?.getTextIndexes(text) ?: IntArray(0)
    }

    override val suggestedMinimumWidth: Int
        get() {
            val texture = textTexture ?: return super.suggestedMinimumWidth
            return max(texture.getTextWidth(indexes).toInt() + paddings.left + paddings.right, super.suggestedMinimumWidth)
        }

    override val suggestedMinimumHeight: Int
        get() {
            val texture = textTexture ?: return super.suggestedMinimumHeight
            return max(texture.textHeight.toInt() + paddings.top + paddings.bottom, super.suggestedMinimumHeight)
        }

    override fun onRender(canvas: GLCanvas) {
        val texture = textTexture ?: return
        val x = getDefaultBegin(
            width,
            texture.getTextWidth(indexes).toInt(),
            paddings.left,
            paddings.right,
            Gravity.getPosition(gravity, Gravity.HORIZONTAL),
        )
        val y = getDefaultBegin(
            height,
            texture.textHeight.toInt(),
            paddings.top,
            paddings.bottom,
            Gravity.getPosition(gravity, Gravity.VERTICAL),
        )
        texture.drawText(canvas, indexes, x, y)
    }
}

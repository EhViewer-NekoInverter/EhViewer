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

open class GLImageMovableTextView : GLView() {
    private var textTexture: ImageMovableTextTexture? = null
    private var text = ""
    private var indexes = IntArray(0)
    private var gravity = Gravity.NO_GRAVITY

    private fun generateIndexes() {
        val texture = textTexture
        indexes = if (texture == null || text.isEmpty()) IntArray(0) else texture.getTextIndexes(text)
    }

    open fun setTextTexture(textTexture: ImageMovableTextTexture?) {
        if (this.textTexture === textTexture) return
        this.textTexture = textTexture
        generateIndexes()
        requestLayout()
    }

    open fun setText(text: String?) {
        val newText = text ?: ""
        if (this.text == newText) return
        this.text = newText
        generateIndexes()
        requestLayout()
    }

    open fun setGravity(gravity: Int) {
        if (this.gravity != gravity) {
            this.gravity = gravity
            invalidate()
        }
    }

    override fun getSuggestedMinimumWidth(): Int {
        val texture = textTexture ?: return super.getSuggestedMinimumWidth()
        return max(texture.getTextWidth(indexes).toInt() + paddingsRect.left + paddingsRect.right, super.getSuggestedMinimumWidth())
    }

    override fun getSuggestedMinimumHeight(): Int {
        val texture = textTexture ?: return super.getSuggestedMinimumHeight()
        return max(texture.textHeight.toInt() + paddingsRect.top + paddingsRect.bottom, super.getSuggestedMinimumHeight())
    }

    override fun onRender(canvas: GLCanvas) {
        val texture = textTexture ?: return
        val paddings = getPaddings()
        val x = getDefaultBegin(
            getWidth(),
            texture.getTextWidth(indexes).toInt(),
            paddings.left,
            paddings.right,
            Gravity.getPosition(gravity, Gravity.HORIZONTAL),
        )
        val y = getDefaultBegin(
            getHeight(),
            texture.textHeight.toInt(),
            paddings.top,
            paddings.bottom,
            Gravity.getPosition(gravity, Gravity.VERTICAL),
        )
        texture.drawText(canvas, indexes, x, y)
    }
}

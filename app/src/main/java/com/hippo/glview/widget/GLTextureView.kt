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

import android.graphics.RectF
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.glrenderer.Texture
import com.hippo.glview.view.GLView

open class GLTextureView : GLView() {
    private val src = RectF()
    private val dst = RectF()
    private var texture: Texture? = null

    open fun getTexture(): Texture? = texture

    open fun setTexture(texture: Texture?) {
        this.texture = texture
        if (texture != null) {
            src.set(0f, 0f, texture.getWidth().toFloat(), texture.getHeight().toFloat())
        } else {
            src.setEmpty()
        }
        invalidate()
    }

    override fun getSuggestedMinimumWidth(): Int = texture?.let { it.getWidth() + mPaddings.width() } ?: super.getSuggestedMinimumWidth()

    override fun getSuggestedMinimumHeight(): Int = texture?.let { it.getHeight() + mPaddings.height() } ?: super.getSuggestedMinimumWidth()

    override fun onRender(canvas: GLCanvas) {
        val texture = texture ?: return
        if (src.isEmpty) return

        dst.set(
            mPaddings.left.toFloat(),
            mPaddings.top.toFloat(),
            (getWidth() - mPaddings.right).toFloat(),
            (getHeight() - mPaddings.bottom).toFloat(),
        )
        if (!dst.isEmpty) texture.draw(canvas, src, dst)
    }
}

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

class GLTextureView : GLView() {
    private val src = RectF()
    private val dst = RectF()
    var texture: Texture? = null
        set(value) {
            field = value
            if (value != null) {
                src.set(0f, 0f, value.width.toFloat(), value.height.toFloat())
            } else {
                src.setEmpty()
            }
            invalidate()
        }

    override val suggestedMinimumWidth: Int get() = texture?.let { it.width + paddings.width() } ?: super.suggestedMinimumWidth

    override val suggestedMinimumHeight: Int get() = texture?.let { it.height + paddings.height() } ?: super.suggestedMinimumHeight

    override fun onRender(canvas: GLCanvas) {
        val texture = texture ?: return
        if (src.isEmpty) return

        dst.set(
            paddings.left.toFloat(),
            paddings.top.toFloat(),
            (width - paddings.right).toFloat(),
            (height - paddings.bottom).toFloat(),
        )
        if (!dst.isEmpty) texture.draw(canvas, src, dst)
    }
}

/*
 * Copyright (C) 2010 The Android Open Source Project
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

package com.hippo.glview.glrenderer

import android.util.Log
import javax.microedition.khronos.opengles.GL11

open class RawTexture(width: Int, height: Int, private val opaque: Boolean) : BasicTexture() {
    private var flipped = false

    init {
        setSize(width, height)
    }

    override fun isOpaque(): Boolean = opaque

    override fun isFlippedVertically(): Boolean = flipped

    open fun setIsFlippedVertically(isFlipped: Boolean) {
        flipped = isFlipped
    }

    protected open fun prepare(canvas: GLCanvas) {
        textureId = canvas.getGLId().generateTexture()
        canvas.initializeTextureSize(this, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE)
        canvas.setTextureParameters(this)
        state = STATE_LOADED
        setAssociatedCanvas(canvas)
    }

    internal fun prepareForCanvas(canvas: GLCanvas) = prepare(canvas)

    override fun onBind(canvas: GLCanvas): Boolean {
        if (isLoaded()) return true
        Log.w("RawTexture", "lost the content due to context change")
        return false
    }

    override fun yield() {
        // There is no backup from which to reload this texture.
    }

    override fun getTarget(): Int = GL11.GL_TEXTURE_2D
}

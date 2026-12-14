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

package com.hippo.glview.glrenderer

import android.opengl.GLES20
import android.util.Log
import javax.microedition.khronos.opengles.GL11

abstract class NativeTexture : BasicTexture() {
    private var contentValid = true
    private var opaque = true

    open fun invalidateContent() {
        contentValid = false
    }

    protected abstract fun texImage(init: Boolean)

    private fun uploadToCanvas(canvas: GLCanvas) {
        mId = canvas.getGLId().generateTexture()
        canvas.setTextureParameters(this)
        GLES20.glBindTexture(getTarget(), mId)
        checkError()
        texImage(true)
        checkError()
        setAssociatedCanvas(canvas)
        mState = STATE_LOADED
        contentValid = true
    }

    open fun updateContent(canvas: GLCanvas) {
        if (!isLoaded()) {
            uploadToCanvas(canvas)
        } else if (!contentValid) {
            GLES20.glBindTexture(getTarget(), mId)
            checkError()
            texImage(false)
            checkError()
            contentValid = true
        }
    }

    open fun isContentValid(): Boolean = isLoaded() && contentValid

    override fun onBind(canvas: GLCanvas): Boolean {
        updateContent(canvas)
        return isContentValid()
    }

    override fun getTarget(): Int = GL11.GL_TEXTURE_2D

    override fun isOpaque(): Boolean = opaque

    open fun setOpaque(isOpaque: Boolean) {
        opaque = isOpaque
    }

    companion object {
        @JvmStatic
        fun checkError() {
            val error = GLES20.glGetError()
            if (error != 0) {
                Log.e("NativeTexture", "GL error: $error", Throwable())
            }
        }
    }
}

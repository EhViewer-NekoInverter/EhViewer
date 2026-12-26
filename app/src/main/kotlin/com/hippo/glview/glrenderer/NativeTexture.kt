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

/** A texture whose pixels are uploaded by [texImage], which runs on the GL thread. */
abstract class NativeTexture : BasicTexture() {
    private var contentValid = true
    override var isOpaque = true

    val isContentValid get() = isLoaded && contentValid

    fun invalidateContent() {
        contentValid = false
    }

    protected abstract fun texImage(init: Boolean)

    private fun uploadToCanvas(canvas: GLCanvas) {
        textureId = canvas.generateTexture()
        canvas.setTextureParameters(this)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLCanvas.checkError()
        texImage(true)
        GLCanvas.checkError()
        canvasRef = canvas
        state = STATE_LOADED
        contentValid = true
    }

    fun updateContent(canvas: GLCanvas) {
        if (!isLoaded) {
            uploadToCanvas(canvas)
        } else if (!contentValid) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLCanvas.checkError()
            texImage(false)
            GLCanvas.checkError()
            contentValid = true
        }
    }

    override fun onBind(canvas: GLCanvas): Boolean {
        updateContent(canvas)
        return isContentValid
    }
}

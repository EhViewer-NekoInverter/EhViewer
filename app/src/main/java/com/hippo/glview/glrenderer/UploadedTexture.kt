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

import android.graphics.Bitmap
import android.opengl.GLUtils
import javax.microedition.khronos.opengles.GL11

/** A texture whose content is supplied by a bitmap and uploaded to the GPU. */
abstract class UploadedTexture protected constructor(hasBorder: Boolean) : BasicTexture(null, 0, STATE_UNLOADED) {
    protected var bitmapValue: Bitmap? = null

    private var contentValid = true
    private var uploading = false
    private var opaque = true
    private var throttled = false
    private var border = 0

    init {
        if (hasBorder) {
            setBorder(true)
            border = 1
        }
    }

    protected constructor() : this(false)

    protected open fun setIsUploading(uploading: Boolean) {
        this.uploading = uploading
    }

    open fun isUploading(): Boolean = uploading

    protected open fun setThrottled(throttled: Boolean) {
        this.throttled = throttled
    }

    private fun getBitmap(): Bitmap? {
        if (bitmapValue == null) {
            bitmapValue = onGetBitmap()
            if (pixelWidth == UNSPECIFIED) {
                val bitmap = checkNotNull(bitmapValue)
                setSize(bitmap.width + border * 2, bitmap.height + border * 2)
            }
        }
        return bitmapValue
    }

    private fun freeBitmap() {
        val bitmap = bitmapValue ?: throw IllegalStateException("bitmap == null")
        onFreeBitmap(bitmap)
        bitmapValue = null
    }

    override fun getWidth(): Int {
        if (pixelWidth == UNSPECIFIED) getBitmap()
        return pixelWidth
    }

    override fun getHeight(): Int {
        if (pixelWidth == UNSPECIFIED) getBitmap()
        return pixelHeight
    }

    protected abstract fun onGetBitmap(): Bitmap?

    protected abstract fun onFreeBitmap(bitmap: Bitmap)

    open fun invalidateContent() {
        if (bitmapValue != null) freeBitmap()
        contentValid = false
        pixelWidth = UNSPECIFIED
        pixelHeight = UNSPECIFIED
    }

    open fun isContentValid(): Boolean = isLoaded() && contentValid

    open fun updateContent(canvas: GLCanvas) {
        if (!isLoaded()) {
            if (throttled && ++uploadedCount > UPLOAD_LIMIT) return
            uploadToCanvas(canvas)
        } else if (!contentValid) {
            val bitmap = getBitmap()
            val format = GLUtils.getInternalFormat(bitmap)
            val type = GLUtils.getType(bitmap)
            canvas.texSubImage2D(this, border, border, requireNotNull(bitmap), format, type)
            freeBitmap()
            contentValid = true
        }
    }

    private fun uploadToCanvas(canvas: GLCanvas) {
        val bitmap = getBitmap()
        if (bitmap == null) {
            state = STATE_ERROR
            throw RuntimeException("Texture load fail, no bitmap")
        }

        try {
            val bitmapWidth = bitmap.width
            val bitmapHeight = bitmap.height
            val textureWidth = getTextureWidth()
            val textureHeight = getTextureHeight()
            check(bitmapWidth <= textureWidth && bitmapHeight <= textureHeight) {
                "bWidth > texWidth || bHeight > texHeight"
            }

            textureId = canvas.getGLId().generateTexture()
            canvas.setTextureParameters(this)
            if (bitmapWidth == textureWidth && bitmapHeight == textureHeight) {
                canvas.initializeTexture(this, bitmap)
            } else {
                val format = GLUtils.getInternalFormat(bitmap)
                val type = GLUtils.getType(bitmap)
                val config = bitmap.config
                canvas.initializeTextureSize(this, format, type)
                canvas.texSubImage2D(this, border, border, bitmap, format, type)
                if (border > 0) {
                    canvas.texSubImage2D(this, 0, 0, getBorderLine(true, config, textureHeight), format, type)
                    canvas.texSubImage2D(this, 0, 0, getBorderLine(false, config, textureWidth), format, type)
                }
                if (border + bitmapWidth < textureWidth) {
                    canvas.texSubImage2D(this, border + bitmapWidth, 0, getBorderLine(true, config, textureHeight), format, type)
                }
                if (border + bitmapHeight < textureHeight) {
                    canvas.texSubImage2D(this, 0, border + bitmapHeight, getBorderLine(false, config, textureWidth), format, type)
                }
            }
        } finally {
            freeBitmap()
        }
        setAssociatedCanvas(canvas)
        state = STATE_LOADED
        contentValid = true
    }

    override fun onBind(canvas: GLCanvas): Boolean {
        updateContent(canvas)
        return isContentValid()
    }

    override fun getTarget(): Int = GL11.GL_TEXTURE_2D

    override fun isOpaque(): Boolean = opaque

    open fun setOpaque(isOpaque: Boolean) {
        opaque = isOpaque
    }

    override fun recycle() {
        super.recycle()
        if (bitmapValue != null) freeBitmap()
    }

    private data class BorderKey(val vertical: Boolean, val config: Bitmap.Config, val length: Int)

    companion object {
        private const val UPLOAD_LIMIT = 100
        private var uploadedCount = 0
        private val borderLines = HashMap<BorderKey, Bitmap>()

        private fun getBorderLine(vertical: Boolean, config: Bitmap.Config?, length: Int): Bitmap {
            val config = requireNotNull(config)
            val key = BorderKey(vertical, config, length)
            return borderLines.getOrPut(key) {
                if (vertical) Bitmap.createBitmap(1, length, config) else Bitmap.createBitmap(length, 1, config)
            }
        }

        fun resetUploadLimit() {
            uploadedCount = 0
        }

        fun uploadLimitReached(): Boolean = uploadedCount > UPLOAD_LIMIT
    }
}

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
import android.graphics.Canvas
import android.graphics.Color
import android.opengl.GLUtils
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import kotlin.math.ceil

/** A texture of text wrapped to a maximum width, rendered lazily when it is first drawn. */
class StringTexture private constructor(private val layout: StaticLayout) : BasicTexture() {
    override val isOpaque = false

    init {
        setSize(layout.width, layout.height)
    }

    override fun onBind(canvas: GLCanvas): Boolean {
        if (!isLoaded) upload(canvas)
        return isLoaded
    }

    private fun upload(canvas: GLCanvas) {
        val bitmap = createBitmap(pixelWidth, pixelHeight)
        try {
            layout.draw(Canvas(bitmap))
            textureId = canvas.generateTexture()
            canvas.setTextureParameters(this)
            if (pixelWidth == pixelTextureWidth && pixelHeight == pixelTextureHeight) {
                canvas.initializeTexture(this, bitmap)
            } else {
                val format = GLUtils.getInternalFormat(bitmap)
                val type = GLUtils.getType(bitmap)
                canvas.initializeTextureSize(this, format, type)
                canvas.texSubImage2D(this, 0, 0, bitmap, format, type)
                // Clear the texels next to the content so that linear filtering does not sample garbage
                val config = bitmap.config ?: Bitmap.Config.ARGB_8888
                if (pixelWidth < pixelTextureWidth) {
                    clearEdge(canvas, pixelWidth, 0, 1, pixelTextureHeight, config, format, type)
                }
                if (pixelHeight < pixelTextureHeight) {
                    clearEdge(canvas, 0, pixelHeight, pixelTextureWidth, 1, config, format, type)
                }
            }
        } finally {
            bitmap.recycle()
        }
        canvasRef = canvas
        state = STATE_LOADED
    }

    private fun clearEdge(canvas: GLCanvas, x: Int, y: Int, width: Int, height: Int, config: Bitmap.Config, format: Int, type: Int) {
        val edge = createBitmap(width, height, config)
        canvas.texSubImage2D(this, x, y, edge, format, type)
        edge.recycle()
    }

    companion object {
        private const val MAX_LINES = 20

        /** Wraps [text] to at most [maxWidth] pixels wide, and to at most [MAX_LINES] lines. */
        fun newInstance(text: String, textSize: Float, color: Int, maxWidth: Int): StringTexture {
            val paint = TextPaint().apply {
                this.textSize = textSize
                isAntiAlias = true
                this.color = color
                setShadowLayer(2f, 0f, 0f, Color.BLACK)
            }
            val width = ceil(Layout.getDesiredWidth(text, paint)).toInt().coerceIn(1, maxOf(maxWidth, 1))
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(MAX_LINES)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            return StringTexture(layout)
        }
    }
}

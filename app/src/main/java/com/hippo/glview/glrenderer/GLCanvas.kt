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
import android.graphics.Rect
import android.graphics.RectF
import java.nio.ByteBuffer
import java.nio.FloatBuffer

/** Canvas for drawing OpenGL textures and shapes. Rectangles exclude their right and bottom edges. */
interface GLCanvas {
    fun getGLId(): GLId

    /** Called by the root before drawing and whenever the surface size changes. */
    fun setSize(width: Int, height: Int)

    /** Clears the drawing buffer; intended for use by the root. */
    fun clearBuffer()

    fun clearBuffer(argb: FloatArray?)

    fun getAlpha(): Float

    fun setAlpha(alpha: Float)

    fun multiplyAlpha(alpha: Float)

    fun translate(x: Float, y: Float, z: Float)

    fun translate(x: Float, y: Float)

    fun scale(sx: Float, sy: Float, sz: Float)

    fun rotate(angle: Float, x: Float, y: Float, z: Float)

    fun multiplyMatrix(matrix: FloatArray, offset: Int)

    /** Saves matrix and alpha state until the matching [restore]. */
    fun save()

    /** Saves only the state selected by [saveFlags]. */
    fun save(saveFlags: Int)

    fun restore()

    fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: GLPaint)

    fun drawRect(x1: Float, y1: Float, x2: Float, y2: Float, paint: GLPaint)

    fun drawOval(cx: Float, cy: Float, radiusX: Float, radiusY: Float, paint: GLPaint)

    fun drawArc(cx: Float, cy: Float, radiusX: Float, radiusY: Float, sweepAngle: Float, paint: GLPaint)

    fun fillRect(x: Float, y: Float, width: Float, height: Float, color: Int)

    fun fillOval(cx: Float, cy: Float, radiusX: Float, radiusY: Float, color: Int)

    fun fillSector(cx: Float, cy: Float, radiusX: Float, radiusY: Float, sweepAngle: Float, color: Int)

    fun drawTexture(texture: BasicTexture, x: Int, y: Int, width: Int, height: Int)

    fun drawMesh(tex: BasicTexture, x: Int, y: Int, xyBuffer: Int, uvBuffer: Int, indexBuffer: Int, indexCount: Int)

    fun drawTexture(texture: BasicTexture, source: RectF, target: RectF)

    fun drawTexture(texture: BasicTexture, textureTransform: FloatArray, x: Int, y: Int, w: Int, h: Int)

    /** Draws a blend of the texture and color using the supplied ratio. */
    fun drawMixed(from: BasicTexture, toColor: Int, ratio: Float, x: Int, y: Int, w: Int, h: Int)

    fun drawMixed(from: BasicTexture, toColor: Int, ratio: Float, src: RectF, target: RectF)

    /** Releases a texture's canvas resources; called by the texture itself. */
    fun unloadTexture(texture: BasicTexture): Boolean

    fun deleteBuffer(bufferId: Int)

    /** Deletes queued textures and buffers on the GL thread. */
    fun deleteRecycledResources()

    fun dumpStatisticsAndClear()

    fun beginRenderTarget(texture: RawTexture?)

    fun endRenderTarget()

    /** Sets clamp-to-edge and linear filtering; the texture must already be bound. */
    fun setTextureParameters(texture: BasicTexture)

    fun initializeTextureSize(texture: BasicTexture, format: Int, type: Int)

    fun initializeTexture(texture: BasicTexture, bitmap: Bitmap)

    fun texSubImage2D(texture: BasicTexture, xOffset: Int, yOffset: Int, bitmap: Bitmap, format: Int, type: Int)

    fun uploadBuffer(buffer: FloatBuffer): Int

    fun uploadBuffer(buffer: ByteBuffer): Int

    fun recoverFromLightCycle()

    /** Transforms the two opposite corners; rotations other than 90-degree multiples are not handled specially. */
    fun getBounds(bounds: Rect, x: Int, y: Int, width: Int, height: Int)

    companion object {
        const val SAVE_FLAG_ALL = -1
        const val SAVE_FLAG_ALPHA = 0x01
        const val SAVE_FLAG_MATRIX = 0x02
    }
}

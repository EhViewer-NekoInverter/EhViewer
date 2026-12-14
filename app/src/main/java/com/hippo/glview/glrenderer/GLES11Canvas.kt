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
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.opengl.GLU
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.hippo.glview.glrenderer.GLCanvas.Companion.SAVE_FLAG_ALL
import com.hippo.glview.glrenderer.GLCanvas.Companion.SAVE_FLAG_ALPHA
import com.hippo.glview.glrenderer.GLCanvas.Companion.SAVE_FLAG_MATRIX
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.collect.IntList
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import javax.microedition.khronos.opengles.GL10
import javax.microedition.khronos.opengles.GL11
import javax.microedition.khronos.opengles.GL11Ext
import javax.microedition.khronos.opengles.GL11ExtensionPack

open class GLES11Canvas(private val gl: GL11) : GLCanvas {
    private val matrixValues = FloatArray(16)
    private val textureMatrixValues = FloatArray(16)
    private val mapPointsBuffer = FloatArray(4)
    private val textureColor = FloatArray(4)
    private val targetStack = ArrayList<RawTexture?>()
    private val restoreStack = ArrayList<ConfigState>()
    private val drawTextureSourceRect = RectF()
    private val drawTextureTargetRect = RectF()
    private val tempMatrix = FloatArray(32)
    private val unboundTextures = IntList()
    private val deleteBuffers = IntList()
    private val glState = GLState(gl, OPAQUE_ALPHA)
    private val boxCoords: Int
    private val frameBuffer = IntArray(1)
    private var countDrawLine = 0
    private var countFillRect = 0
    private var countDrawMesh = 0
    private var countTextureRect = 0
    private var countTextureOES = 0
    private var alpha = 0f
    private var recycledRestoreAction: ConfigState? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var targetTexture: RawTexture? = null

    init {
        val size = BOX_COORDINATES.size * Float.SIZE_BYTES
        val xyBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder()).asFloatBuffer()
        xyBuffer.put(BOX_COORDINATES, 0, BOX_COORDINATES.size).position(0)
        val name = IntArray(1)
        glId.glGenBuffers(1, name, 0)
        boxCoords = name[0]
        gl.glBindBuffer(GL11.GL_ARRAY_BUFFER, boxCoords)
        gl.glBufferData(GL11.GL_ARRAY_BUFFER, xyBuffer.capacity() * Float.SIZE_BYTES, xyBuffer, GL11.GL_STATIC_DRAW)
        gl.glVertexPointer(2, GL11.GL_FLOAT, 0, 0)
        gl.glTexCoordPointer(2, GL11.GL_FLOAT, 0, 0)
        gl.glClientActiveTexture(GL11.GL_TEXTURE1)
        gl.glTexCoordPointer(2, GL11.GL_FLOAT, 0, 0)
        gl.glClientActiveTexture(GL11.GL_TEXTURE0)
        gl.glEnableClientState(GL10.GL_TEXTURE_COORD_ARRAY)
    }

    override fun setSize(width: Int, height: Int) {
        if (targetTexture == null) {
            screenWidth = width
            screenHeight = height
        }
        alpha = 1f
        gl.glViewport(0, 0, width, height)
        gl.glMatrixMode(GL11.GL_PROJECTION)
        gl.glLoadIdentity()
        GLU.gluOrtho2D(gl, 0f, width.toFloat(), 0f, height.toFloat())
        gl.glMatrixMode(GL11.GL_MODELVIEW)
        gl.glLoadIdentity()
        Matrix.setIdentityM(matrixValues, 0)
        if (targetTexture == null) {
            Matrix.translateM(matrixValues, 0, 0f, height.toFloat(), 0f)
            Matrix.scaleM(matrixValues, 0, 1f, -1f, 1f)
        }
    }

    override fun getAlpha(): Float = alpha

    override fun setAlpha(alpha: Float) {
        this.alpha = alpha
    }

    override fun multiplyAlpha(alpha: Float) {
        this.alpha *= alpha
    }

    override fun drawRect(x1: Float, y1: Float, x2: Float, y2: Float, paint: GLPaint) {
        glState.setColorMode(paint.getColor(), alpha)
        glState.setLineWidth(paint.getLineWidth())
        saveTransform()
        translate(x1, y1)
        scale(x2, y2, 1f)
        gl.glLoadMatrixf(matrixValues, 0)
        gl.glDrawArrays(GL11.GL_LINE_LOOP, OFFSET_DRAW_RECT, COUNT_RECT_VERTEX)
        restoreTransform()
        countDrawLine++
    }

    override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: GLPaint) {
        glState.setColorMode(paint.getColor(), alpha)
        glState.setLineWidth(paint.getLineWidth())
        saveTransform()
        translate(x1, y1)
        scale(x2 - x1, y2 - y1, 1f)
        gl.glLoadMatrixf(matrixValues, 0)
        gl.glDrawArrays(GL11.GL_LINE_STRIP, OFFSET_DRAW_LINE, COUNT_LINE_VERTEX)
        restoreTransform()
        countDrawLine++
    }

    override fun drawOval(cx: Float, cy: Float, radiusX: Float, radiusY: Float, paint: GLPaint) {
        val halfLineWidth = paint.getLineWidth() / 2
        fillOval(cx, cy, radiusX + halfLineWidth, radiusY + halfLineWidth, paint.getColor())
        fillOval(cx, cy, radiusX - halfLineWidth, radiusY - halfLineWidth, paint.getBackgroundColor())
    }

    override fun drawArc(cx: Float, cy: Float, radiusX: Float, radiusY: Float, sweepAngle: Float, paint: GLPaint) {
        val halfLineWidth = paint.getLineWidth() / 2
        fillSector(cx, cy, radiusX + halfLineWidth, radiusY + halfLineWidth, sweepAngle, paint.getColor())
        fillOval(cx, cy, radiusX - halfLineWidth, radiusY - halfLineWidth, paint.getBackgroundColor())
    }

    override fun fillRect(x: Float, y: Float, width: Float, height: Float, color: Int) {
        glState.setColorMode(color, alpha)
        saveTransform()
        translate(x, y)
        scale(width, height, 1f)
        gl.glLoadMatrixf(matrixValues, 0)
        gl.glDrawArrays(GL11.GL_TRIANGLE_STRIP, OFFSET_FILL_RECT, COUNT_FILL_VERTEX)
        restoreTransform()
        countFillRect++
    }

    override fun fillOval(cx: Float, cy: Float, radiusX: Float, radiusY: Float, color: Int) {
        glState.setColorMode(color, alpha)
        saveTransform()
        translate(cx - radiusX, cy - radiusY)
        scale(radiusX * 2, radiusY * 2, 1f)
        gl.glLoadMatrixf(matrixValues, 0)
        gl.glDrawArrays(GL11.GL_TRIANGLE_FAN, OFFSET_FILL_CIRCLE, OFFSET_LAST - OFFSET_FILL_CIRCLE)
        restoreTransform()
        countFillRect++
    }

    override fun fillSector(cx: Float, cy: Float, radiusX: Float, radiusY: Float, sweepAngle: Float, color: Int) {
        val conjugateAngle = Math.abs(360 - MathUtils.positiveModulo(sweepAngle, 360f))
        val conjugateCount = Math.round(COUNT_CIRCLE_VERTEX * conjugateAngle / 360)
        if (conjugateCount == 0) {
            fillOval(cx, cy, radiusX, radiusY, color)
        } else if (conjugateCount < COUNT_CIRCLE_VERTEX) {
            glState.setColorMode(color, alpha)
            saveTransform()
            translate(cx - radiusX, cy - radiusY)
            scale(radiusX * 2, radiusY * 2, 1f)
            gl.glLoadMatrixf(matrixValues, 0)
            gl.glDrawArrays(GL11.GL_TRIANGLE_FAN, OFFSET_FILL_CIRCLE, OFFSET_LAST - OFFSET_FILL_CIRCLE - conjugateCount)
            restoreTransform()
            countFillRect++
        }
    }

    override fun translate(x: Float, y: Float, z: Float) {
        Matrix.translateM(matrixValues, 0, x, y, z)
    }

    override fun translate(x: Float, y: Float) {
        val m = matrixValues
        m[12] += m[0] * x + m[4] * y
        m[13] += m[1] * x + m[5] * y
        m[14] += m[2] * x + m[6] * y
        m[15] += m[3] * x + m[7] * y
    }

    override fun scale(sx: Float, sy: Float, sz: Float) {
        Matrix.scaleM(matrixValues, 0, sx, sy, sz)
    }

    override fun rotate(angle: Float, x: Float, y: Float, z: Float) {
        if (angle == 0f) return
        Matrix.setRotateM(tempMatrix, 0, angle, x, y, z)
        Matrix.multiplyMM(tempMatrix, 16, matrixValues, 0, tempMatrix, 0)
        System.arraycopy(tempMatrix, 16, matrixValues, 0, 16)
    }

    override fun multiplyMatrix(matrix: FloatArray, offset: Int) {
        Matrix.multiplyMM(tempMatrix, 0, matrixValues, 0, matrix, offset)
        System.arraycopy(tempMatrix, 0, matrixValues, 0, 16)
    }

    private fun textureRect(x: Float, y: Float, width: Float, height: Float) {
        saveTransform()
        translate(x, y)
        scale(width, height, 1f)
        gl.glLoadMatrixf(matrixValues, 0)
        gl.glDrawArrays(GL11.GL_TRIANGLE_STRIP, OFFSET_FILL_RECT, 4)
        restoreTransform()
        countTextureRect++
    }

    override fun drawMesh(tex: BasicTexture, x: Int, y: Int, xyBuffer: Int, uvBuffer: Int, indexBuffer: Int, indexCount: Int) {
        val alpha = alpha
        if (notBindTexture(tex)) return
        glState.setBlendEnabled(!tex.isOpaque() || alpha < OPAQUE_ALPHA)
        glState.setTextureAlpha(alpha)
        setTextureCoords(0f, 0f, 1f, 1f)
        saveTransform()
        translate(x.toFloat(), y.toFloat())
        gl.glLoadMatrixf(matrixValues, 0)
        gl.glBindBuffer(GL11.GL_ARRAY_BUFFER, xyBuffer)
        gl.glVertexPointer(2, GL11.GL_FLOAT, 0, 0)
        gl.glBindBuffer(GL11.GL_ARRAY_BUFFER, uvBuffer)
        gl.glTexCoordPointer(2, GL11.GL_FLOAT, 0, 0)
        gl.glBindBuffer(GL11.GL_ELEMENT_ARRAY_BUFFER, indexBuffer)
        gl.glDrawElements(GL11.GL_TRIANGLE_STRIP, indexCount, GL11.GL_UNSIGNED_BYTE, 0)
        gl.glBindBuffer(GL11.GL_ARRAY_BUFFER, boxCoords)
        gl.glVertexPointer(2, GL11.GL_FLOAT, 0, 0)
        gl.glTexCoordPointer(2, GL11.GL_FLOAT, 0, 0)
        restoreTransform()
        countDrawMesh++
    }

    private fun mapPoints(m: FloatArray, x1: Int, y1: Int, x2: Int, y2: Int): FloatArray {
        val r = mapPointsBuffer
        val x3 = m[0] * x1 + m[4] * y1 + m[12]
        val y3 = m[1] * x1 + m[5] * y1 + m[13]
        val w3 = m[3] * x1 + m[7] * y1 + m[15]
        r[0] = x3 / w3
        r[1] = y3 / w3
        val x4 = m[0] * x2 + m[4] * y2 + m[12]
        val y4 = m[1] * x2 + m[5] * y2 + m[13]
        val w4 = m[3] * x2 + m[7] * y2 + m[15]
        r[2] = x4 / w4
        r[3] = y4 / w4
        return r
    }

    private fun drawBoundTexture(texture: BasicTexture, x: Int, y: Int, width: Int, height: Int) {
        if (isMatrixRotatedOrFlipped(matrixValues)) {
            if (texture.hasBorder()) {
                setTextureCoords(
                    1f / texture.getTextureWidth(),
                    1f / texture.getTextureHeight(),
                    (texture.getWidth() - 1f) / texture.getTextureWidth(),
                    (texture.getHeight() - 1f) / texture.getTextureHeight(),
                )
            } else {
                setTextureCoords(0f, 0f, texture.getWidth().toFloat() / texture.getTextureWidth(), texture.getHeight().toFloat() / texture.getTextureHeight())
            }
            textureRect(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat())
        } else {
            val points = mapPoints(matrixValues, x, y + height, x + width, y)
            val mappedX = (points[0] + 0.5f).toInt()
            val mappedY = (points[1] + 0.5f).toInt()
            val mappedWidth = (points[2] + 0.5f).toInt() - mappedX
            val mappedHeight = (points[3] + 0.5f).toInt() - mappedY
            if (mappedWidth > 0 && mappedHeight > 0) {
                (gl as GL11Ext).glDrawTexiOES(mappedX, mappedY, 0, mappedWidth, mappedHeight)
                countTextureOES++
            }
        }
    }

    override fun drawTexture(texture: BasicTexture, x: Int, y: Int, width: Int, height: Int) {
        drawTexture(texture, x, y, width, height, alpha)
    }

    private fun drawTexture(texture: BasicTexture, x: Int, y: Int, width: Int, height: Int, alpha: Float) {
        if (width <= 0 || height <= 0) return
        glState.setBlendEnabled(!texture.isOpaque() || alpha < OPAQUE_ALPHA)
        if (notBindTexture(texture)) return
        glState.setTextureAlpha(alpha)
        drawBoundTexture(texture, x, y, width, height)
    }

    override fun drawTexture(texture: BasicTexture, source: RectF, target: RectF) {
        if (target.width() <= 0 || target.height() <= 0) return
        drawTextureSourceRect.set(source)
        drawTextureTargetRect.set(target)
        glState.setBlendEnabled(!texture.isOpaque() || alpha < OPAQUE_ALPHA)
        if (notBindTexture(texture)) return
        TextureCoordinates.convertCoordinate(drawTextureSourceRect, drawTextureTargetRect, texture)
        setTextureCoords(drawTextureSourceRect)
        glState.setTextureAlpha(alpha)
        textureRect(drawTextureTargetRect.left, drawTextureTargetRect.top, drawTextureTargetRect.width(), drawTextureTargetRect.height())
    }

    override fun drawTexture(texture: BasicTexture, textureTransform: FloatArray, x: Int, y: Int, w: Int, h: Int) {
        glState.setBlendEnabled(!texture.isOpaque() || alpha < OPAQUE_ALPHA)
        if (notBindTexture(texture)) return
        setTextureCoords(textureTransform)
        glState.setTextureAlpha(alpha)
        textureRect(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat())
    }

    override fun drawMixed(from: BasicTexture, toColor: Int, ratio: Float, x: Int, y: Int, w: Int, h: Int) {
        drawMixed(from, toColor, ratio, x, y, w, h, alpha)
    }

    private fun notBindTexture(texture: BasicTexture): Boolean {
        if (!texture.bindTo(this)) return true
        val target = texture.textureTarget()
        glState.setTextureTarget(target)
        gl.glBindTexture(target, texture.getId())
        return false
    }

    private fun setMixedColor(toColor: Int, ratio: Float, alpha: Float) {
        val combo = alpha * (1 - ratio)
        val scale = alpha * ratio / (1 - combo)
        val colorScale = scale * (toColor ushr 24) / (0xff * 0xff)
        textureColor[0] = ((toColor ushr 16) and 0xff) * colorScale
        textureColor[1] = ((toColor ushr 8) and 0xff) * colorScale
        textureColor[2] = (toColor and 0xff) * colorScale
        textureColor[3] = combo
        gl.glTexEnvfv(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_COLOR, textureColor, 0)
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_COMBINE_RGB, GL11.GL_INTERPOLATE.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_COMBINE_ALPHA, GL11.GL_INTERPOLATE.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_SRC1_RGB, GL11.GL_CONSTANT.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_OPERAND1_RGB, GL11.GL_SRC_COLOR.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_SRC1_ALPHA, GL11.GL_CONSTANT.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_OPERAND1_ALPHA, GL11.GL_SRC_ALPHA.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_SRC2_RGB, GL11.GL_CONSTANT.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_OPERAND2_RGB, GL11.GL_SRC_ALPHA.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_SRC2_ALPHA, GL11.GL_CONSTANT.toFloat())
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_OPERAND2_ALPHA, GL11.GL_SRC_ALPHA.toFloat())
    }

    override fun drawMixed(from: BasicTexture, toColor: Int, ratio: Float, src: RectF, target: RectF) {
        if (target.width() <= 0 || target.height() <= 0) return
        if (ratio <= 0.01f) {
            drawTexture(from, src, target)
            return
        } else if (ratio >= 1f) {
            fillRect(target.left, target.top, target.width(), target.height(), toColor)
            return
        }
        val alpha = alpha
        drawTextureSourceRect.set(src)
        drawTextureTargetRect.set(target)
        glState.setBlendEnabled(!from.isOpaque() || Color.alpha(toColor) != 255 || alpha < OPAQUE_ALPHA)
        if (notBindTexture(from)) return
        glState.setTexEnvMode(GL11.GL_COMBINE)
        setMixedColor(toColor, ratio, alpha)
        TextureCoordinates.convertCoordinate(drawTextureSourceRect, drawTextureTargetRect, from)
        setTextureCoords(drawTextureSourceRect)
        textureRect(drawTextureTargetRect.left, drawTextureTargetRect.top, drawTextureTargetRect.width(), drawTextureTargetRect.height())
        glState.setTexEnvMode(GL11.GL_REPLACE)
    }

    private fun drawMixed(from: BasicTexture, toColor: Int, ratio: Float, x: Int, y: Int, width: Int, height: Int, alpha: Float) {
        if (ratio <= 0.01f) {
            drawTexture(from, x, y, width, height, alpha)
            return
        } else if (ratio >= 1f) {
            fillRect(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(), toColor)
            return
        }
        glState.setBlendEnabled(!from.isOpaque() || Color.alpha(toColor) != 255 || alpha < OPAQUE_ALPHA)
        if (notBindTexture(from)) return
        glState.setTexEnvMode(GL11.GL_COMBINE)
        setMixedColor(toColor, ratio, alpha)
        drawBoundTexture(from, x, y, width, height)
        glState.setTexEnvMode(GL11.GL_REPLACE)
    }

    override fun clearBuffer(argb: FloatArray?) {
        if (argb != null && argb.size == 4) {
            gl.glClearColor(argb[1], argb[2], argb[3], argb[0])
        } else {
            gl.glClearColor(0f, 0f, 0f, 1f)
        }
        gl.glClear(GL10.GL_COLOR_BUFFER_BIT)
    }

    override fun clearBuffer() = clearBuffer(null)

    private fun setTextureCoords(source: RectF) = setTextureCoords(source.left, source.top, source.right, source.bottom)

    private fun setTextureCoords(left: Float, top: Float, right: Float, bottom: Float) {
        gl.glMatrixMode(GL11.GL_TEXTURE)
        textureMatrixValues[0] = right - left
        textureMatrixValues[5] = bottom - top
        textureMatrixValues[10] = 1f
        textureMatrixValues[12] = left
        textureMatrixValues[13] = top
        textureMatrixValues[15] = 1f
        gl.glLoadMatrixf(textureMatrixValues, 0)
        gl.glMatrixMode(GL11.GL_MODELVIEW)
    }

    private fun setTextureCoords(textureTransform: FloatArray) {
        gl.glMatrixMode(GL11.GL_TEXTURE)
        gl.glLoadMatrixf(textureTransform, 0)
        gl.glMatrixMode(GL11.GL_MODELVIEW)
    }

    override fun unloadTexture(texture: BasicTexture): Boolean = synchronized(unboundTextures) {
        if (!texture.isLoaded()) return false
        unboundTextures.add(texture.resourceId())
        true
    }

    override fun deleteBuffer(bufferId: Int) {
        synchronized(unboundTextures) { deleteBuffers.add(bufferId) }
    }

    override fun deleteRecycledResources() {
        synchronized(unboundTextures) {
            if (!unboundTextures.isEmpty()) {
                glId.glDeleteTextures(gl, unboundTextures.size, unboundTextures.getInternalArray(), 0)
                unboundTextures.clear()
            }
            if (!deleteBuffers.isEmpty()) {
                glId.glDeleteBuffers(gl, deleteBuffers.size, deleteBuffers.getInternalArray(), 0)
                deleteBuffers.clear()
            }
        }
    }

    override fun save() = save(SAVE_FLAG_ALL)

    override fun save(saveFlags: Int) {
        val config = obtainRestoreConfig()
        config.mAlpha = if (saveFlags and SAVE_FLAG_ALPHA != 0) alpha else -1f
        if (saveFlags and SAVE_FLAG_MATRIX != 0) {
            System.arraycopy(matrixValues, 0, config.mMatrix, 0, 16)
        } else {
            config.mMatrix[0] = Float.NEGATIVE_INFINITY
        }
        restoreStack.add(config)
    }

    override fun restore() {
        if (restoreStack.isEmpty()) throw IllegalStateException()
        val config = restoreStack.removeAt(restoreStack.lastIndex)
        config.restore(this, matrixValues)
        config.mNextFree = recycledRestoreAction
        recycledRestoreAction = config
    }

    private fun obtainRestoreConfig(): ConfigState {
        val result = recycledRestoreAction ?: return ConfigState()
        recycledRestoreAction = result.mNextFree
        return result
    }

    override fun dumpStatisticsAndClear() {
        val line = String.format(Locale.US, "MESH:%d, TEX_OES:%d, TEX_RECT:%d, FILL_RECT:%d, LINE:%d", countDrawMesh, countTextureRect, countTextureOES, countFillRect, countDrawLine)
        countDrawMesh = 0
        countTextureRect = 0
        countTextureOES = 0
        countFillRect = 0
        countDrawLine = 0
        Log.d(TAG, line)
    }

    private fun saveTransform() = System.arraycopy(matrixValues, 0, tempMatrix, 0, 16)

    private fun restoreTransform() = System.arraycopy(tempMatrix, 0, matrixValues, 0, 16)

    private fun setRenderTarget(texture: RawTexture?) {
        val gl11ep = gl as GL11ExtensionPack
        if (targetTexture == null && texture != null) {
            glId.glGenBuffers(1, frameBuffer, 0)
            gl11ep.glBindFramebufferOES(GL11ExtensionPack.GL_FRAMEBUFFER_OES, frameBuffer[0])
        }
        if (targetTexture != null && texture == null) {
            gl11ep.glBindFramebufferOES(GL11ExtensionPack.GL_FRAMEBUFFER_OES, 0)
            gl11ep.glDeleteFramebuffersOES(1, frameBuffer, 0)
        }
        targetTexture = texture
        if (texture == null) {
            setSize(screenWidth, screenHeight)
        } else {
            setSize(texture.getWidth(), texture.getHeight())
            if (!texture.isLoaded()) texture.prepareForCanvas(this)
            gl11ep.glFramebufferTexture2DOES(GL11ExtensionPack.GL_FRAMEBUFFER_OES, GL11ExtensionPack.GL_COLOR_ATTACHMENT0_OES, GL11.GL_TEXTURE_2D, texture.getId(), 0)
            checkFramebufferStatus(gl11ep)
        }
    }

    override fun endRenderTarget() {
        val texture = targetStack.removeAt(targetStack.lastIndex)
        setRenderTarget(texture)
        restore()
    }

    override fun beginRenderTarget(texture: RawTexture?) {
        save()
        targetStack.add(targetTexture)
        setRenderTarget(texture)
    }

    override fun setTextureParameters(texture: BasicTexture) {
        val width = texture.getWidth()
        val height = texture.getHeight()
        cropRect[0] = 0f
        cropRect[1] = height.toFloat()
        cropRect[2] = width.toFloat()
        cropRect[3] = (-height).toFloat()
        val target = texture.textureTarget()
        gl.glBindTexture(target, texture.getId())
        gl.glTexParameterfv(target, GL11Ext.GL_TEXTURE_CROP_RECT_OES, cropRect, 0)
        gl.glTexParameteri(target, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP_TO_EDGE)
        gl.glTexParameteri(target, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP_TO_EDGE)
        gl.glTexParameterf(target, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR.toFloat())
        gl.glTexParameterf(target, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR.toFloat())
    }

    override fun initializeTextureSize(texture: BasicTexture, format: Int, type: Int) {
        val target = texture.textureTarget()
        gl.glBindTexture(target, texture.getId())
        gl.glTexImage2D(target, 0, format, texture.getTextureWidth(), texture.getTextureHeight(), 0, format, type, null)
    }

    override fun initializeTexture(texture: BasicTexture, bitmap: Bitmap) {
        val target = texture.textureTarget()
        gl.glBindTexture(target, texture.getId())
        GLUtils.texImage2D(target, 0, bitmap, 0)
    }

    override fun texSubImage2D(texture: BasicTexture, xOffset: Int, yOffset: Int, bitmap: Bitmap, format: Int, type: Int) {
        val target = texture.textureTarget()
        gl.glBindTexture(target, texture.getId())
        GLUtils.texSubImage2D(target, 0, xOffset, yOffset, bitmap, format, type)
    }

    override fun uploadBuffer(buffer: FloatBuffer): Int = uploadBuffer(buffer, Float.SIZE_BYTES)

    override fun uploadBuffer(buffer: ByteBuffer): Int = uploadBuffer(buffer, 1)

    private fun uploadBuffer(buffer: Buffer, elementSize: Int): Int {
        val bufferIds = IntArray(1)
        glId.glGenBuffers(bufferIds.size, bufferIds, 0)
        val bufferId = bufferIds[0]
        gl.glBindBuffer(GL11.GL_ARRAY_BUFFER, bufferId)
        gl.glBufferData(GL11.GL_ARRAY_BUFFER, buffer.capacity() * elementSize, buffer, GL11.GL_STATIC_DRAW)
        return bufferId
    }

    override fun recoverFromLightCycle() = Unit

    override fun getBounds(bounds: Rect, x: Int, y: Int, width: Int, height: Int) = Unit

    override fun getGLId(): GLId = glId

    companion object {
        private const val TAG = "GLCanvasImp"
        private const val OPAQUE_ALPHA = 0.95f
        private const val COUNT_FILL_VERTEX = 4
        private const val COUNT_LINE_VERTEX = 2
        private const val COUNT_RECT_VERTEX = 4
        private const val COUNT_CIRCLE_VERTEX = 120
        private const val OFFSET_FILL_RECT = 0
        private const val OFFSET_DRAW_LINE = OFFSET_FILL_RECT + COUNT_FILL_VERTEX
        private const val OFFSET_DRAW_RECT = OFFSET_DRAW_LINE + COUNT_LINE_VERTEX
        private const val OFFSET_FILL_CIRCLE = OFFSET_DRAW_RECT + COUNT_RECT_VERTEX
        private const val OFFSET_DRAW_CIRCLE = OFFSET_FILL_CIRCLE + 1
        private const val OFFSET_LAST = OFFSET_DRAW_CIRCLE + COUNT_CIRCLE_VERTEX + 1
        private val BOX_COORDINATES = CanvasGeometry.createBoxCoordinates(COUNT_CIRCLE_VERTEX, OFFSET_DRAW_CIRCLE, OFFSET_LAST)
        private val cropRect = FloatArray(4)
        private val glId: GLId = GLES11IdImpl()

        private fun isMatrixRotatedOrFlipped(matrix: FloatArray): Boolean {
            val eps = 1e-5f
            return Math.abs(matrix[4]) > eps || Math.abs(matrix[1]) > eps || matrix[0] < -eps || matrix[5] > eps
        }

        private fun checkFramebufferStatus(gl: GL11ExtensionPack) {
            val status = gl.glCheckFramebufferStatusOES(GL11ExtensionPack.GL_FRAMEBUFFER_OES)
            if (status != GL11ExtensionPack.GL_FRAMEBUFFER_COMPLETE_OES) {
                val message = when (status) {
                    GL11ExtensionPack.GL_FRAMEBUFFER_INCOMPLETE_FORMATS_OES -> "FRAMEBUFFER_FORMATS"
                    GL11ExtensionPack.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT_OES -> "FRAMEBUFFER_ATTACHMENT"
                    GL11ExtensionPack.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT_OES -> "FRAMEBUFFER_MISSING_ATTACHMENT"
                    GL11ExtensionPack.GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER_OES -> "FRAMEBUFFER_DRAW_BUFFER"
                    GL11ExtensionPack.GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER_OES -> "FRAMEBUFFER_READ_BUFFER"
                    GL11ExtensionPack.GL_FRAMEBUFFER_UNSUPPORTED_OES -> "FRAMEBUFFER_UNSUPPORTED"
                    GL11ExtensionPack.GL_FRAMEBUFFER_INCOMPLETE_DIMENSIONS_OES -> "FRAMEBUFFER_INCOMPLETE_DIMENSIONS"
                    else -> ""
                }
                throw RuntimeException(message + ":" + Integer.toHexString(status))
            }
        }
    }
}

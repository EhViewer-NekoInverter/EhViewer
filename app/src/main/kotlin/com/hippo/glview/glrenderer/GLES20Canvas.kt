/*
 * Copyright (C) 2012 The Android Open Source Project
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
import android.opengl.GLES20 as G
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

open class GLES20Canvas : GLCanvas {
    private val saveFlags = IntList()
    private val projectionMatrix = FloatArray(MATRIX_SIZE)
    private val drawProgram: Int
    private val textureProgram: Int
    private val meshProgram: Int
    private val boxCoordinates: Int
    private val unboundTextures = IntList()
    private val deleteBuffers = IntList()
    private val frameBuffer = IntArray(1)
    private val targetTextures = ArrayList<RawTexture?>()
    private val tempMatrix = FloatArray(32)
    private val tempColor = FloatArray(4)
    private val tempSourceRect = RectF()
    private val tempTargetRect = RectF()
    private val tempTextureMatrix = FloatArray(MATRIX_SIZE)
    private val tempIntArray = IntArray(1)
    private val drawParameters = arrayOf(
        AttributeShaderParameter(POSITION_ATTRIBUTE),
        UniformShaderParameter(MATRIX_UNIFORM),
        UniformShaderParameter(COLOR_UNIFORM),
    )
    private val textureParameters = arrayOf(
        AttributeShaderParameter(POSITION_ATTRIBUTE),
        UniformShaderParameter(MATRIX_UNIFORM),
        UniformShaderParameter(TEXTURE_MATRIX_UNIFORM),
        UniformShaderParameter(TEXTURE_SAMPLER_UNIFORM),
        UniformShaderParameter(ALPHA_UNIFORM),
    )
    private val meshParameters = arrayOf(
        AttributeShaderParameter(POSITION_ATTRIBUTE),
        UniformShaderParameter(MATRIX_UNIFORM),
        AttributeShaderParameter(TEXTURE_COORD_ATTRIBUTE),
        UniformShaderParameter(TEXTURE_SAMPLER_UNIFORM),
        UniformShaderParameter(ALPHA_UNIFORM),
    )
    private var matrices = FloatArray(INITIAL_RESTORE_STATE_SIZE * MATRIX_SIZE)
    private var alphas = FloatArray(INITIAL_RESTORE_STATE_SIZE)
    private var currentAlphaIndex = 0
    private var currentMatrixIndex = 0
    private var width = 0
    private var height = 0
    private var screenWidth = 0
    private var screenHeight = 0
    private var countDrawMesh = 0
    private var countTextureRect = 0
    private var countFillRect = 0
    private var countDrawLine = 0

    init {
        Matrix.setIdentityM(tempTextureMatrix, 0)
        Matrix.setIdentityM(matrices, currentMatrixIndex)
        alphas[currentAlphaIndex] = 1f
        targetTextures.add(null)
        val boxBuffer = ByteBuffer.allocateDirect(BOX_COORDINATES.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        boxBuffer.put(BOX_COORDINATES, 0, BOX_COORDINATES.size).position(0)
        boxCoordinates = uploadBuffer(boxBuffer)
        val drawVertexShader = loadShader(G.GL_VERTEX_SHADER, DRAW_VERTEX_SHADER)
        val textureVertexShader = loadShader(G.GL_VERTEX_SHADER, TEXTURE_VERTEX_SHADER)
        val meshVertexShader = loadShader(G.GL_VERTEX_SHADER, MESH_VERTEX_SHADER)
        val drawFragmentShader = loadShader(G.GL_FRAGMENT_SHADER, DRAW_FRAGMENT_SHADER)
        val textureFragmentShader = loadShader(G.GL_FRAGMENT_SHADER, TEXTURE_FRAGMENT_SHADER)
        drawProgram = assembleProgram(drawVertexShader, drawFragmentShader, drawParameters)
        textureProgram = assembleProgram(textureVertexShader, textureFragmentShader, textureParameters)
        meshProgram = assembleProgram(meshVertexShader, textureFragmentShader, meshParameters)
        G.glBlendFunc(G.GL_ONE, G.GL_ONE_MINUS_SRC_ALPHA)
        checkError()
    }

    private fun assembleProgram(vertexShader: Int, fragmentShader: Int, params: Array<ShaderParameter>): Int {
        var program = G.glCreateProgram()
        checkError()
        if (program == 0) throw RuntimeException("Cannot create GL program: " + G.glGetError())
        G.glAttachShader(program, vertexShader)
        checkError()
        G.glAttachShader(program, fragmentShader)
        checkError()
        G.glLinkProgram(program)
        checkError()
        G.glGetProgramiv(program, G.GL_LINK_STATUS, tempIntArray, 0)
        if (tempIntArray[0] != G.GL_TRUE) {
            Log.e(TAG, "Could not link program: ")
            Log.e(TAG, G.glGetProgramInfoLog(program))
            G.glDeleteProgram(program)
            program = 0
        }
        for (param in params) param.loadHandle(program)
        return program
    }

    override fun setSize(width: Int, height: Int) {
        this.width = width
        this.height = height
        G.glViewport(0, 0, width, height)
        checkError()
        Matrix.setIdentityM(matrices, currentMatrixIndex)
        Matrix.orthoM(projectionMatrix, 0, 0f, width.toFloat(), 0f, height.toFloat(), -1f, 1f)
        if (getTargetTexture() == null) {
            screenWidth = width
            screenHeight = height
            Matrix.translateM(matrices, currentMatrixIndex, 0f, height.toFloat(), 0f)
            Matrix.scaleM(matrices, currentMatrixIndex, 1f, -1f, 1f)
        }
    }

    override fun clearBuffer() {
        G.glClearColor(0f, 0f, 0f, 1f)
        checkError()
        G.glClear(G.GL_COLOR_BUFFER_BIT)
        checkError()
    }

    override fun clearBuffer(argb: FloatArray?) {
        val color = requireNotNull(argb)
        G.glClearColor(color[1], color[2], color[3], color[0])
        checkError()
        G.glClear(G.GL_COLOR_BUFFER_BIT)
        checkError()
    }

    override fun getAlpha(): Float = alphas[currentAlphaIndex]

    override fun setAlpha(alpha: Float) {
        alphas[currentAlphaIndex] = alpha
    }

    override fun multiplyAlpha(alpha: Float) = setAlpha(getAlpha() * alpha)

    override fun translate(x: Float, y: Float, z: Float) = Matrix.translateM(matrices, currentMatrixIndex, x, y, z)

    override fun translate(x: Float, y: Float) {
        val i = currentMatrixIndex
        matrices[i + 12] += matrices[i] * x + matrices[i + 4] * y
        matrices[i + 13] += matrices[i + 1] * x + matrices[i + 5] * y
        matrices[i + 14] += matrices[i + 2] * x + matrices[i + 6] * y
        matrices[i + 15] += matrices[i + 3] * x + matrices[i + 7] * y
    }

    override fun scale(sx: Float, sy: Float, sz: Float) = Matrix.scaleM(matrices, currentMatrixIndex, sx, sy, sz)

    override fun rotate(angle: Float, x: Float, y: Float, z: Float) {
        if (angle == 0f) return
        Matrix.setRotateM(tempMatrix, 0, angle, x, y, z)
        Matrix.multiplyMM(tempMatrix, MATRIX_SIZE, matrices, currentMatrixIndex, tempMatrix, 0)
        System.arraycopy(tempMatrix, MATRIX_SIZE, matrices, currentMatrixIndex, MATRIX_SIZE)
    }

    override fun multiplyMatrix(matrix: FloatArray, offset: Int) {
        Matrix.multiplyMM(tempMatrix, 0, matrices, currentMatrixIndex, matrix, offset)
        System.arraycopy(tempMatrix, 0, matrices, currentMatrixIndex, MATRIX_SIZE)
    }

    override fun save() = save(SAVE_FLAG_ALL)

    override fun save(saveFlags: Int) {
        if (saveFlags and SAVE_FLAG_ALPHA == SAVE_FLAG_ALPHA) {
            val currentAlpha = getAlpha()
            currentAlphaIndex++
            if (alphas.size <= currentAlphaIndex) alphas = alphas.copyOf(alphas.size * 2)
            alphas[currentAlphaIndex] = currentAlpha
        }
        if (saveFlags and SAVE_FLAG_MATRIX == SAVE_FLAG_MATRIX) {
            val currentIndex = currentMatrixIndex
            currentMatrixIndex += MATRIX_SIZE
            if (matrices.size <= currentMatrixIndex) matrices = matrices.copyOf(matrices.size * 2)
            System.arraycopy(matrices, currentIndex, matrices, currentMatrixIndex, MATRIX_SIZE)
        }
        this.saveFlags.add(saveFlags)
    }

    override fun restore() {
        val flags = saveFlags.removeAt(saveFlags.size - 1)
        if (flags and SAVE_FLAG_ALPHA == SAVE_FLAG_ALPHA) currentAlphaIndex--
        if (flags and SAVE_FLAG_MATRIX == SAVE_FLAG_MATRIX) currentMatrixIndex -= MATRIX_SIZE
    }

    override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: GLPaint) {
        draw(G.GL_LINE_STRIP, OFFSET_DRAW_LINE, COUNT_LINE_VERTEX, x1, y1, x2 - x1, y2 - y1, paint.getColor(), paint.getLineWidth())
        countDrawLine++
    }

    override fun drawRect(x1: Float, y1: Float, x2: Float, y2: Float, paint: GLPaint) {
        draw(G.GL_LINE_LOOP, OFFSET_DRAW_RECT, COUNT_RECT_VERTEX, x1, y1, x2, y2, paint.getColor(), paint.getLineWidth())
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

    private fun draw(type: Int, offset: Int, count: Int, x: Float, y: Float, width: Float, height: Float, color: Int, lineWidth: Float) {
        prepareDraw(offset, color, lineWidth)
        draw(drawParameters, type, count, x, y, width, height)
    }

    private fun prepareDraw(offset: Int, color: Int, lineWidth: Float) {
        G.glUseProgram(drawProgram)
        checkError()
        if (lineWidth > 0) {
            G.glLineWidth(lineWidth)
            checkError()
        }
        val colorArray = getColor(color)
        val blendingEnabled = colorArray[3] < 1f
        enableBlending(blendingEnabled)
        if (blendingEnabled) {
            G.glBlendColor(colorArray[0], colorArray[1], colorArray[2], colorArray[3])
            checkError()
        }
        G.glUniform4fv(drawParameters[INDEX_COLOR].handle, 1, colorArray, 0)
        setPosition(drawParameters, offset)
        checkError()
    }

    private fun getColor(color: Int): FloatArray {
        val alpha = ((color ushr 24) and 0xff) / 255f * getAlpha()
        tempColor[0] = ((color ushr 16) and 0xff) / 255f * alpha
        tempColor[1] = ((color ushr 8) and 0xff) / 255f * alpha
        tempColor[2] = (color and 0xff) / 255f * alpha
        tempColor[3] = alpha
        return tempColor
    }

    private fun enableBlending(enabled: Boolean) {
        if (enabled) G.glEnable(G.GL_BLEND) else G.glDisable(G.GL_BLEND)
        checkError()
    }

    private fun setPosition(params: Array<ShaderParameter>, offset: Int) {
        G.glBindBuffer(G.GL_ARRAY_BUFFER, boxCoordinates)
        checkError()
        G.glVertexAttribPointer(params[INDEX_POSITION].handle, COORDS_PER_VERTEX, G.GL_FLOAT, false, VERTEX_STRIDE, offset * VERTEX_STRIDE)
        checkError()
        G.glBindBuffer(G.GL_ARRAY_BUFFER, 0)
        checkError()
    }

    private fun draw(params: Array<ShaderParameter>, type: Int, count: Int, x: Float, y: Float, width: Float, height: Float) {
        setMatrix(params, x, y, width, height)
        val positionHandle = params[INDEX_POSITION].handle
        G.glEnableVertexAttribArray(positionHandle)
        checkError()
        G.glDrawArrays(type, 0, count)
        checkError()
        G.glDisableVertexAttribArray(positionHandle)
        checkError()
    }

    private fun setMatrix(params: Array<ShaderParameter>, x: Float, y: Float, width: Float, height: Float) {
        Matrix.translateM(tempMatrix, 0, matrices, currentMatrixIndex, x, y, 0f)
        Matrix.scaleM(tempMatrix, 0, width, height, 1f)
        Matrix.multiplyMM(tempMatrix, MATRIX_SIZE, projectionMatrix, 0, tempMatrix, 0)
        G.glUniformMatrix4fv(params[INDEX_MATRIX].handle, 1, false, tempMatrix, MATRIX_SIZE)
        checkError()
    }

    override fun fillRect(x: Float, y: Float, width: Float, height: Float, color: Int) {
        draw(G.GL_TRIANGLE_STRIP, OFFSET_FILL_RECT, COUNT_FILL_VERTEX, x, y, width, height, color, 0f)
        countFillRect++
    }

    override fun fillOval(cx: Float, cy: Float, radiusX: Float, radiusY: Float, color: Int) {
        draw(G.GL_TRIANGLE_FAN, OFFSET_FILL_CIRCLE, OFFSET_LAST - OFFSET_FILL_CIRCLE, cx - radiusX, cy - radiusY, radiusX * 2, radiusY * 2, color, 0f)
        countFillRect++
    }

    override fun fillSector(cx: Float, cy: Float, radiusX: Float, radiusY: Float, sweepAngle: Float, color: Int) {
        val conjugateAngle = Math.abs(360 - MathUtils.positiveModulo(sweepAngle, 360f))
        val conjugateCount = Math.round(COUNT_CIRCLE_VERTEX * conjugateAngle / 360)
        if (conjugateCount == 0) {
            fillOval(cx, cy, radiusX, radiusY, color)
        } else if (conjugateCount < COUNT_CIRCLE_VERTEX) {
            draw(G.GL_TRIANGLE_FAN, OFFSET_FILL_CIRCLE, OFFSET_LAST - OFFSET_FILL_CIRCLE - conjugateCount, cx - radiusX, cy - radiusY, radiusX * 2, radiusY * 2, color, 0f)
            countFillRect++
        }
    }

    override fun drawTexture(texture: BasicTexture, x: Int, y: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        copyTextureCoordinates(texture, tempSourceRect)
        tempTargetRect.set(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
        TextureCoordinates.convertCoordinate(tempSourceRect, tempTargetRect, texture)
        drawTextureRect(texture, tempSourceRect, tempTargetRect)
    }

    override fun drawTexture(texture: BasicTexture, source: RectF, target: RectF) {
        if (target.width() <= 0 || target.height() <= 0) return
        tempSourceRect.set(source)
        tempTargetRect.set(target)
        TextureCoordinates.convertCoordinate(tempSourceRect, tempTargetRect, texture)
        drawTextureRect(texture, tempSourceRect, tempTargetRect)
    }

    override fun drawTexture(texture: BasicTexture, textureTransform: FloatArray, x: Int, y: Int, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        tempTargetRect.set(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        drawTextureRect(texture, textureTransform, tempTargetRect)
    }

    private fun drawTextureRect(texture: BasicTexture, source: RectF, target: RectF) {
        tempTextureMatrix[0] = source.width()
        tempTextureMatrix[5] = source.height()
        tempTextureMatrix[12] = source.left
        tempTextureMatrix[13] = source.top
        drawTextureRect(texture, tempTextureMatrix, target)
    }

    private fun drawTextureRect(texture: BasicTexture, textureMatrix: FloatArray, target: RectF) {
        val params = textureParameters
        prepareTexture(texture, textureProgram, params)
        setPosition(params, OFFSET_FILL_RECT)
        G.glUniformMatrix4fv(params[INDEX_TEXTURE_MATRIX].handle, 1, false, textureMatrix, 0)
        checkError()
        if (texture.isFlippedVertically()) {
            save(SAVE_FLAG_MATRIX)
            translate(0f, target.centerY())
            scale(1f, -1f, 1f)
            translate(0f, -target.centerY())
        }
        draw(params, G.GL_TRIANGLE_STRIP, COUNT_FILL_VERTEX, target.left, target.top, target.width(), target.height())
        if (texture.isFlippedVertically()) restore()
        countTextureRect++
    }

    private fun prepareTexture(texture: BasicTexture, program: Int, params: Array<ShaderParameter>) {
        G.glUseProgram(program)
        checkError()
        enableBlending(!texture.isOpaque() || getAlpha() < OPAQUE_ALPHA)
        G.glActiveTexture(G.GL_TEXTURE0)
        checkError()
        texture.bindTo(this)
        G.glBindTexture(texture.textureTarget(), texture.getId())
        checkError()
        G.glUniform1i(params[INDEX_TEXTURE_SAMPLER].handle, 0)
        checkError()
        G.glUniform1f(params[INDEX_ALPHA].handle, getAlpha())
        checkError()
    }

    override fun drawMesh(tex: BasicTexture, x: Int, y: Int, xyBuffer: Int, uvBuffer: Int, indexBuffer: Int, indexCount: Int) {
        prepareTexture(tex, meshProgram, meshParameters)
        G.glBindBuffer(G.GL_ELEMENT_ARRAY_BUFFER, indexBuffer)
        checkError()
        G.glBindBuffer(G.GL_ARRAY_BUFFER, xyBuffer)
        checkError()
        val positionHandle = meshParameters[INDEX_POSITION].handle
        G.glVertexAttribPointer(positionHandle, COORDS_PER_VERTEX, G.GL_FLOAT, false, VERTEX_STRIDE, 0)
        checkError()
        G.glBindBuffer(G.GL_ARRAY_BUFFER, uvBuffer)
        checkError()
        val texCoordHandle = meshParameters[INDEX_TEXTURE_COORD].handle
        G.glVertexAttribPointer(texCoordHandle, COORDS_PER_VERTEX, G.GL_FLOAT, false, VERTEX_STRIDE, 0)
        checkError()
        G.glBindBuffer(G.GL_ARRAY_BUFFER, 0)
        checkError()
        G.glEnableVertexAttribArray(positionHandle)
        checkError()
        G.glEnableVertexAttribArray(texCoordHandle)
        checkError()
        setMatrix(meshParameters, x.toFloat(), y.toFloat(), 1f, 1f)
        G.glDrawElements(G.GL_TRIANGLE_STRIP, indexCount, G.GL_UNSIGNED_BYTE, 0)
        checkError()
        G.glDisableVertexAttribArray(positionHandle)
        checkError()
        G.glDisableVertexAttribArray(texCoordHandle)
        checkError()
        G.glBindBuffer(G.GL_ELEMENT_ARRAY_BUFFER, 0)
        checkError()
        countDrawMesh++
    }

    override fun drawMixed(from: BasicTexture, toColor: Int, ratio: Float, x: Int, y: Int, w: Int, h: Int) {
        copyTextureCoordinates(from, tempSourceRect)
        tempTargetRect.set(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        drawMixed(from, toColor, ratio, tempSourceRect, tempTargetRect)
    }

    override fun drawMixed(from: BasicTexture, toColor: Int, ratio: Float, src: RectF, target: RectF) {
        if (target.width() <= 0 || target.height() <= 0) return
        save(SAVE_FLAG_ALPHA)
        val currentAlpha = getAlpha()
        val cappedRatio = Math.min(1f, Math.max(0f, ratio))
        setAlpha((1f - cappedRatio) * currentAlpha)
        drawTexture(from, src, target)
        if (Color.alpha(toColor) != 0) {
            setAlpha(cappedRatio * currentAlpha)
            fillRect(target.left, target.top, target.width(), target.height(), toColor)
        }
        restore()
    }

    override fun unloadTexture(texture: BasicTexture): Boolean {
        val unload = texture.isLoaded()
        if (unload) synchronized(unboundTextures) { unboundTextures.add(texture.getId()) }
        return unload
    }

    override fun deleteBuffer(bufferId: Int) {
        synchronized(unboundTextures) { deleteBuffers.add(bufferId) }
    }

    override fun deleteRecycledResources() {
        synchronized(unboundTextures) {
            if (!unboundTextures.isEmpty()) {
                glId.glDeleteTextures(null, unboundTextures.size, unboundTextures.internalArray, 0)
                unboundTextures.clear()
            }
            if (!deleteBuffers.isEmpty()) {
                glId.glDeleteBuffers(null, deleteBuffers.size, deleteBuffers.internalArray, 0)
                deleteBuffers.clear()
            }
        }
    }

    override fun dumpStatisticsAndClear() {
        val line = String.format(Locale.US, "MESH:%d, TEX_RECT:%d, FILL_RECT:%d, LINE:%d", countDrawMesh, countTextureRect, countFillRect, countDrawLine)
        countDrawMesh = 0
        countTextureRect = 0
        countFillRect = 0
        countDrawLine = 0
        Log.d(TAG, line)
    }

    override fun endRenderTarget() {
        val oldTexture = targetTextures.removeAt(targetTextures.lastIndex)
        val texture = getTargetTexture()
        setRenderTarget(oldTexture, texture)
        restore()
    }

    override fun beginRenderTarget(texture: RawTexture?) {
        save()
        val oldTexture = getTargetTexture()
        targetTextures.add(texture)
        setRenderTarget(oldTexture, texture)
    }

    private fun getTargetTexture(): RawTexture? = targetTextures[targetTextures.lastIndex]

    private fun setRenderTarget(oldTexture: BasicTexture?, texture: RawTexture?) {
        if (oldTexture == null && texture != null) {
            G.glGenFramebuffers(1, frameBuffer, 0)
            checkError()
            G.glBindFramebuffer(G.GL_FRAMEBUFFER, frameBuffer[0])
            checkError()
        } else if (oldTexture != null && texture == null) {
            G.glBindFramebuffer(G.GL_FRAMEBUFFER, 0)
            checkError()
            G.glDeleteFramebuffers(1, frameBuffer, 0)
            checkError()
        }
        if (texture == null) {
            setSize(screenWidth, screenHeight)
        } else {
            setSize(texture.getWidth(), texture.getHeight())
            if (!texture.isLoaded()) texture.prepareForCanvas(this)
            G.glFramebufferTexture2D(G.GL_FRAMEBUFFER, G.GL_COLOR_ATTACHMENT0, texture.textureTarget(), texture.getId(), 0)
            checkError()
            checkFramebufferStatus()
        }
    }

    override fun setTextureParameters(texture: BasicTexture) {
        val target = texture.textureTarget()
        G.glBindTexture(target, texture.getId())
        checkError()
        G.glTexParameteri(target, G.GL_TEXTURE_WRAP_S, G.GL_CLAMP_TO_EDGE)
        G.glTexParameteri(target, G.GL_TEXTURE_WRAP_T, G.GL_CLAMP_TO_EDGE)
        G.glTexParameterf(target, G.GL_TEXTURE_MIN_FILTER, G.GL_LINEAR.toFloat())
        G.glTexParameterf(target, G.GL_TEXTURE_MAG_FILTER, G.GL_LINEAR.toFloat())
    }

    override fun initializeTextureSize(texture: BasicTexture, format: Int, type: Int) {
        val target = texture.textureTarget()
        G.glBindTexture(target, texture.getId())
        checkError()
        G.glTexImage2D(target, 0, format, texture.getTextureWidth(), texture.getTextureHeight(), 0, format, type, null)
    }

    override fun initializeTexture(texture: BasicTexture, bitmap: Bitmap) {
        val target = texture.textureTarget()
        G.glBindTexture(target, texture.getId())
        checkError()
        GLUtils.texImage2D(target, 0, bitmap, 0)
    }

    override fun texSubImage2D(texture: BasicTexture, xOffset: Int, yOffset: Int, bitmap: Bitmap, format: Int, type: Int) {
        val target = texture.textureTarget()
        G.glBindTexture(target, texture.getId())
        checkError()
        GLUtils.texSubImage2D(target, 0, xOffset, yOffset, bitmap, format, type)
    }

    override fun uploadBuffer(buffer: FloatBuffer): Int = uploadBuffer(buffer, Float.SIZE_BYTES)

    override fun uploadBuffer(buffer: ByteBuffer): Int = uploadBuffer(buffer, 1)

    private fun uploadBuffer(buffer: Buffer, elementSize: Int): Int {
        glId.glGenBuffers(1, tempIntArray, 0)
        checkError()
        val bufferId = tempIntArray[0]
        G.glBindBuffer(G.GL_ARRAY_BUFFER, bufferId)
        checkError()
        G.glBufferData(G.GL_ARRAY_BUFFER, buffer.capacity() * elementSize, buffer, G.GL_STATIC_DRAW)
        checkError()
        return bufferId
    }

    override fun recoverFromLightCycle() {
        G.glViewport(0, 0, width, height)
        G.glDisable(G.GL_DEPTH_TEST)
        G.glBlendFunc(G.GL_ONE, G.GL_ONE_MINUS_SRC_ALPHA)
        checkError()
    }

    override fun getBounds(bounds: Rect, x: Int, y: Int, width: Int, height: Int) {
        Matrix.translateM(tempMatrix, 0, matrices, currentMatrixIndex, x.toFloat(), y.toFloat(), 0f)
        Matrix.scaleM(tempMatrix, 0, width.toFloat(), height.toFloat(), 1f)
        Matrix.multiplyMV(tempMatrix, MATRIX_SIZE, tempMatrix, 0, BOUNDS_COORDINATES, 0)
        Matrix.multiplyMV(tempMatrix, MATRIX_SIZE + 4, tempMatrix, 0, BOUNDS_COORDINATES, 4)
        bounds.left = Math.round(tempMatrix[MATRIX_SIZE])
        bounds.right = Math.round(tempMatrix[MATRIX_SIZE + 4])
        bounds.top = Math.round(tempMatrix[MATRIX_SIZE + 1])
        bounds.bottom = Math.round(tempMatrix[MATRIX_SIZE + 5])
        bounds.sort()
    }

    override fun getGLId(): GLId = glId

    private abstract class ShaderParameter(protected val name: String) {
        var handle = 0
        abstract fun loadHandle(program: Int)
    }

    private class UniformShaderParameter(name: String) : ShaderParameter(name) {
        override fun loadHandle(program: Int) {
            handle = G.glGetUniformLocation(program, name)
            checkError()
        }
    }

    private class AttributeShaderParameter(name: String) : ShaderParameter(name) {
        override fun loadHandle(program: Int) {
            handle = G.glGetAttribLocation(program, name)
            checkError()
        }
    }

    companion object {
        private val TAG = GLES20Canvas::class.java.simpleName
        private const val OPAQUE_ALPHA = 0.95f
        private const val COORDS_PER_VERTEX = 2
        private const val VERTEX_STRIDE = COORDS_PER_VERTEX * Float.SIZE_BYTES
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
        private val BOUNDS_COORDINATES = floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f, 0f, 1f)
        private const val POSITION_ATTRIBUTE = "aPosition"
        private const val COLOR_UNIFORM = "uColor"
        private const val MATRIX_UNIFORM = "uMatrix"
        private const val TEXTURE_MATRIX_UNIFORM = "uTextureMatrix"
        private const val TEXTURE_SAMPLER_UNIFORM = "uTextureSampler"
        private const val ALPHA_UNIFORM = "uAlpha"
        private const val TEXTURE_COORD_ATTRIBUTE = "aTextureCoordinate"
        private const val DRAW_VERTEX_SHADER = "uniform mat4 uMatrix;\nattribute vec2 aPosition;\nvoid main() {\n  vec4 pos = vec4(aPosition, 0.0, 1.0);\n  gl_Position = uMatrix * pos;\n}\n"
        private const val DRAW_FRAGMENT_SHADER = "precision mediump float;\nuniform vec4 uColor;\nvoid main() {\n  gl_FragColor = uColor;\n}\n"
        private const val TEXTURE_VERTEX_SHADER = "uniform mat4 uMatrix;\nuniform mat4 uTextureMatrix;\nattribute vec2 aPosition;\nvarying vec2 vTextureCoord;\nvoid main() {\n  vec4 pos = vec4(aPosition, 0.0, 1.0);\n  gl_Position = uMatrix * pos;\n  vTextureCoord = (uTextureMatrix * pos).xy;\n}\n"
        private const val MESH_VERTEX_SHADER = "uniform mat4 uMatrix;\nattribute vec2 aPosition;\nattribute vec2 aTextureCoordinate;\nvarying vec2 vTextureCoord;\nvoid main() {\n  vec4 pos = vec4(aPosition, 0.0, 1.0);\n  gl_Position = uMatrix * pos;\n  vTextureCoord = aTextureCoordinate;\n}\n"
        private const val TEXTURE_FRAGMENT_SHADER = "precision mediump float;\nvarying vec2 vTextureCoord;\nuniform float uAlpha;\nuniform sampler2D uTextureSampler;\nvoid main() {\n  gl_FragColor = texture2D(uTextureSampler, vTextureCoord);\n  gl_FragColor *= uAlpha;\n}\n"
        private const val INITIAL_RESTORE_STATE_SIZE = 8
        private const val MATRIX_SIZE = 16
        private const val INDEX_POSITION = 0
        private const val INDEX_MATRIX = 1
        private const val INDEX_COLOR = 2
        private const val INDEX_TEXTURE_MATRIX = 2
        private const val INDEX_TEXTURE_SAMPLER = 3
        private const val INDEX_ALPHA = 4
        private const val INDEX_TEXTURE_COORD = 2
        private val glId: GLId = GLES20IdImpl()

        private fun loadShader(type: Int, code: String): Int {
            val shader = G.glCreateShader(type)
            G.glShaderSource(shader, code)
            checkError()
            G.glCompileShader(shader)
            checkError()
            return shader
        }

        private fun copyTextureCoordinates(texture: BasicTexture, rect: RectF) {
            var left = 0
            var top = 0
            var right = texture.getWidth()
            var bottom = texture.getHeight()
            if (texture.hasBorder()) {
                left = 1
                top = 1
                right--
                bottom--
            }
            rect.set(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        }

        private fun checkFramebufferStatus() {
            val status = G.glCheckFramebufferStatus(G.GL_FRAMEBUFFER)
            if (status != G.GL_FRAMEBUFFER_COMPLETE) {
                val message = when (status) {
                    G.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT -> "GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT"
                    G.GL_FRAMEBUFFER_INCOMPLETE_DIMENSIONS -> "GL_FRAMEBUFFER_INCOMPLETE_DIMENSIONS"
                    G.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT -> "GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT"
                    G.GL_FRAMEBUFFER_UNSUPPORTED -> "GL_FRAMEBUFFER_UNSUPPORTED"
                    else -> ""
                }
                throw RuntimeException(message + ":" + Integer.toHexString(status))
            }
        }

        fun checkError() {
            val error = G.glGetError()
            if (error != 0) Log.e(TAG, "GL error: $error", Throwable())
        }
    }
}

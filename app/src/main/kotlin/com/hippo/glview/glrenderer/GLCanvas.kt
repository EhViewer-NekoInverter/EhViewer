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
import android.graphics.RectF
import android.opengl.GLES20 as G
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.hippo.yorozuya.MathUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Canvas for drawing OpenGL textures and shapes. Rectangles exclude their right and bottom edges.
 * Every method must be called on the GL thread, except [unloadTexture] which may be called from any thread.
 */
class GLCanvas {
    private val saveFlagStack = ArrayDeque<Int>()
    private val projectionMatrix = FloatArray(MATRIX_SIZE)
    private val drawProgram: Int
    private val textureProgram: Int
    private val boxCoordinates: Int
    private val unboundTextures = ArrayList<Int>()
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
    private var matrices = FloatArray(INITIAL_RESTORE_STATE_SIZE * MATRIX_SIZE)
    private var alphas = FloatArray(INITIAL_RESTORE_STATE_SIZE)
    private var currentAlphaIndex = 0
    private var currentMatrixIndex = 0

    init {
        Matrix.setIdentityM(tempTextureMatrix, 0)
        Matrix.setIdentityM(matrices, currentMatrixIndex)
        alphas[currentAlphaIndex] = 1f
        val boxBuffer = ByteBuffer.allocateDirect(BOX_COORDINATES.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        boxBuffer.put(BOX_COORDINATES).position(0)
        G.glGenBuffers(1, tempIntArray, 0)
        checkError()
        boxCoordinates = tempIntArray[0]
        G.glBindBuffer(G.GL_ARRAY_BUFFER, boxCoordinates)
        checkError()
        G.glBufferData(G.GL_ARRAY_BUFFER, boxBuffer.capacity() * Float.SIZE_BYTES, boxBuffer, G.GL_STATIC_DRAW)
        checkError()
        val drawVertexShader = loadShader(G.GL_VERTEX_SHADER, DRAW_VERTEX_SHADER)
        val textureVertexShader = loadShader(G.GL_VERTEX_SHADER, TEXTURE_VERTEX_SHADER)
        val drawFragmentShader = loadShader(G.GL_FRAGMENT_SHADER, DRAW_FRAGMENT_SHADER)
        val textureFragmentShader = loadShader(G.GL_FRAGMENT_SHADER, TEXTURE_FRAGMENT_SHADER)
        drawProgram = assembleProgram(drawVertexShader, drawFragmentShader, drawParameters)
        textureProgram = assembleProgram(textureVertexShader, textureFragmentShader, textureParameters)
        G.glBlendFunc(G.GL_ONE, G.GL_ONE_MINUS_SRC_ALPHA)
        checkError()
    }

    var alpha: Float
        get() = alphas[currentAlphaIndex]
        set(value) {
            alphas[currentAlphaIndex] = value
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

    /** Called by the root before drawing and whenever the surface size changes. */
    fun setSize(width: Int, height: Int) {
        G.glViewport(0, 0, width, height)
        checkError()
        Matrix.setIdentityM(matrices, currentMatrixIndex)
        Matrix.orthoM(projectionMatrix, 0, 0f, width.toFloat(), 0f, height.toFloat(), -1f, 1f)
        Matrix.translateM(matrices, currentMatrixIndex, 0f, height.toFloat(), 0f)
        Matrix.scaleM(matrices, currentMatrixIndex, 1f, -1f, 1f)
    }

    fun clearBuffer() {
        G.glClearColor(0f, 0f, 0f, 1f)
        checkError()
        G.glClear(G.GL_COLOR_BUFFER_BIT)
        checkError()
    }

    fun multiplyAlpha(alpha: Float) {
        this.alpha *= alpha
    }

    fun translate(x: Float, y: Float) {
        val i = currentMatrixIndex
        matrices[i + 12] += matrices[i] * x + matrices[i + 4] * y
        matrices[i + 13] += matrices[i + 1] * x + matrices[i + 5] * y
        matrices[i + 14] += matrices[i + 2] * x + matrices[i + 6] * y
        matrices[i + 15] += matrices[i + 3] * x + matrices[i + 7] * y
    }

    fun rotate(angle: Float, x: Float, y: Float, z: Float) {
        if (angle == 0f) return
        Matrix.setRotateM(tempMatrix, 0, angle, x, y, z)
        Matrix.multiplyMM(tempMatrix, MATRIX_SIZE, matrices, currentMatrixIndex, tempMatrix, 0)
        System.arraycopy(tempMatrix, MATRIX_SIZE, matrices, currentMatrixIndex, MATRIX_SIZE)
    }

    /** Saves the state selected by [saveFlags] until the matching [restore]. */
    fun save(saveFlags: Int = SAVE_FLAG_ALL) {
        if (saveFlags and SAVE_FLAG_ALPHA == SAVE_FLAG_ALPHA) {
            val currentAlpha = alpha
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
        saveFlagStack.addLast(saveFlags)
    }

    fun restore() {
        val flags = saveFlagStack.removeLast()
        if (flags and SAVE_FLAG_ALPHA == SAVE_FLAG_ALPHA) currentAlphaIndex--
        if (flags and SAVE_FLAG_MATRIX == SAVE_FLAG_MATRIX) currentMatrixIndex -= MATRIX_SIZE
    }

    /** Draws an arc as a ring of [GLPaint.lineWidth] around the given radii. */
    fun drawArc(cx: Float, cy: Float, radiusX: Float, radiusY: Float, sweepAngle: Float, paint: GLPaint) {
        val halfLineWidth = paint.lineWidth / 2
        fillSector(cx, cy, radiusX + halfLineWidth, radiusY + halfLineWidth, sweepAngle, paint.color)
        fillOval(cx, cy, radiusX - halfLineWidth, radiusY - halfLineWidth, paint.backgroundColor)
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
        val a = ((color ushr 24) and 0xff) / 255f * alpha
        tempColor[0] = ((color ushr 16) and 0xff) / 255f * a
        tempColor[1] = ((color ushr 8) and 0xff) / 255f * a
        tempColor[2] = (color and 0xff) / 255f * a
        tempColor[3] = a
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

    fun fillRect(x: Float, y: Float, width: Float, height: Float, color: Int) {
        draw(G.GL_TRIANGLE_STRIP, OFFSET_FILL_RECT, COUNT_FILL_VERTEX, x, y, width, height, color, 0f)
    }

    private fun fillOval(cx: Float, cy: Float, radiusX: Float, radiusY: Float, color: Int) {
        draw(G.GL_TRIANGLE_FAN, OFFSET_FILL_CIRCLE, OFFSET_LAST - OFFSET_FILL_CIRCLE, cx - radiusX, cy - radiusY, radiusX * 2, radiusY * 2, color, 0f)
    }

    private fun fillSector(cx: Float, cy: Float, radiusX: Float, radiusY: Float, sweepAngle: Float, color: Int) {
        val conjugateAngle = abs(360 - MathUtils.positiveModulo(sweepAngle, 360f))
        val conjugateCount = (COUNT_CIRCLE_VERTEX * conjugateAngle / 360).roundToInt()
        if (conjugateCount == 0) {
            fillOval(cx, cy, radiusX, radiusY, color)
        } else if (conjugateCount < COUNT_CIRCLE_VERTEX) {
            draw(G.GL_TRIANGLE_FAN, OFFSET_FILL_CIRCLE, OFFSET_LAST - OFFSET_FILL_CIRCLE - conjugateCount, cx - radiusX, cy - radiusY, radiusX * 2, radiusY * 2, color, 0f)
        }
    }

    fun drawTexture(texture: BasicTexture, x: Int, y: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        tempSourceRect.set(0f, 0f, texture.width.toFloat(), texture.height.toFloat())
        tempTargetRect.set(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
        TextureCoordinates.convertCoordinate(tempSourceRect, tempTargetRect, texture)
        drawTextureRect(texture, tempSourceRect, tempTargetRect)
    }

    fun drawTexture(texture: BasicTexture, source: RectF, target: RectF) {
        if (target.width() <= 0 || target.height() <= 0) return
        tempSourceRect.set(source)
        tempTargetRect.set(target)
        TextureCoordinates.convertCoordinate(tempSourceRect, tempTargetRect, texture)
        drawTextureRect(texture, tempSourceRect, tempTargetRect)
    }

    private fun drawTextureRect(texture: BasicTexture, source: RectF, target: RectF) {
        tempTextureMatrix[0] = source.width()
        tempTextureMatrix[5] = source.height()
        tempTextureMatrix[12] = source.left
        tempTextureMatrix[13] = source.top
        val params = textureParameters
        prepareTexture(texture, params)
        setPosition(params, OFFSET_FILL_RECT)
        G.glUniformMatrix4fv(params[INDEX_TEXTURE_MATRIX].handle, 1, false, tempTextureMatrix, 0)
        checkError()
        draw(params, G.GL_TRIANGLE_STRIP, COUNT_FILL_VERTEX, target.left, target.top, target.width(), target.height())
    }

    private fun prepareTexture(texture: BasicTexture, params: Array<ShaderParameter>) {
        G.glUseProgram(textureProgram)
        checkError()
        enableBlending(!texture.isOpaque || alpha < OPAQUE_ALPHA)
        G.glActiveTexture(G.GL_TEXTURE0)
        checkError()
        texture.onBind(this)
        G.glBindTexture(G.GL_TEXTURE_2D, texture.id)
        checkError()
        G.glUniform1i(params[INDEX_TEXTURE_SAMPLER].handle, 0)
        checkError()
        G.glUniform1f(params[INDEX_ALPHA].handle, alpha)
        checkError()
    }

    /** Queues the texture's GL resource for deletion; safe to call from any thread. */
    internal fun unloadTexture(id: Int) {
        synchronized(unboundTextures) { unboundTextures.add(id) }
    }

    /** Deletes queued textures on the GL thread. */
    fun deleteRecycledResources() {
        BasicTexture.releaseCollectedTextures()
        synchronized(unboundTextures) {
            if (unboundTextures.isEmpty()) return
            val ids = unboundTextures.toIntArray()
            G.glDeleteTextures(ids.size, ids, 0)
            checkError()
            unboundTextures.clear()
        }
    }

    internal fun generateTexture(): Int {
        G.glGenTextures(1, tempIntArray, 0)
        checkError()
        return tempIntArray[0]
    }

    /** Sets clamp-to-edge and linear filtering; the texture must already have an id. */
    internal fun setTextureParameters(texture: BasicTexture) {
        val target = G.GL_TEXTURE_2D
        G.glBindTexture(target, texture.id)
        checkError()
        G.glTexParameteri(target, G.GL_TEXTURE_WRAP_S, G.GL_CLAMP_TO_EDGE)
        G.glTexParameteri(target, G.GL_TEXTURE_WRAP_T, G.GL_CLAMP_TO_EDGE)
        G.glTexParameterf(target, G.GL_TEXTURE_MIN_FILTER, G.GL_LINEAR.toFloat())
        G.glTexParameterf(target, G.GL_TEXTURE_MAG_FILTER, G.GL_LINEAR.toFloat())
    }

    internal fun initializeTextureSize(texture: BasicTexture, format: Int, type: Int) {
        val target = G.GL_TEXTURE_2D
        G.glBindTexture(target, texture.id)
        checkError()
        G.glTexImage2D(target, 0, format, texture.textureWidth, texture.textureHeight, 0, format, type, null)
    }

    internal fun initializeTexture(texture: BasicTexture, bitmap: Bitmap) {
        val target = G.GL_TEXTURE_2D
        G.glBindTexture(target, texture.id)
        checkError()
        GLUtils.texImage2D(target, 0, bitmap, 0)
    }

    internal fun texSubImage2D(texture: BasicTexture, xOffset: Int, yOffset: Int, bitmap: Bitmap, format: Int, type: Int) {
        val target = G.GL_TEXTURE_2D
        G.glBindTexture(target, texture.id)
        checkError()
        GLUtils.texSubImage2D(target, 0, xOffset, yOffset, bitmap, format, type)
    }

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
        const val SAVE_FLAG_ALL = -1
        const val SAVE_FLAG_ALPHA = 0x01
        const val SAVE_FLAG_MATRIX = 0x02
        private const val TAG = "GLCanvas"
        private const val OPAQUE_ALPHA = 0.95f
        private const val COORDS_PER_VERTEX = 2
        private const val VERTEX_STRIDE = COORDS_PER_VERTEX * Float.SIZE_BYTES
        private const val COUNT_FILL_VERTEX = 4
        private const val COUNT_LINE_VERTEX = 2
        private const val COUNT_RECT_VERTEX = 4
        private const val COUNT_CIRCLE_VERTEX = 120

        // Offsets into the vertex buffer built by CanvasGeometry: rect, line, rect outline, circle fan, circle outline
        private const val OFFSET_FILL_RECT = 0
        private const val OFFSET_DRAW_LINE = OFFSET_FILL_RECT + COUNT_FILL_VERTEX
        private const val OFFSET_DRAW_RECT = OFFSET_DRAW_LINE + COUNT_LINE_VERTEX
        private const val OFFSET_FILL_CIRCLE = OFFSET_DRAW_RECT + COUNT_RECT_VERTEX
        private const val OFFSET_DRAW_CIRCLE = OFFSET_FILL_CIRCLE + 1
        private const val OFFSET_LAST = OFFSET_DRAW_CIRCLE + COUNT_CIRCLE_VERTEX + 1
        private val BOX_COORDINATES = CanvasGeometry.createBoxCoordinates(COUNT_CIRCLE_VERTEX, OFFSET_DRAW_CIRCLE, OFFSET_LAST)
        private const val POSITION_ATTRIBUTE = "aPosition"
        private const val COLOR_UNIFORM = "uColor"
        private const val MATRIX_UNIFORM = "uMatrix"
        private const val TEXTURE_MATRIX_UNIFORM = "uTextureMatrix"
        private const val TEXTURE_SAMPLER_UNIFORM = "uTextureSampler"
        private const val ALPHA_UNIFORM = "uAlpha"
        private const val DRAW_VERTEX_SHADER = """
            uniform mat4 uMatrix;
            attribute vec2 aPosition;
            void main() {
              vec4 pos = vec4(aPosition, 0.0, 1.0);
              gl_Position = uMatrix * pos;
            }
        """
        private const val DRAW_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
              gl_FragColor = uColor;
            }
        """
        private const val TEXTURE_VERTEX_SHADER = """
            uniform mat4 uMatrix;
            uniform mat4 uTextureMatrix;
            attribute vec2 aPosition;
            varying vec2 vTextureCoord;
            void main() {
              vec4 pos = vec4(aPosition, 0.0, 1.0);
              gl_Position = uMatrix * pos;
              vTextureCoord = (uTextureMatrix * pos).xy;
            }
        """
        private const val TEXTURE_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform float uAlpha;
            uniform sampler2D uTextureSampler;
            void main() {
              gl_FragColor = texture2D(uTextureSampler, vTextureCoord);
              gl_FragColor *= uAlpha;
            }
        """
        private const val INITIAL_RESTORE_STATE_SIZE = 8
        private const val MATRIX_SIZE = 16
        private const val INDEX_POSITION = 0
        private const val INDEX_MATRIX = 1
        private const val INDEX_COLOR = 2
        private const val INDEX_TEXTURE_MATRIX = 2
        private const val INDEX_TEXTURE_SAMPLER = 3
        private const val INDEX_ALPHA = 4

        private fun loadShader(type: Int, code: String): Int {
            val shader = G.glCreateShader(type)
            G.glShaderSource(shader, code.trimIndent())
            checkError()
            G.glCompileShader(shader)
            checkError()
            return shader
        }

        internal fun checkError() {
            val error = G.glGetError()
            if (error != 0) Log.e(TAG, "GL error: $error", Throwable())
        }
    }
}

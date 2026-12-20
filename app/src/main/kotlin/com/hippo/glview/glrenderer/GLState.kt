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

import android.graphics.Color
import javax.microedition.khronos.opengles.GL10
import javax.microedition.khronos.opengles.GL11
import kotlin.math.roundToInt

internal class GLState(private val gl: GL11, private val opaqueAlpha: Float) {
    private var texEnvMode = GL11.GL_REPLACE
    private var textureAlpha = 1f
    private var textureTarget = GL11.GL_TEXTURE_2D
    private var blendEnabled = true
    private var lineWidth = 1f

    init {
        gl.glDisable(GL11.GL_LIGHTING)
        gl.glEnable(GL11.GL_DITHER)
        gl.glEnableClientState(GL10.GL_VERTEX_ARRAY)
        gl.glEnableClientState(GL10.GL_TEXTURE_COORD_ARRAY)
        gl.glEnable(GL11.GL_TEXTURE_2D)
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_REPLACE.toFloat())
        gl.glClearColor(0f, 0f, 0f, 0f)
        gl.glEnable(GL11.GL_BLEND)
        gl.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA)
        gl.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 2)
    }

    fun setTexEnvMode(mode: Int) {
        if (texEnvMode == mode) return
        texEnvMode = mode
        gl.glTexEnvf(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, mode.toFloat())
    }

    fun setLineWidth(width: Float) {
        if (lineWidth == width) return
        lineWidth = width
        gl.glLineWidth(width)
    }

    fun setTextureAlpha(alpha: Float) {
        if (textureAlpha == alpha) return
        textureAlpha = alpha
        if (alpha >= opaqueAlpha) {
            gl.glColor4f(1f, 1f, 1f, 1f)
            setTexEnvMode(GL11.GL_REPLACE)
        } else {
            gl.glColor4f(alpha, alpha, alpha, alpha)
            setTexEnvMode(GL11.GL_MODULATE)
        }
    }

    fun setColorMode(color: Int, alpha: Float) {
        setBlendEnabled(Color.alpha(color) != 255 || alpha < opaqueAlpha)
        textureAlpha = -1f
        setTextureTarget(0)
        val prealpha = (color ushr 24) * alpha * 65535f / 255f / 255f
        gl.glColor4x(
            (((color shr 16) and 0xff) * prealpha).roundToInt(),
            (((color shr 8) and 0xff) * prealpha).roundToInt(),
            ((color and 0xff) * prealpha).roundToInt(),
            (255 * prealpha).roundToInt(),
        )
    }

    fun setTextureTarget(target: Int) {
        if (textureTarget == target) return
        if (textureTarget != 0) gl.glDisable(textureTarget)
        textureTarget = target
        if (textureTarget != 0) gl.glEnable(textureTarget)
    }

    fun setBlendEnabled(enabled: Boolean) {
        if (blendEnabled == enabled) return
        blendEnabled = enabled
        if (enabled) gl.glEnable(GL11.GL_BLEND) else gl.glDisable(GL11.GL_BLEND)
    }
}

internal class ConfigState {
    var alpha = 0f
    val matrix = FloatArray(16)
    var nextFree: ConfigState? = null

    fun restore(canvas: GLES11Canvas, targetMatrix: FloatArray) {
        if (alpha >= 0) canvas.setAlpha(alpha)
        if (matrix[0] != Float.NEGATIVE_INFINITY) {
            System.arraycopy(matrix, 0, targetMatrix, 0, 16)
        }
    }
}

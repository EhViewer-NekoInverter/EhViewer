/*
 * Copyright 2022 Tarsin Norbin
 *
 * This file is part of EhViewer
 *
 * EhViewer is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * EhViewer is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with EhViewer.
 * If not, see <https://www.gnu.org/licenses/>.
 */

package com.hippo.glview.glrenderer

import android.opengl.GLES20
import javax.microedition.khronos.opengles.GL11
import javax.microedition.khronos.opengles.GL11ExtensionPack

open class GLES20IdImpl : GLId {
    private val tempIntArray = IntArray(1)

    override fun generateTexture(): Int {
        GLES20.glGenTextures(1, tempIntArray, 0)
        GLES20Canvas.checkError()
        return tempIntArray[0]
    }

    override fun glGenBuffers(n: Int, buffers: IntArray, offset: Int) {
        GLES20.glGenBuffers(n, buffers, offset)
        GLES20Canvas.checkError()
    }

    override fun glDeleteTextures(gl: GL11?, n: Int, textures: IntArray, offset: Int) {
        GLES20.glDeleteTextures(n, textures, offset)
        GLES20Canvas.checkError()
    }

    override fun glDeleteBuffers(gl: GL11?, n: Int, buffers: IntArray, offset: Int) {
        GLES20.glDeleteBuffers(n, buffers, offset)
        GLES20Canvas.checkError()
    }

    override fun glDeleteFramebuffers(gl: GL11ExtensionPack?, n: Int, buffers: IntArray, offset: Int) {
        GLES20.glDeleteFramebuffers(n, buffers, offset)
        GLES20Canvas.checkError()
    }
}

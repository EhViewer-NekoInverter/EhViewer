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

import javax.microedition.khronos.opengles.GL11
import javax.microedition.khronos.opengles.GL11ExtensionPack

open class GLES11IdImpl : GLId {
    override fun generateTexture(): Int = synchronized(lock) { nextId++ }

    override fun glGenBuffers(n: Int, buffers: IntArray, offset: Int) {
        synchronized(lock) {
            var remaining = n
            while (remaining-- > 0) {
                buffers[offset + remaining] = nextId++
            }
        }
    }

    override fun glDeleteTextures(gl: GL11?, n: Int, textures: IntArray, offset: Int) {
        synchronized(lock) {
            requireNotNull(gl).glDeleteTextures(n, textures, offset)
        }
    }

    override fun glDeleteBuffers(gl: GL11?, n: Int, buffers: IntArray, offset: Int) {
        synchronized(lock) {
            requireNotNull(gl).glDeleteBuffers(n, buffers, offset)
        }
    }

    override fun glDeleteFramebuffers(gl: GL11ExtensionPack?, n: Int, buffers: IntArray, offset: Int) {
        synchronized(lock) {
            requireNotNull(gl).glDeleteFramebuffersOES(n, buffers, offset)
        }
    }

    companion object {
        private val lock = Any()
        private var nextId = 1
    }
}

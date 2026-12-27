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

import android.graphics.RectF
import android.util.Log
import com.hippo.yorozuya.MathUtils
import java.lang.ref.PhantomReference
import java.lang.ref.ReferenceQueue

/** A texture backed by an OpenGL resource. */
abstract class BasicTexture protected constructor() : Texture {
    private val resource = GlResource()
    protected var pixelWidth = UNSPECIFIED
    protected var pixelHeight = UNSPECIFIED
    protected var pixelTextureWidth = 0
    protected var pixelTextureHeight = 0

    protected var textureId: Int by resource::id
    protected var state: Int by resource::state
    protected var canvasRef: GLCanvas? by resource::canvas

    init {
        synchronized(references) {
            references.add(TextureReference(this, resource))
        }
    }

    internal val id get() = textureId
    internal val textureWidth get() = pixelTextureWidth
    internal val textureHeight get() = pixelTextureHeight

    override val width get() = pixelWidth
    override val height get() = pixelHeight

    val isLoaded get() = state == STATE_LOADED

    /** The content size may be smaller than the power-of-two texture size. */
    protected fun setSize(width: Int, height: Int) {
        pixelWidth = width
        pixelHeight = height
        pixelTextureWidth = if (width > 0) MathUtils.nextPowerOf2(width) else 0
        pixelTextureHeight = if (height > 0) MathUtils.nextPowerOf2(height) else 0
        if (pixelTextureWidth > MAX_TEXTURE_SIZE || pixelTextureHeight > MAX_TEXTURE_SIZE) {
            Log.w("BasicTexture", "texture is too large: $pixelTextureWidth x $pixelTextureHeight", Exception())
        }
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int) {
        canvas.drawTexture(this, x, y, width, height)
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int, w: Int, h: Int) {
        canvas.drawTexture(this, x, y, w, h)
    }

    override fun draw(canvas: GLCanvas, source: RectF, target: RectF) {
        canvas.drawTexture(this, source, target)
    }

    /** Uploads data as needed before the canvas binds this texture. */
    internal abstract fun onBind(canvas: GLCanvas): Boolean

    fun recycle() = resource.unload()

    /** The GL-side state of a texture; kept apart from the texture so that it can be released after the texture is collected. */
    private class GlResource {
        var id = -1
        var state = STATE_UNLOADED
        var canvas: GLCanvas? = null

        fun unload() {
            val canvas = canvas
            if (canvas != null && id != -1) {
                if (state == STATE_LOADED) canvas.unloadTexture(id)
                id = -1
            }
            state = STATE_UNLOADED
            this.canvas = null
        }

        fun invalidate() {
            state = STATE_UNLOADED
            canvas = null
        }
    }

    private class TextureReference(texture: BasicTexture, val resource: GlResource) : PhantomReference<BasicTexture>(texture, queue)

    companion object {
        const val UNSPECIFIED = -1
        const val STATE_UNLOADED = 0
        const val STATE_LOADED = 1
        private const val MAX_TEXTURE_SIZE = 4096
        private val queue = ReferenceQueue<BasicTexture>()
        private val references = HashSet<TextureReference>()

        /** Releases the GL resources of textures that have been garbage collected. */
        internal fun releaseCollectedTextures() {
            while (true) {
                val reference = queue.poll() as? TextureReference? ?: return
                synchronized(references) { references.remove(reference) }
                reference.resource.unload()
            }
        }

        /** Releases every texture, e.g. when the content pane is detached. */
        fun yieldAllTextures() {
            synchronized(references) {
                for (reference in references) reference.resource.unload()
            }
        }

        /** Forgets every texture's GL resource after the GL context has been lost. */
        fun invalidateAllTextures() {
            synchronized(references) {
                for (reference in references) reference.resource.invalidate()
            }
        }
    }
}

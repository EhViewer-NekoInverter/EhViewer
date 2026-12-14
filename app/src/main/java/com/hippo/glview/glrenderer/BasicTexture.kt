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
import java.util.WeakHashMap

/** A texture backed by an OpenGL resource. */
abstract class BasicTexture protected constructor(canvas: GLCanvas?, id: Int, state: Int) : Texture {
    @JvmField
    protected var mId = -1

    @JvmField
    protected var mState = 0

    @JvmField
    protected var mWidth = UNSPECIFIED

    @JvmField
    protected var mHeight = UNSPECIFIED

    @JvmField
    protected var mTextureWidth = 0

    @JvmField
    protected var mTextureHeight = 0

    @JvmField
    protected var mCanvasRef: GLCanvas? = null

    private var hasBorder = false

    init {
        setAssociatedCanvas(canvas)
        mId = id
        mState = state
        synchronized(allTextures) {
            allTextures[this] = null
        }
    }

    protected constructor() : this(null, 0, STATE_UNLOADED)

    protected open fun setAssociatedCanvas(canvas: GLCanvas?) {
        mCanvasRef = canvas
    }

    /** The content size may be smaller than the power-of-two texture size. */
    open fun setSize(width: Int, height: Int) {
        mWidth = width
        mHeight = height
        mTextureWidth = if (width > 0) MathUtils.nextPowerOf2(width) else 0
        mTextureHeight = if (height > 0) MathUtils.nextPowerOf2(height) else 0
        if (mTextureWidth > MAX_TEXTURE_SIZE || mTextureHeight > MAX_TEXTURE_SIZE) {
            Log.w("BasicTexture", "texture is too large: $mTextureWidth x $mTextureHeight", Exception())
        }
    }

    open fun isFlippedVertically(): Boolean = false

    open fun getId(): Int = mId

    override fun getWidth(): Int = mWidth

    override fun getHeight(): Int = mHeight

    open fun getTextureWidth(): Int = mTextureWidth

    open fun getTextureHeight(): Int = mTextureHeight

    open fun hasBorder(): Boolean = hasBorder

    protected open fun setBorder(hasBorder: Boolean) {
        this.hasBorder = hasBorder
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int) {
        canvas.drawTexture(this, x, y, getWidth(), getHeight())
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int, w: Int, h: Int) {
        canvas.drawTexture(this, x, y, w, h)
    }

    override fun draw(canvas: GLCanvas, source: RectF, target: RectF) {
        canvas.drawTexture(this, source, target)
    }

    /** Uploads data as needed before the canvas binds this texture. */
    protected abstract fun onBind(canvas: GLCanvas): Boolean

    protected abstract fun getTarget(): Int

    internal fun bindTo(canvas: GLCanvas): Boolean = onBind(canvas)

    internal fun textureTarget(): Int = getTarget()

    internal fun resourceId(): Int = mId

    open fun isLoaded(): Boolean = mState == STATE_LOADED

    open fun recycle() {
        freeResource()
    }

    open fun yield() {
        freeResource()
    }

    private fun freeResource() {
        val canvas = mCanvasRef
        if (canvas != null && mId != -1) {
            canvas.unloadTexture(this)
            mId = -1
        }
        mState = STATE_UNLOADED
        setAssociatedCanvas(null)
    }

    @Suppress("deprecation")
    protected open fun finalize() {
        inFinalizer.set(BasicTexture::class.java)
        recycle()
        inFinalizer.remove()
    }

    companion object {
        const val UNSPECIFIED = -1
        const val STATE_UNLOADED = 0
        const val STATE_LOADED = 1
        const val STATE_ERROR = -1
        private const val MAX_TEXTURE_SIZE = 4096
        private val allTextures = WeakHashMap<BasicTexture, Any?>()
        private val inFinalizer = ThreadLocal<Class<*>>()

        /** Bitmaps must not be recycled while their owning texture is being finalized. */
        @JvmStatic
        fun inFinalizer(): Boolean = inFinalizer.get() != null

        @JvmStatic
        fun yieldAllTextures() {
            synchronized(allTextures) {
                for (texture in allTextures.keys) texture.yield()
            }
        }

        @JvmStatic
        fun invalidateAllTextures() {
            synchronized(allTextures) {
                for (texture in allTextures.keys) {
                    texture.mState = STATE_UNLOADED
                    texture.setAssociatedCanvas(null)
                }
            }
        }
    }
}

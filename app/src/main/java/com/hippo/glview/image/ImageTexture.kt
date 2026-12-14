/*
 * Copyright (C) 2015 Hippo Seven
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

package com.hippo.glview.image

import android.graphics.RectF
import android.graphics.drawable.Animatable
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.glrenderer.NativeTexture
import com.hippo.glview.glrenderer.Texture
import com.hippo.glview.view.GLRoot
import com.hippo.yorozuya.thread.InfiniteThreadExecutor
import com.hippo.yorozuya.thread.PriorityThreadFactory
import java.lang.ref.WeakReference
import java.util.ArrayDeque
import java.util.LinkedList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/** Call [ImageWrapper.obtain] before constructing this texture. */
open class ImageTexture(private val image: ImageWrapper) : Texture, Animatable {
    private val tiles: Array<Tile>
    private val imageWidth = image.width
    private val imageHeight = image.height
    private val opaque = image.isOpaque()
    private val srcRect = RectF()
    private val destRect = RectF()
    private val running = AtomicBoolean()
    private val requestAnimation = AtomicBoolean()
    private val frameDirty = AtomicBoolean()
    private val needRelease = AtomicBoolean()
    private val released = AtomicBoolean()
    private var uploadIndex = 0
    private var imageBusy = false
    private var animateRunnable: Runnable? = null
    private var callback: WeakReference<Callback?>? = null

    init {
        val list = ArrayList<Tile>()
        var x = 0
        while (x < imageWidth) {
            var y = 0
            while (y < imageHeight) {
                val width = min(LARGE_CONTENT_SIZE, imageWidth - x)
                val height = min(LARGE_CONTENT_SIZE, imageHeight - y)
                if (width <= SMALL_CONTENT_SIZE) {
                    val tile = obtainSmallTile()
                    tile.offsetX = x
                    tile.offsetY = y
                    tile.image = image
                    tile.setSize(TILE_SMALL, width, min(SMALL_CONTENT_SIZE, height))
                    tile.setOpaque(opaque)
                    list.add(tile)
                    val nextHeight = height - SMALL_CONTENT_SIZE
                    if (nextHeight > 0) {
                        val next = obtainSmallTile()
                        next.offsetX = x
                        next.offsetY = y + SMALL_CONTENT_SIZE
                        next.image = image
                        next.setSize(TILE_SMALL, width, nextHeight)
                        next.setOpaque(opaque)
                        list.add(next)
                    }
                } else if (height <= SMALL_CONTENT_SIZE) {
                    val tile = obtainSmallTile()
                    tile.offsetX = x
                    tile.offsetY = y
                    tile.image = image
                    tile.setSize(TILE_SMALL, SMALL_CONTENT_SIZE, height)
                    tile.setOpaque(opaque)
                    list.add(tile)
                    val next = obtainSmallTile()
                    next.offsetX = x + SMALL_CONTENT_SIZE
                    next.offsetY = y
                    next.image = image
                    next.setSize(TILE_SMALL, width - SMALL_CONTENT_SIZE, height)
                    next.setOpaque(opaque)
                    list.add(next)
                } else {
                    val tile = obtainLargeTile()
                    tile.offsetX = x
                    tile.offsetY = y
                    tile.image = image
                    tile.setSize(TILE_LARGE, width, height)
                    tile.setOpaque(opaque)
                    list.add(tile)
                }
                y += LARGE_CONTENT_SIZE
            }
            x += LARGE_CONTENT_SIZE
        }
        tiles = list.toTypedArray()
    }

    open fun getCallback(): Callback? = callback?.get()

    fun setCallback(callback: Callback?) {
        this.callback = WeakReference(callback)
    }

    open fun invalidateSelf() {
        getCallback()?.invalidateImageTexture(this)
    }

    override fun start() {
        synchronized(image) {
            if (!imageBusy) {
                imageBusy = true
            } else {
                requestAnimation.lazySet(true)
                return
            }
        }
        val end = released.get() || image.isImageRecycled() || needRelease.get() ||
            !image.animated!! || running.get()
        synchronized(image) {
            imageBusy = false
        }
        if (end) return

        running.lazySet(true)
        synchronized(image) {
            if (animateRunnable == null) {
                val runnable = AnimateRunnable()
                animateRunnable = runnable
                threadExecutor.execute(runnable)
            }
        }
    }

    override fun stop() {
        running.lazySet(false)
        requestAnimation.lazySet(false)
    }

    override fun isRunning(): Boolean = running.get()

    private fun uploadNextTile(canvas: GLCanvas): Boolean {
        if (uploadIndex == tiles.size) return true
        synchronized(tiles) {
            val next = tiles[uploadIndex++]
            if (next.image != null) {
                val wasLoaded = next.isLoaded()
                next.updateContent(canvas)
                if (!wasLoaded) next.draw(canvas, 0, 0)
            }
        }
        return uploadIndex == tiles.size
    }

    override fun getWidth(): Int = imageWidth

    override fun getHeight(): Int = imageHeight

    private fun syncFrame() {
        if (frameDirty.getAndSet(false)) {
            for (tile in tiles) tile.invalidateContent()
        }
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int) {
        draw(canvas, x, y, imageWidth, imageHeight)
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int, w: Int, h: Int) {
        val scaleX = w.toFloat() / imageWidth
        val scaleY = h.toFloat() / imageHeight
        syncFrame()
        for (tile in tiles) {
            srcRect.set(0f, 0f, tile.contentWidth.toFloat(), tile.contentHeight.toFloat())
            srcRect.offset(tile.offsetX.toFloat(), tile.offsetY.toFloat())
            mapRect(destRect, srcRect, 0f, 0f, x.toFloat(), y.toFloat(), scaleX, scaleY)
            srcRect.offset((tile.borderSize - tile.offsetX).toFloat(), (tile.borderSize - tile.offsetY).toFloat())
            canvas.drawTexture(tile, srcRect, destRect)
        }
    }

    override fun draw(canvas: GLCanvas, source: RectF, target: RectF) {
        val x0 = source.left
        val y0 = source.top
        val x = target.left
        val y = target.top
        val scaleX = target.width() / source.width()
        val scaleY = target.height() / source.height()
        syncFrame()
        for (tile in tiles) {
            srcRect.set(0f, 0f, tile.contentWidth.toFloat(), tile.contentHeight.toFloat())
            srcRect.offset(tile.offsetX.toFloat(), tile.offsetY.toFloat())
            if (!srcRect.intersect(source)) continue
            mapRect(destRect, srcRect, x0, y0, x, y, scaleX, scaleY)
            srcRect.offset((tile.borderSize - tile.offsetX).toFloat(), (tile.borderSize - tile.offsetY).toFloat())
            canvas.drawTexture(tile, srcRect, destRect)
        }
    }

    open fun drawMixed(canvas: GLCanvas, color: Int, ratio: Float, x: Int, y: Int, width: Int, height: Int) {
        val scaleX = width.toFloat() / imageWidth
        val scaleY = height.toFloat() / imageHeight
        syncFrame()
        for (tile in tiles) {
            srcRect.set(0f, 0f, tile.contentWidth.toFloat(), tile.contentHeight.toFloat())
            srcRect.offset(tile.offsetX.toFloat(), tile.offsetY.toFloat())
            mapRect(destRect, srcRect, 0f, 0f, x.toFloat(), y.toFloat(), scaleX, scaleY)
            srcRect.offset((tile.borderSize - tile.offsetX).toFloat(), (tile.borderSize - tile.offsetY).toFloat())
            canvas.drawMixed(tile, color, ratio, srcRect, destRect)
        }
    }

    open fun drawMixed(canvas: GLCanvas, color: Int, ratio: Float, source: RectF, target: RectF) {
        val x0 = source.left
        val y0 = source.top
        val x = target.left
        val y = target.top
        val scaleX = target.width() / source.width()
        val scaleY = target.height() / source.height()
        syncFrame()
        for (tile in tiles) {
            srcRect.set(0f, 0f, tile.contentWidth.toFloat(), tile.contentHeight.toFloat())
            srcRect.offset(tile.offsetX.toFloat(), tile.offsetY.toFloat())
            if (!srcRect.intersect(source)) continue
            mapRect(destRect, srcRect, x0, y0, x, y, scaleX, scaleY)
            srcRect.offset((tile.borderSize - tile.offsetX).toFloat(), (tile.borderSize - tile.offsetY).toFloat())
            canvas.drawMixed(tile, color, ratio, srcRect, destRect)
        }
    }

    override fun isOpaque(): Boolean = opaque

    open fun isReady(): Boolean = uploadIndex == tiles.size

    open fun recycle() {
        running.lazySet(false)
        for (tile in tiles) tile.free()
        val releaseNow: Boolean
        synchronized(image) {
            if (!imageBusy) {
                releaseNow = true
                imageBusy = true
            } else {
                releaseNow = false
                needRelease.lazySet(true)
            }
        }
        if (releaseNow) {
            if (!released.get()) {
                image.release()
                released.lazySet(true)
            }
            synchronized(image) {
                imageBusy = false
            }
        }
    }

    fun interface Callback {
        fun invalidateImageTexture(who: ImageTexture)
    }

    open class Uploader(private val glRoot: GLRoot) : GLRoot.OnGLIdleListener {
        private val textures = ArrayDeque<ImageTexture>(INIT_CAPACITY)
        private var isQueued = false

        @Synchronized
        open fun clear() {
            textures.clear()
        }

        @Synchronized
        open fun addTexture(texture: ImageTexture) {
            if (texture.isReady()) return
            textures.addLast(texture)
            if (isQueued) return
            isQueued = true
            glRoot.addOnGLIdleListener(this)
        }

        override fun onGLIdle(canvas: GLCanvas, renderRequested: Boolean): Boolean = synchronized(this) {
            var now = SystemClock.uptimeMillis()
            val dueTime = now + UPLOAD_TILE_LIMIT
            while (now < dueTime && !textures.isEmpty()) {
                val texture = textures.peekFirst()
                if (texture != null && texture.uploadNextTile(canvas)) {
                    textures.removeFirst()
                    glRoot.requestRender()
                }
                now = SystemClock.uptimeMillis()
            }
            isQueued = !textures.isEmpty()
            isQueued
        }
    }

    private class Tile : NativeTexture() {
        var offsetX = 0
        var offsetY = 0
        var image: ImageWrapper? = null
        var nextFreeTile: Tile? = null
        var contentWidth = 0
        var contentHeight = 0
        var borderSize = 0
        private var tileType = 0

        fun setSize(tileType: Int, width: Int, height: Int) {
            this.tileType = tileType
            val tileSize = when (tileType) {
                TILE_SMALL -> {
                    borderSize = SMALL_BORDER_SIZE
                    SMALL_TILE_SIZE
                }
                TILE_LARGE -> {
                    borderSize = LARGE_BORDER_SIZE
                    LARGE_TILE_SIZE
                }
                else -> throw IllegalStateException("Not support tile type: $tileType")
            }
            contentWidth = width
            contentHeight = height
            mWidth = width + 2 * borderSize
            mHeight = height + 2 * borderSize
            mTextureWidth = tileSize
            mTextureHeight = tileSize
        }

        override fun texImage(init: Boolean) {
            if (image != null && !image!!.isRecycled()) {
                val width = if (init) mTextureWidth else mWidth
                val height = if (init) mTextureHeight else mHeight
                image!!.texImage(init, offsetX - borderSize, offsetY - borderSize, width, height)
            }
        }

        private fun invalidate() {
            invalidateContent()
            image = null
        }

        fun free() {
            when (tileType) {
                TILE_SMALL -> {
                    invalidate()
                    synchronized(freeTileLock) {
                        nextFreeTile = smallFreeTileHead
                        smallFreeTileHead = this
                    }
                }
                TILE_LARGE -> {
                    invalidate()
                    synchronized(freeTileLock) {
                        nextFreeTile = largeFreeTileHead
                        largeFreeTileHead = this
                    }
                }
                else -> throw IllegalStateException("Not support tile type: $tileType")
            }
        }
    }

    private inner class AnimateRunnable : Runnable {
        override fun run() {
            if (!prepareAnimation()) return
            if (requestAnimation.get()) running.lazySet(true)
            runAnimationLoop()
            if (needRelease.get()) performReleaseIfNeeded()
        }

        private fun prepareAnimation(): Boolean {
            synchronized(image) {
                if (released.get() || image.isImageRecycled() || imageBusy || needRelease.get()) {
                    animateRunnable = null
                    return false
                }
                imageBusy = true
            }
            synchronized(image) {
                imageBusy = false
                if (needRelease.get() || !image.animated!!) {
                    animateRunnable = null
                    return false
                }
            }
            return true
        }

        private fun runAnimationLoop() {
            var nextFrameTime = System.nanoTime()
            var frameIntervalNanos = TARGET_FRAME_INTERVAL_NANOS
            setImageBusy(true)
            try {
                image.start()
            } finally {
                setImageBusy(false)
            }
            while (true) {
                if (!shouldContinueAnimation()) {
                    animateRunnable = null
                    return
                }
                if (!frameDirty.get()) {
                    val frameRenderTimeNanos: Long
                    setImageBusy(true)
                    try {
                        if (!image.isAnimationRunning()) image.start()
                        frameRenderTimeNanos = image.prepareFrame()
                        frameDirty.lazySet(true)
                        invalidateSelf()
                    } finally {
                        setImageBusy(false)
                    }
                    frameIntervalNanos = max(TARGET_FRAME_INTERVAL_NANOS, frameRenderTimeNanos)
                }
                nextFrameTime += frameIntervalNanos
                val sleepTimeNanos = nextFrameTime - System.nanoTime()
                if (sleepTimeNanos > 0) {
                    try {
                        Thread.sleep(sleepTimeNanos / 1_000_000, (sleepTimeNanos % 1_000_000).toInt())
                    } catch (e: InterruptedException) {
                        Log.w("ImageTexture", "Animation sleep interrupted", e)
                    }
                } else {
                    nextFrameTime = System.nanoTime()
                }
            }
        }

        private fun shouldContinueAnimation(): Boolean = synchronized(image) {
            !(released.get() || image.isImageRecycled() || imageBusy || needRelease.get()) && running.get()
        }

        private fun setImageBusy(busy: Boolean) {
            synchronized(image) {
                imageBusy = busy
            }
        }

        private fun performReleaseIfNeeded() {
            while (needRelease.get()) {
                synchronized(image) {
                    if (released.get() || image.isImageRecycled() || imageBusy) return
                    imageBusy = true
                }
                if (!released.get()) {
                    image.release()
                    released.lazySet(true)
                }
                setImageBusy(false)
            }
        }
    }

    companion object {
        private const val TILE_SMALL = 0
        private const val TILE_LARGE = 1
        private const val SMALL_CONTENT_SIZE = 254
        private const val SMALL_BORDER_SIZE = 1
        private const val SMALL_TILE_SIZE = SMALL_CONTENT_SIZE + 2 * SMALL_BORDER_SIZE
        private const val LARGE_CONTENT_SIZE = SMALL_CONTENT_SIZE * 2
        private const val LARGE_BORDER_SIZE = SMALL_BORDER_SIZE * 2
        private const val LARGE_TILE_SIZE = LARGE_CONTENT_SIZE + 2 * LARGE_BORDER_SIZE
        private const val TARGET_FRAME_INTERVAL_NANOS = 1_000_000_000L / 60
        private const val INIT_CAPACITY = 8
        private const val UPLOAD_TILE_LIMIT = 4L
        private val threadExecutor: Executor = InfiniteThreadExecutor(
            10_000,
            LinkedList(),
            PriorityThreadFactory("ImageTexture\$AnimateTask", Process.THREAD_PRIORITY_BACKGROUND),
        )
        private val freeTileLock = Any()
        private var smallFreeTileHead: Tile? = null
        private var largeFreeTileHead: Tile? = null

        private fun obtainSmallTile(): Tile = synchronized(freeTileLock) {
            val tile = smallFreeTileHead ?: return@synchronized Tile()
            smallFreeTileHead = tile.nextFreeTile
            tile.nextFreeTile = null
            tile
        }

        private fun obtainLargeTile(): Tile = synchronized(freeTileLock) {
            val tile = largeFreeTileHead ?: return@synchronized Tile()
            largeFreeTileHead = tile.nextFreeTile
            tile.nextFreeTile = null
            tile
        }

        private fun mapRect(output: RectF, src: RectF, x0: Float, y0: Float, x: Float, y: Float, scaleX: Float, scaleY: Float) {
            output.set(
                x + (src.left - x0) * scaleX,
                y + (src.top - y0) * scaleY,
                x + (src.right - x0) * scaleX,
                y + (src.bottom - y0) * scaleY,
            )
        }
    }
}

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
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.glrenderer.NativeTexture
import com.hippo.glview.glrenderer.Texture
import com.hippo.glview.view.GLRootView
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Call [ImageWrapper.obtain] before constructing this texture. */
open class ImageTexture(private val image: ImageWrapper) : Texture, Animatable {
    override val width = image.width
    override val height = image.height
    override val isOpaque = image.isOpaque
    private val tiles = buildTiles()
    private val fullSource = RectF(0f, 0f, width.toFloat(), height.toFloat())
    private val fullTarget = RectF()
    private val srcRect = RectF()
    private val destRect = RectF()
    private val frameDirty = MutableStateFlow(false)
    private val released = AtomicBoolean()
    private var uploadIndex = 0
    private var animationJob: Job? = null
    private var callback: WeakReference<Callback?>? = null

    var textureCallback: Callback?
        get() = callback?.get()
        set(value) {
            callback = WeakReference(value)
        }

    fun invalidateSelf() {
        textureCallback?.invalidateImageTexture(this)
    }

    private fun buildTiles(): List<Tile> = buildList {
        fun addTile(type: TileType, x: Int, y: Int, width: Int, height: Int) {
            add(
                type.obtain().also {
                    it.offsetX = x
                    it.offsetY = y
                    it.image = image
                    it.setContentSize(width, height)
                    it.isOpaque = isOpaque
                },
            )
        }

        val small = TileType.SMALL.contentSize
        for (x in 0 until width step TileType.LARGE.contentSize) {
            for (y in 0 until height step TileType.LARGE.contentSize) {
                val cellWidth = min(TileType.LARGE.contentSize, width - x)
                val cellHeight = min(TileType.LARGE.contentSize, height - y)
                when {
                    cellWidth <= small -> {
                        addTile(TileType.SMALL, x, y, cellWidth, min(small, cellHeight))
                        if (cellHeight > small) addTile(TileType.SMALL, x, y + small, cellWidth, cellHeight - small)
                    }
                    cellHeight <= small -> {
                        addTile(TileType.SMALL, x, y, small, cellHeight)
                        addTile(TileType.SMALL, x + small, y, cellWidth - small, cellHeight)
                    }
                    else -> addTile(TileType.LARGE, x, y, cellWidth, cellHeight)
                }
            }
        }
    }

    @Synchronized
    override fun start() {
        if (animationJob != null || released.get() || image.isRecycled || !image.animated) return
        animationJob = animationScope.launch {
            image.start()
            while (isActive && !image.isRecycled) {
                // Wait until the GL thread has consumed the previous frame
                frameDirty.first { !it }
                if (!image.isAnimationRunning) image.start()
                val delayMs = image.prepareFrame()
                frameDirty.value = true
                invalidateSelf()
                delay(delayMs.milliseconds)
            }
        }
    }

    @Synchronized
    override fun stop() {
        animationJob?.cancel()
        animationJob = null
    }

    @Synchronized
    override fun isRunning(): Boolean = animationJob != null

    private fun uploadNextTile(canvas: GLCanvas): Boolean {
        if (uploadIndex == tiles.size) return true
        val next = tiles[uploadIndex++]
        if (next.image != null) {
            val wasLoaded = next.isLoaded
            next.updateContent(canvas)
            if (!wasLoaded) next.draw(canvas, 0, 0)
        }
        return uploadIndex == tiles.size
    }

    private fun syncFrame() {
        if (frameDirty.compareAndSet(expect = true, update = false)) {
            for (tile in tiles) tile.invalidateContent()
        }
    }

    /** Calls [action] with the source and destination rects of every tile that intersects [source]. */
    private inline fun forEachTile(source: RectF, target: RectF, action: (Tile, RectF, RectF) -> Unit) {
        val scaleX = target.width() / source.width()
        val scaleY = target.height() / source.height()
        syncFrame()
        for (tile in tiles) {
            srcRect.set(0f, 0f, tile.contentWidth.toFloat(), tile.contentHeight.toFloat())
            srcRect.offset(tile.offsetX.toFloat(), tile.offsetY.toFloat())
            if (!srcRect.intersect(source)) continue
            destRect.set(
                target.left + (srcRect.left - source.left) * scaleX,
                target.top + (srcRect.top - source.top) * scaleY,
                target.left + (srcRect.right - source.left) * scaleX,
                target.top + (srcRect.bottom - source.top) * scaleY,
            )
            srcRect.offset((tile.borderSize - tile.offsetX).toFloat(), (tile.borderSize - tile.offsetY).toFloat())
            action(tile, srcRect, destRect)
        }
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int) {
        draw(canvas, x, y, width, height)
    }

    override fun draw(canvas: GLCanvas, x: Int, y: Int, w: Int, h: Int) {
        fullTarget.set(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        draw(canvas, fullSource, fullTarget)
    }

    override fun draw(canvas: GLCanvas, source: RectF, target: RectF) {
        forEachTile(source, target) { tile, src, dest -> canvas.drawTexture(tile, src, dest) }
    }

    fun isReady(): Boolean = uploadIndex == tiles.size

    fun recycle() {
        stop()
        for (tile in tiles) tile.free()
        if (released.compareAndSet(false, true)) image.release()
    }

    fun interface Callback {
        fun invalidateImageTexture(who: ImageTexture)
    }

    class Uploader(private val glRoot: GLRootView) : GLRootView.OnGLIdleListener {
        private val textures = ArrayDeque<ImageTexture>()
        private var isQueued = false

        @Synchronized
        fun clear() {
            textures.clear()
        }

        @Synchronized
        fun addTexture(texture: ImageTexture) {
            if (texture.isReady()) return
            textures.addLast(texture)
            if (isQueued) return
            isQueued = true
            glRoot.addOnGLIdleListener(this)
        }

        @Synchronized
        override fun onGLIdle(canvas: GLCanvas, renderRequested: Boolean): Boolean {
            val dueTime = SystemClock.uptimeMillis() + UPLOAD_TILE_LIMIT_MS
            while (textures.isNotEmpty() && SystemClock.uptimeMillis() < dueTime) {
                if (textures.first().uploadNextTile(canvas)) {
                    textures.removeFirst()
                    glRoot.requestRender()
                }
            }
            isQueued = textures.isNotEmpty()
            return isQueued
        }
    }

    private enum class TileType(val contentSize: Int, val borderSize: Int) {
        SMALL(254, 1),
        LARGE(508, 2),
        ;

        val tileSize = contentSize + 2 * borderSize
        private val pool = ArrayDeque<Tile>()

        fun obtain(): Tile = synchronized(pool) { pool.removeLastOrNull() } ?: Tile(this)

        fun recycle(tile: Tile) = synchronized(pool) { pool.addLast(tile) }
    }

    private class Tile(private val type: TileType) : NativeTexture() {
        var offsetX = 0
        var offsetY = 0
        var image: ImageWrapper? = null
        var contentWidth = 0
        var contentHeight = 0
        val borderSize get() = type.borderSize

        fun setContentSize(width: Int, height: Int) {
            contentWidth = width
            contentHeight = height
            pixelWidth = width + 2 * borderSize
            pixelHeight = height + 2 * borderSize
            pixelTextureWidth = type.tileSize
            pixelTextureHeight = type.tileSize
        }

        override fun texImage(init: Boolean) {
            val image = image?.takeUnless { it.isRecycled } ?: return
            val uploadWidth = if (init) pixelTextureWidth else pixelWidth
            val uploadHeight = if (init) pixelTextureHeight else pixelHeight
            image.texImage(init, offsetX - borderSize, offsetY - borderSize, uploadWidth, uploadHeight)
        }

        fun free() {
            invalidateContent()
            image = null
            type.recycle(this)
        }
    }

    companion object {
        private const val UPLOAD_TILE_LIMIT_MS = 4L
        private val animationThreadId = AtomicInteger()
        private val animationScope = CoroutineScope(
            SupervisorJob() + Executors.newFixedThreadPool(
                Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
            ) { runnable ->
                Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    runnable.run()
                }, "ImageTexture-Animate-${animationThreadId.getAndIncrement()}")
            }.asCoroutineDispatcher(),
        )
    }
}

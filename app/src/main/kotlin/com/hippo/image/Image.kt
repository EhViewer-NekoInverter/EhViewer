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
package com.hippo.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.createBitmap
import coil3.BitmapImage
import coil3.DrawableImage
import coil3.Image as CoilImage
import coil3.asImage
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import coil3.size.SizeResolver
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.coil.AnimatedWebPDrawable
import com.hippo.ehviewer.jni.isGif
import com.hippo.ehviewer.jni.mmap
import com.hippo.ehviewer.jni.munmap
import com.hippo.ehviewer.jni.nativeTexImage
import com.hippo.ehviewer.jni.rewriteGifSource
import com.hippo.unifile.UniFile
import com.hippo.util.isAtLeastU
import java.nio.ByteBuffer

class Image private constructor(
    private val image: CoilImage,
    private val src: ImageSource? = null,
) {
    private class FrameBuffer(val bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
    }

    // Lock order: renderLock -> frameLock. The GL thread only takes frameLock, so it never waits for decoding.
    private val renderLock = Any()
    private val frameLock = Any()
    private var frontFrame: FrameBuffer? = null
    private var backFrame: FrameBuffer? = null

    @Volatile
    private var nextFrameUptime = NO_SCHEDULE

    // Drawable holds its callback weakly, so keep a strong reference here
    private val frameCallback = object : Drawable.Callback {
        override fun invalidateDrawable(who: Drawable) {
            nextFrameUptime = 0L
        }

        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
            nextFrameUptime = `when`
        }

        override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit
    }

    val animated get() = image is DrawableImage && image.drawable is Animatable

    // Whether every pixel is opaque, which lets the GL canvas skip blending. Drawable frames may be transparent.
    val isOpaque get() = image is BitmapImage && !image.bitmap.hasAlpha()
    val width get() = image.width
    val height get() = image.height

    @Volatile
    var isRecycled = false
        private set

    init {
        if (image is DrawableImage && image.drawable is Animatable) {
            image.drawable.callback = frameCallback
        }
    }

    fun recycle() {
        synchronized(renderLock) {
            if (isRecycled) return
            isRecycled = true
            if (image is DrawableImage) {
                (image.drawable as? Animatable)?.stop()
                image.drawable.callback = null
                (image.drawable as? AnimatedWebPDrawable)?.release()
            }
            synchronized(frameLock) {
                if (image is BitmapImage) image.bitmap.recycle()
                frontFrame?.bitmap?.recycle()
                backFrame?.bitmap?.recycle()
                frontFrame = null
                backFrame = null
            }
            if (image is DrawableImage) src?.close()
        }
    }

    // Must hold renderLock. Draws the current frame into the back buffer and publishes it.
    private fun renderFrame() {
        val frame = backFrame ?: FrameBuffer(createBitmap(width, height)).also { backFrame = it }
        frame.canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        image.draw(frame.canvas)
        synchronized(frameLock) {
            backFrame = frontFrame
            frontFrame = frame
        }
    }

    // Renders the next frame off the GL thread and returns the suggested delay in milliseconds
    // before it needs to be called again.
    fun prepareFrame(): Long = synchronized(renderLock) {
        if (isRecycled || image !is DrawableImage) return@synchronized FALLBACK_FRAME_DELAY_MS
        nextFrameUptime = NO_SCHEDULE
        renderFrame()
        val due = nextFrameUptime
        if (due == NO_SCHEDULE) {
            FALLBACK_FRAME_DELAY_MS
        } else {
            (due - SystemClock.uptimeMillis()).coerceIn(MIN_FRAME_DELAY_MS, MAX_FRAME_DELAY_MS)
        }
    }

    val isAnimationRunning
        get() = (image as? DrawableImage)?.drawable.let { it is Animatable && it.isRunning }

    private fun ensureFrame() {
        synchronized(renderLock) {
            if (isRecycled) return
            if (synchronized(frameLock) { frontFrame != null }) return
            renderFrame()
        }
    }

    fun texImage(init: Boolean, offsetX: Int, offsetY: Int, width: Int, height: Int) {
        if (isRecycled) return
        if (image is DrawableImage && synchronized(frameLock) { frontFrame == null }) ensureFrame()
        synchronized(frameLock) {
            val bitmap = if (image is BitmapImage) image.bitmap else frontFrame?.bitmap
            if (bitmap == null || bitmap.isRecycled) return
            nativeTexImage(bitmap, init, offsetX, offsetY, width, height)
        }
    }

    fun start() {
        if (image is DrawableImage) {
            val animatable = image.drawable as? Animatable ?: return
            if (!animatable.isRunning) {
                animatable.start()
            }
        }
    }

    companion object {
        private const val NO_SCHEDULE = -1L
        private const val FALLBACK_FRAME_DELAY_MS = 16L
        private const val MIN_FRAME_DELAY_MS = 4L
        private const val MAX_FRAME_DELAY_MS = 500L
        private val appCtx = EhApplication.application
        private val sizeResolver = with(appCtx.resources.displayMetrics) {
            val targetSize = minOf(widthPixels, heightPixels) * 4 / 3
            SizeResolver(Size(targetSize, targetSize))
        }

        private suspend fun decodeCoil(data: Any): CoilImage {
            val req = ImageRequest.Builder(appCtx).apply {
                data(data)
                size(sizeResolver)
                scale(Scale.FILL)
                precision(Precision.INEXACT)
                maxBitmapSize(Size.ORIGINAL)
                allowHardware(false)
                memoryCachePolicy(CachePolicy.DISABLED)
            }.build()
            return when (val result = appCtx.imageLoader.execute(req)) {
                is SuccessResult -> result.image
                is ErrorResult -> throw result.throwable
            }
        }

        suspend fun decode(src: ImageSource): Image? {
            return runCatching {
                val image = when (src) {
                    is UniFileSource -> {
                        if (!isAtLeastU) {
                            src.source.openFileDescriptor("rw").use {
                                val fd = it.fd
                                if (isGif(fd)) {
                                    val buffer = checkNotNull(mmap(fd)) { "Can't map GIF file" }
                                    val source = object : ByteBufferSource {
                                        override val source = buffer
                                        override fun close() {
                                            munmap(buffer)
                                            src.close()
                                        }
                                    }
                                    return decode(source)
                                }
                            }
                        }
                        decodeCoil(src.source.uri)
                    }
                    is ByteBufferSource -> {
                        if (!isAtLeastU) {
                            rewriteGifSource(src.source)
                        }
                        decodeCoil(src.source)
                    }
                }
                when (image) {
                    is DrawableImage -> image.drawable.apply {
                        setBounds(0, 0, intrinsicWidth, intrinsicHeight)
                    }
                    is BitmapImage -> src.close()
                }
                Image(image, src)
            }.onFailure {
                src.close()
                Log.e("Image", "Error", it)
            }.getOrNull()
        }

        fun create(bitmap: Bitmap): Image = Image(bitmap.asImage(), null)
    }
}

sealed interface ImageSource : AutoCloseable

interface UniFileSource : ImageSource {
    val source: UniFile
}

interface ByteBufferSource : ImageSource {
    val source: ByteBuffer
}
